package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.util.NoSuchElementException;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;

public class FlatgeobufSequentialFeatureStream implements FeatureStream {

    private static final Logger LOG = LoggerFactory.getLogger(FlatgeobufSequentialFeatureStream.class);

    /**
     * Bytes read at a time on the copy path, see FlatgeobufReader
     */
    public static final int WINDOW = 256 * 1024;

    private final FlatgeobufReader reader;
    private final Predicate<? super FlatgeobufFeatureValueProvider> filterFn;
    private final FlatgeobufFeatureValueProvider provider;
    private final ValueProviderFacade next;

    private final long fileSize; 
    private final MutableLong pos;
    private long off;

    private boolean closed;
    private boolean buffered;

    public FlatgeobufSequentialFeatureStream(Flatgeobuf fgb, int offset, Predicate<? super FlatgeobufFeatureValueProvider> filterFn, int[] indexMap, int targetSrid, ProjectionTransformer proj) throws IOException {
        this.fileSize = fgb.fileSize;
        this.filterFn = filterFn;
        this.pos = new MutableLong();
        this.off = fgb.featuresOffset;
        this.provider = new FlatgeobufFeatureValueProvider(fgb.meta.geometryType(), fgb.meta.srid(), fgb.meta.columns(), targetSrid, proj);
        this.next = new ValueProviderFacade(provider, indexMap);
        this.reader = new FlatgeobufReader(fgb.source, WINDOW);
        for (int i = 0; i < offset && readNext(); i++); // Skip offset
        buffered = false;
    }

    @Override
    public void close() {
        closed = true;
        reader.close();
    }

    @Override
    public boolean hasNext() {
        return !closed && (buffered || readNext());
    }

    private boolean readNext() {
        try {
            while (off < fileSize) {
                MemorySegment seg = reader.feature(off, pos);
                provider.setFeature(seg, pos.v);
                off += 4 + Integer.toUnsignedLong(seg.get(FlatBuffers.INT, pos.v - 4));
                if (filterFn.test(provider)) {
                    return buffered = true;
                }
            }
        } catch (IOException e) {
            LOG.error("Failed to read FlatGeobuf features", e);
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
        return next;
    }

}
