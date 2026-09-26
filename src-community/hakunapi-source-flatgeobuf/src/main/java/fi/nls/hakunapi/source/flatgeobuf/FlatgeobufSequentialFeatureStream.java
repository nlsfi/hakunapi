package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.NoSuchElementException;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.bytes.ByteReader;
import fi.nls.hakunapi.bytes.ByteWindow;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.util.U;

public class FlatgeobufSequentialFeatureStream implements FeatureStream {

    private static final Logger LOG = LoggerFactory.getLogger(FlatgeobufSequentialFeatureStream.class);

    /**
     * Read-ahead of the feature window, see ByteWindow: a page of a few features
     * reads minRead, a scan grows to maxRead (over HTTP 31x fewer requests than
     * minRead throughout)
     */
    public static final int MIN_READ = 256 * 1024;
    public static final int MAX_READ = 8 * 1024 * 1024;

    private final Flatgeobuf fgb;
    // The stream's buffers, freed by close(), so it must be read on the thread that
    // created it; null when the file is mapped
    private final Arena arena;
    private final ByteReader reader;
    private final ByteWindow features;
    private final Predicate<? super FlatgeobufFeatureValueProvider> filterFn;
    private final FlatgeobufFeatureValueProvider provider;
    private final ValueProviderFacade next;

    private final long fileSize;
    private long off;

    private boolean closed;
    private boolean buffered;
    // A feature has been returned, so the response may be committed
    private boolean started;

    public FlatgeobufSequentialFeatureStream(Flatgeobuf fgb, int offset, Predicate<? super FlatgeobufFeatureValueProvider> filterFn, int[] indexMap, int targetSrid, ProjectionTransformer proj) throws IOException {
        this.fgb = fgb;
        this.fileSize = fgb.fileSize;
        this.filterFn = filterFn;
        this.off = fgb.featuresOffset;
        this.provider = new FlatgeobufFeatureValueProvider(fgb.meta.geometryType(), fgb.meta.srid(), fgb.meta.columns(), targetSrid, proj);
        this.next = new ValueProviderFacade(provider, indexMap);
        ByteReader r = fgb.source.open();
        // A mapped file is read in place, nothing is allocated
        this.arena = r.fetch(0L, 0) != null ? null : Arena.ofConfined();
        try {
            // Never a buffer larger than the features there are
            long rest = Math.max(1L, fileSize - fgb.featuresOffset);
            int min = (int) Math.min(MIN_READ, rest);
            this.features = new ByteWindow(r, arena, min, (int) Math.min(MAX_READ, Math.max(min, rest)));
        } catch (RuntimeException e) {
            U.closeSilent(r);
            if (arena != null) {
                arena.close();
            }
            throw e;
        }
        this.reader = r;
        try {
            for (int i = 0; i < offset && readNext(); i++); // Skip offset
        } catch (RuntimeException e) {
            close();
            throw e;
        }
        buffered = false;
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

    /**
     * Counts the remaining features without returning them. Not streaming, so a
     * failed read fails the count instead of shortening it.
     */
    public long countRemaining() throws IOException {
        long n = buffered ? 1 : 0;
        buffered = false;
        while (read()) {
            buffered = false;
            n++;
        }
        return n;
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
        while (off < fileSize) {
            long p = fgb.feature(features, off, 0L);
            MemorySegment seg = features.segment();
            provider.setFeature(seg, p);
            off += 4 + Integer.toUnsignedLong(seg.get(FlatBuffers.INT, p - 4));
            if (filterFn.test(provider)) {
                return buffered = true;
            }
        }
        close();
        return false;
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

}
