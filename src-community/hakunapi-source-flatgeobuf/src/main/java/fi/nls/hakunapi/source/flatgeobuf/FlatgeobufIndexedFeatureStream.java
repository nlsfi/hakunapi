package fi.nls.hakunapi.source.flatgeobuf;

import java.lang.foreign.MemorySegment;
import java.util.PrimitiveIterator;
import java.util.NoSuchElementException;
import java.util.function.Predicate;

import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;

public class FlatgeobufIndexedFeatureStream implements FeatureStream {

    private final Flatgeobuf fgb;
    private final PrimitiveIterator.OfLong offsetIterator;
    private final Predicate<ValueProvider> filterFn;
    private final FlatgeobufFeatureValueProvider provider;
    private final ValueProviderFacade next;
    private final MutableLong pos;

    private boolean closed;
    private boolean buffered;

    public FlatgeobufIndexedFeatureStream(Flatgeobuf fgb, Envelope bboxQuery, int offset, Predicate<ValueProvider> filterFn, int[] indexMap, int targetSrid, ProjectionTransformer proj) {
        this.fgb = fgb;
        this.offsetIterator = fgb.boundingBoxStream(bboxQuery).iterator();
        this.filterFn = filterFn;
        this.pos = new MutableLong();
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
        while (offsetIterator.hasNext()) {
            long off = offsetIterator.nextLong();
            int len = fgb.file.getInt(off);
            off += 4;
            MemorySegment seg = fgb.file.getBytes(off, len, pos);
            provider.setFeature(seg, pos.v);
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
