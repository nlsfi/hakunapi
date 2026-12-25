package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.NoSuchElementException;
import java.util.function.Predicate;

import fi.nls.hakunapi.bytes.ByteReader;
import fi.nls.hakunapi.bytes.ByteWindow;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.util.U;

public class FlatgeobufSequentialFeatureStream implements FeatureStream {

    /**
     * Read-ahead of the feature window, see ByteWindow: a page of a few features
     * reads minRead, a scan grows to maxRead
     */
    public static final int MIN_READ = 256 * 1024;
    public static final int MAX_READ = 8 * 1024 * 1024;

    private final Flatgeobuf fgb;
    // The stream's buffers, freed by close(), so it must be read on the thread that
    // created it; null when the file is mapped
    private final Arena arena;
    private final ByteReader reader;
    private final ByteWindow features;
    private final Predicate<? super FlatgeobufFeatureValueProvider> filter;
    private final FlatgeobufFeatureValueProvider provider;
    private final ValueProviderFacade next;

    private final long fileSize;
    private long off;

    private boolean closed;
    private boolean buffered;

    public FlatgeobufSequentialFeatureStream(Flatgeobuf fgb, int offset, Predicate<? super FlatgeobufFeatureValueProvider> filter, int[] indexMap, int targetSrid, ProjectionTransformer proj) throws IOException {
        this.fgb = fgb;
        this.fileSize = fgb.fileSize;
        this.filter = filter;
        this.off = fgb.featuresStart;
        this.provider = new FlatgeobufFeatureValueProvider(fgb.header.geometryType(), fgb.header.srid(), fgb.header.columns(), targetSrid, proj);
        this.next = new ValueProviderFacade(provider, indexMap);
        ByteReader r = fgb.source.open();
        // A mapped file is read in place, nothing is allocated
        this.arena = r.fetch(0L, 0) != null ? null : Arena.ofConfined();
        try {
            // Never a buffer larger than the features there are
            long rest = Math.max(1L, fileSize - fgb.featuresStart);
            this.features = new ByteWindow(r, arena, (int) Math.min(MIN_READ, rest), (int) Math.min(MAX_READ, rest));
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

    @Override
    public ValueProvider next() {
        if (!buffered && !readNext()) {
            throw new NoSuchElementException();
        }
        buffered = false;
        return next;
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
     * A failure is thrown, not logged as the end of the stream: a result that is
     * cut off must not be written out as a whole one.
     */
    private boolean readNext() {
        try {
            return read();
        } catch (IOException e) {
            close();
            throw new UncheckedIOException(e);
        }
    }

    private boolean read() throws IOException {
        while (off < fileSize) {
            long p = fgb.feature(features, off, 0L);
            MemorySegment seg = features.segment();
            provider.setFeature(seg, p);
            off += 4 + Integer.toUnsignedLong(seg.get(FlatBuffers.INT, p - 4));
            if (filter.test(provider)) {
                return buffered = true;
            }
        }
        close();
        return false;
    }

}
