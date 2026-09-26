package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.foreign.Arena;
import java.util.NoSuchElementException;
import java.util.function.Predicate;

import org.locationtech.jts.geom.Envelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.bytes.ByteReader;
import fi.nls.hakunapi.bytes.ByteWindow;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.util.U;

/**
 * Searches the index for a batch of hits, then reads their features, instead of
 * alternating between the index and the features one hit at a time.
 *
 * A hit is a candidate: filter decides, or containedFilter for a hit whose bbox
 * is inside the query envelope. A null filter makes every such hit a sure
 * result, skipped and counted without reading it.
 */
public class FlatgeobufIndexedFeatureStream implements FeatureStream {

    private static final Logger LOG = LoggerFactory.getLogger(FlatgeobufIndexedFeatureStream.class);

    /**
     * Not a cache parameter: bounds the traversal wasted when a query stops early.
     * Measured over 32..1024, a file larger than RAM needed about 10 % fewer
     * instructions from 512 on; smaller files showed no difference.
     */
    public static final int CAP = 512;

    /**
     * Read-ahead of the feature window, see ByteWindow. Measured over HTTP: fewest
     * requests for at most twice the bytes of the smallest window; with a larger
     * maxRead the requests saved cost more bytes.
     */
    public static final int MIN_READ = 64 * 1024;
    public static final int MAX_READ = 64 * 1024;

    private final Flatgeobuf fgb;
    // The stream's buffers, freed by close(), so it must be read on the thread that
    // created it; null when the file is mapped
    private final Arena arena;
    private final ByteReader reader;
    private final ByteWindow features;
    private final FlatgeobufIndexSearch search;
    private final Predicate<? super FlatgeobufFeatureValueProvider> filter;
    private final Predicate<? super FlatgeobufFeatureValueProvider> containedFilter;
    private final FlatgeobufFeatureValueProvider provider;
    private final ValueProviderFacade next;

    protected final int cap;
    // offset + limit + 1 results: the writer takes one more than limit to decide the next link
    protected final long demand;
    protected final long[] featureOffsets;
    // null when the file is mapped
    protected final long[] featureEnds;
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
    // A feature has been returned, so the response may be committed
    private boolean started;

    public FlatgeobufIndexedFeatureStream(Flatgeobuf fgb, Envelope query, int offset, int limit,
            Predicate<? super FlatgeobufFeatureValueProvider> filter,
            Predicate<? super FlatgeobufFeatureValueProvider> containedFilter,
            int[] indexMap, int targetSrid, ProjectionTransformer proj) throws IOException {
        this(fgb, query, offset, limit, filter, containedFilter, indexMap, targetSrid, proj, CAP);
    }

    protected FlatgeobufIndexedFeatureStream(Flatgeobuf fgb, Envelope query, int offset, int limit,
            Predicate<? super FlatgeobufFeatureValueProvider> filter,
            Predicate<? super FlatgeobufFeatureValueProvider> containedFilter,
            int[] indexMap, int targetSrid, ProjectionTransformer proj, int cap) throws IOException {
        this.fgb = fgb;
        this.filter = filter;
        this.containedFilter = containedFilter;
        this.provider = new FlatgeobufFeatureValueProvider(fgb.meta.geometryType(), fgb.meta.srid(), fgb.meta.columns(), targetSrid, proj);
        this.next = new ValueProviderFacade(provider, indexMap);
        this.cap = cap;
        this.demand = limit == LimitParam.UNLIMITED ? Long.MAX_VALUE : (long) offset + limit + 1;
        this.featureOffsets = new long[cap];
        this.toSkip = offset;
        ByteReader r = fgb.source.open();
        // A mapped file is read in place, index included (an index in memory is mapped
        // too), so nothing is allocated and a feature's size prefix costs no read.
        // Leaving out the arena and the ends is measurable: mid-sized queries took
        // 12 % more instructions with them
        boolean mapped = r.fetch(0L, 0) != null;
        this.featureEnds = mapped ? null : new long[cap];
        // Last, the buffers must be freed if anything after this fails
        this.arena = mapped ? null : Arena.ofConfined();
        try {
            this.features = new ByteWindow(r, arena, MIN_READ, MAX_READ);
            this.search = fgb.search(r, arena, query);
        } catch (IOException | RuntimeException e) {
            U.closeSilent(r);
            if (arena != null) {
                arena.close();
            }
            throw e;
        }
        this.reader = r;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        reader.close();
        if (arena != null) {
            arena.close();
        }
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
        started = true;
        return next;
    }

    /**
     * Counts the remaining results without returning them, reading only the
     * features a filter has to be tested on. Not streaming, so a failed read
     * fails the count instead of shortening it.
     */
    public long countRemaining() throws IOException {
        long n = buffered ? 1 : 0;
        buffered = false;
        long before = results;
        toSkip = Long.MAX_VALUE;
        read();
        return n + results - before;
    }

    /**
     * The file is first read here, not in the producer, so a failure before the
     * first feature is thrown: nothing is committed yet and the request can fail.
     * After that it is logged and ends the stream.
     */
    private boolean readNext() {
        try {
            return read();
        } catch (IOException e) {
            if (!started) {
                close();
                throw new UncheckedIOException(e);
            }
            LOG.error("Failed to read FlatGeobuf features", e);
            close();
            return false;
        }
    }

    private boolean read() throws IOException {
        while (true) {
            if (batchPos == batchLen && !refill()) {
                close();
                return false;
            }
            long end = featureEnds != null ? featureEnds[batchPos] : 0L;
            long hit = featureOffsets[batchPos++];
            hits++;
            Predicate<? super FlatgeobufFeatureValueProvider> f = (hit & FlatgeobufIndexSearch.CONTAINED) != 0 ? containedFilter : filter;
            if (f == null && toSkip > 0) {
                // A sure result, no need to read it
                results++;
                toSkip--;
                continue;
            }
            long p = fgb.feature(features, hit & ~FlatgeobufIndexSearch.CONTAINED, end);
            provider.setFeature(features.segment(), p);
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

    private boolean refill() throws IOException {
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
            batchLen = search.fill(featureOffsets, featureEnds, nextBatchSize(), skipContained);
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
