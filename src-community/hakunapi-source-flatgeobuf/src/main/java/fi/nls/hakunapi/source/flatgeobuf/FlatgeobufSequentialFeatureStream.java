package fi.nls.hakunapi.source.flatgeobuf;

import java.lang.foreign.MemorySegment;
import java.util.NoSuchElementException;
import java.util.function.Predicate;

import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;

public class FlatgeobufSequentialFeatureStream implements FeatureStream {

    private final Flatgeobuf fgb;
    private final Predicate<? super FlatgeobufFeatureValueProvider> filterFn;
    private final FlatgeobufFeatureValueProvider provider;
    private final ValueProviderFacade next;

    private final long fileSize; 
    private final MutableLong pos;
    private long off;

    private boolean closed;
    private boolean buffered;

    public FlatgeobufSequentialFeatureStream(Flatgeobuf fgb, int offset, Predicate<? super FlatgeobufFeatureValueProvider> filterFn, int[] indexMap, int targetSrid, ProjectionTransformer proj) {
        this.fgb = fgb;
        this.fileSize = fgb.fileSize;
        this.filterFn = filterFn;
        this.pos = new MutableLong();
        this.off = fgb.featuresOffset;
        this.provider = new FlatgeobufFeatureValueProvider(fgb.meta.geometryType(), fgb.meta.srid(), fgb.meta.columns(), targetSrid, proj);
        this.next = new ValueProviderFacade(provider, indexMap);
        for (int i = 0; i < offset && readNext(); i++); // Skip offset
        buffered = false;
    }

    @Override
    public void close() {
        closed = true;
    }

    @Override
    public boolean hasNext() {
        return !closed && (buffered || readNext());
    }

    private boolean readNext() {
        while (off < fileSize) {
            int len = fgb.file.getInt(off);
            off += 4;
            MemorySegment seg = fgb.file.getBytes(off, len, pos);
            provider.setFeature(seg, pos.v);
            off += len;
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
        return next;
    }

}
