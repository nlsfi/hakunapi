package fi.nls.hakunapi.source.flatgeobuf;

import java.lang.foreign.MemorySegment;
import java.util.NoSuchElementException;
import java.util.function.Predicate;

import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;

/**
 * Searches the index for a batch of hits, then reads their features, instead of
 * alternating between the index and the features one hit at a time.
 *
 * A hit is a candidate: filter decides, or containedFilter for a hit whose bbox
 * is inside the query envelope. A null filter makes every such hit a sure
 * result, skipped and counted without reading it.
 */
public class FlatgeobufIndexedFeatureStream implements FeatureStream {

    /**
     * Not a cache parameter: bounds the traversal wasted when a query stops early.
     * Measured over 32..1024, a file larger than RAM needed about 10 % fewer
     * instructions from 512 on; smaller files showed no difference.
     */
    public static final int CAP = 512;

    private final Flatgeobuf fgb;
    private final FlatgeobufIndexSearch search;
    private final Predicate<? super FlatgeobufFeatureValueProvider> filter;
    private final Predicate<? super FlatgeobufFeatureValueProvider> containedFilter;
    private final FlatgeobufFeatureValueProvider provider;
    private final ValueProviderFacade next;
    private final MutableLong pos;

    protected final int cap;
    // offset + limit + 1 results: the writer takes one more than limit to decide the next link
    protected final long demand;
    protected final long[] featureOffsets;
    protected int batchLen;
    protected int batchPos;
    protected int batchSize;
    protected int batches;
    // Hits taken from the buffer and the results among them, skipped ones included
    protected long hits;
    protected long results;

    private long toSkip;
    private boolean closed;
    private boolean buffered;

    public FlatgeobufIndexedFeatureStream(Flatgeobuf fgb, Envelope query, int offset, int limit,
            Predicate<? super FlatgeobufFeatureValueProvider> filter,
            Predicate<? super FlatgeobufFeatureValueProvider> containedFilter,
            int[] indexMap, int targetSrid, ProjectionTransformer proj) {
        this(fgb, query, offset, limit, filter, containedFilter, indexMap, targetSrid, proj, CAP);
    }

    protected FlatgeobufIndexedFeatureStream(Flatgeobuf fgb, Envelope query, int offset, int limit,
            Predicate<? super FlatgeobufFeatureValueProvider> filter,
            Predicate<? super FlatgeobufFeatureValueProvider> containedFilter,
            int[] indexMap, int targetSrid, ProjectionTransformer proj, int cap) {
        this.fgb = fgb;
        this.search = fgb.search(query);
        this.filter = filter;
        this.containedFilter = containedFilter;
        this.pos = new MutableLong();
        this.provider = new FlatgeobufFeatureValueProvider(fgb.meta.geometryType(), fgb.meta.srid(), fgb.meta.columns(), targetSrid, proj);
        this.next = new ValueProviderFacade(provider, indexMap);
        this.cap = cap;
        this.demand = limit == LimitParam.UNLIMITED ? Long.MAX_VALUE : (long) offset + limit + 1;
        this.featureOffsets = new long[cap];
        this.toSkip = offset;
    }

    @Override
    public void close() {
        closed = true;
    }

    @Override
    public boolean hasNext() {
        return !closed && (buffered || readNext());
    }

    @Override
    public ValueProvider next() {
        if (!buffered && !readNext()) {
            throw new NoSuchElementException();
        }
        buffered = false;
        return next;
    }

    /**
     * Counts the remaining results without returning them, reading only the
     * features a filter has to be tested on
     */
    public long countRemaining() {
        long n = buffered ? 1 : 0;
        buffered = false;
        long before = results;
        toSkip = Long.MAX_VALUE;
        readNext();
        return n + results - before;
    }

    private boolean readNext() {
        while (true) {
            if (batchPos == batchLen && !refill()) {
                close();
                return false;
            }
            long hit = featureOffsets[batchPos++];
            hits++;
            Predicate<? super FlatgeobufFeatureValueProvider> f = (hit & FlatgeobufIndexSearch.CONTAINED) != 0 ? containedFilter : filter;
            if (f == null && toSkip > 0) {
                // A sure result, no need to read it
                results++;
                toSkip--;
                continue;
            }
            long off = hit & ~FlatgeobufIndexSearch.CONTAINED;
            int len = fgb.file.getInt(off);
            MemorySegment seg = fgb.file.getBytes(off + 4, len, pos);
            provider.setFeature(seg, pos.v);
            if (f != null && !f.test(provider)) {
                continue;
            }
            results++;
            if (toSkip > 0) {
                toSkip--;
                continue;
            }
            return buffered = true;
        }
    }

    private boolean refill() {
        // Contained ranges that are sure results are skipped without reading their leaves
        boolean skipContained = toSkip > 0 && containedFilter == null;
        batchPos = 0;
        while (true) {
            if (skipContained) {
                long k = search.skipContained(toSkip);
                toSkip -= k;
                hits += k;
                results += k;
                skipContained = toSkip > 0;
            }
            // Sized after skipping, so that it sees the demand that is left
            batchLen = search.fill(featureOffsets, nextBatchSize(), skipContained);
            if (batchLen > 0) {
                batches++;
                return true;
            }
            if (search.isDone()) {
                return false;
            }
        }
    }

    /**
     * First the demand itself, fewer hits cannot give enough results. Then the
     * remaining demand divided by the observed results / hits ratio: an estimate
     * of selectivity, not of any cache. Doubling while there is nothing to
     * estimate from (no result yet, or reading past the demand).
     */
    protected int nextBatchSize() {
        long n;
        if (batches == 0) {
            n = demand - results;
        } else {
            long remaining = demand - results;
            if (results == 0 || remaining <= 0) {
                n = 2L * batchSize;
            } else {
                // results <= hits, so n >= remaining: past cap, the ratio no longer matters
                remaining = Math.min(remaining, cap);
                n = (remaining * hits + results - 1) / results;
            }
        }
        batchSize = (int) Math.max(1, Math.min(n, cap));
        return batchSize;
    }

}
