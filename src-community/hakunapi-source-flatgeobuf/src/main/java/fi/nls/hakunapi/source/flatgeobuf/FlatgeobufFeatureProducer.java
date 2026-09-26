package fi.nls.hakunapi.source.flatgeobuf;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;

import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.QueryContext;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.filter.FilterOp;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.projection.NOPProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.util.EmptyFeatureStream;

public class FlatgeobufFeatureProducer implements FeatureProducer {

    @Override
    public FeatureStream getFeatures(GetFeatureRequest request, GetFeatureCollection col) throws Exception {
        FlatgeobufFeatureType ft = (FlatgeobufFeatureType) col.getFt();
        List<Filter> filters = col.getFilters();

        if (filters.stream().anyMatch(it -> it == Filter.DENY)) {
            return new EmptyFeatureStream();
        }
        
        QueryContext ctx = new QueryContext();
        ctx.setSRID(request.getSRID());

        ProjectionTransformer proj;
        try {
            proj = ft.getProjectionTransformerFactory().getTransformer(col.getFt().getGeom().getStorageSRID(), request.getSRID());
        } catch (Exception e) {
            throw new RuntimeException("Projetion transformation process failed", e);
        }

        int[] indexMap = select(ft, col.getProperties(), ctx);

        List<Filter> conjuncts = new ArrayList<>();
        addConjuncts(filters, conjuncts);
        Envelope query = getIndexQuery(conjuncts);
        if (query != null && query.isNull()) {
            // Spatial conjuncts with disjoint envelopes
            return new EmptyFeatureStream();
        }
        if (useIndex(ft, query)) {
            return new FlatgeobufIndexedFeatureStream(ft.fgb, query, request.getOffset(), request.getLimit(),
                    and(ft, conjuncts, FlatgeobufFeatureProducer::isImpliedByHit),
                    and(ft, conjuncts, FlatgeobufFeatureProducer::isImpliedByContainedHit),
                    indexMap, request.getSRID(), proj);
        }

        return new FlatgeobufSequentialFeatureStream(ft.fgb, request.getOffset(), orPassAll(and(ft, conjuncts, __ -> false)), indexMap, request.getSRID(), proj);
    }

    @Override
    public int getNumberMatched(GetFeatureRequest request, GetFeatureCollection col) throws Exception {
        FlatgeobufFeatureType ft = (FlatgeobufFeatureType) col.getFt();
        List<Filter> filters = col.getFilters();

        if (filters.stream().anyMatch(it -> it == Filter.DENY)) {
            return 0;
        }

        if (filters.isEmpty()) {
            return (int) ft.fgb.header.featuresCount();
        }

        List<Filter> conjuncts = new ArrayList<>();
        addConjuncts(filters, conjuncts);
        Envelope query = getIndexQuery(conjuncts);
        if (query != null && query.isNull()) {
            return 0;
        }
        if (useIndex(ft, query)) {
            try (FlatgeobufIndexedFeatureStream stream = new FlatgeobufIndexedFeatureStream(ft.fgb, query, 0, LimitParam.UNLIMITED,
                    and(ft, conjuncts, FlatgeobufFeatureProducer::isImpliedByHit),
                    and(ft, conjuncts, FlatgeobufFeatureProducer::isImpliedByContainedHit),
                    new int[0], 0, NOPProjectionTransformer.INSTANCE)) {
                return (int) stream.countRemaining();
            }
        }

        Predicate<FlatgeobufFeatureValueProvider> filterFn = orPassAll(and(ft, conjuncts, __ -> false));
        try (FlatgeobufSequentialFeatureStream stream = new FlatgeobufSequentialFeatureStream(ft.fgb, 0, filterFn, new int[0], 0, NOPProjectionTransformer.INSTANCE)) {
            return (int) stream.countRemaining();
        }
    }

    /**
     * Flattens the top-level AND: the filter list itself and any AND nested in it.
     * OR and NOT stay whole, a spatial predicate under them is only a residual test.
     */
    private static void addConjuncts(List<Filter> filters, List<Filter> conjuncts) {
        for (Filter f : filters) {
            if (f.getOp() == FilterOp.AND) {
                addConjuncts((List<Filter>) f.getValue(), conjuncts);
            } else {
                conjuncts.add(f);
            }
        }
    }

    /**
     * Like the implicit && of PostGIS ST_Intersects and friends: a spatial
     * predicate whose truth implies that the envelopes intersect narrows the index
     * query to its envelope, and the exact predicate runs on the hits.
     *
     * @return intersection of the envelopes of such conjuncts, a null Envelope if
     *         they are disjoint, or null if there are none
     */
    private static Envelope getIndexQuery(List<Filter> conjuncts) {
        Envelope query = null;
        for (Filter f : conjuncts) {
            if (!isEnvelopeIntersecting(f)) {
                continue;
            }
            Envelope e = ((Geometry) f.getValue()).getEnvelopeInternal();
            query = query == null ? new Envelope(e) : query.intersection(e);
        }
        return query;
    }

    private static boolean isEnvelopeIntersecting(Filter f) {
        if (!(f.getValue() instanceof Geometry)) {
            return false;
        }
        switch (f.getOp()) {
        case INTERSECTS_INDEX:
        case INTERSECTS:
        case EQUALS:
        case TOUCHES:
        case WITHIN:
        case OVERLAPS:
        case CROSSES:
        case CONTAINS:
            return true;
        default:
            // DISJOINT does not imply that the envelopes intersect
            return false;
        }
    }

    private static boolean useIndex(FlatgeobufFeatureType ft, Envelope query) {
        if (query == null) {
            return false;
        }
        Envelope all = ft.fgb.header.envelope();
        return all == null || !query.covers(all);
    }

    /**
     * Every hit's bbox intersects the index query, the intersection of all
     * spatial conjuncts' envelopes, and a hit's bbox is its feature's envelope
     */
    private static boolean isImpliedByHit(Filter f) {
        return f.getOp() == FilterOp.INTERSECTS_INDEX;
    }

    /**
     * A hit whose bbox is inside the index query is inside every conjunct's
     * envelope, so it intersects every rectangle
     */
    private static boolean isImpliedByContainedHit(Filter f) {
        return isImpliedByHit(f) || f.getOp() == FilterOp.INTERSECTS && ((Geometry) f.getValue()).isRectangle();
    }

    /**
     * @param implied conjuncts that hold for every feature the predicate is tested on
     * @return AND of the other conjuncts, null if nothing is left to test
     */
    private Predicate<FlatgeobufFeatureValueProvider> and(FlatgeobufFeatureType ft, List<Filter> conjuncts, Predicate<Filter> implied) {
        Predicate<FlatgeobufFeatureValueProvider> and = null;
        for (Filter f : conjuncts) {
            if (implied.test(f)) {
                continue;
            }
            Predicate<FlatgeobufFeatureValueProvider> p = FlatgeobufPredicates.toPredicate(ft.fgb.header.columns(), f);
            if (p != null) {
                and = and == null ? p : and.and(p);
            }
        }
        return and;
    }

    private static Predicate<FlatgeobufFeatureValueProvider> orPassAll(Predicate<FlatgeobufFeatureValueProvider> p) {
        return p != null ? p : __ -> true;
    }

    private static int[] select(FlatgeobufFeatureType ft, List<HakunaProperty> properties, QueryContext ctx) {
        List<FlatgeobufColumn> columns = ft.fgb.header.columns();
        int[] indexMap = new int[properties.size()];
        for (int i = 0; i < properties.size(); i++) {
            indexMap[i] = FlatgeobufFeatureValueProvider.indexOf(columns, properties.get(i));
        }
        return indexMap;
    }

}
