package fi.nls.hakunapi.source.flatgeobuf;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;

import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.FeatureStream;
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

        if (isDenied(filters)) {
            return new EmptyFeatureStream();
        }

        ProjectionTransformer proj;
        try {
            proj = ft.getProjectionTransformerFactory().getTransformer(col.getFt().getGeom().getStorageSRID(), request.getSRID());
        } catch (Exception e) {
            throw new RuntimeException("Projetion transformation process failed", e);
        }

        int[] indexMap = select(ft, col.getProperties());

        List<Filter> conjuncts = new ArrayList<>();
        addConjuncts(filters, conjuncts);
        Envelope query = getIndexQuery(conjuncts);
        if (query != null && query.isNull()) {
            // Spatial conjuncts with disjoint envelopes
            return new EmptyFeatureStream();
        }
        if (useIndex(ft, query)) {
            return new FlatgeobufIndexedFeatureStream(ft.fgb, query, request.getOffset(), request.getLimit(),
                    hitFilter(ft, conjuncts), containedHitFilter(ft, conjuncts),
                    indexMap, request.getSRID(), proj);
        }
        return new FlatgeobufSequentialFeatureStream(ft.fgb, request.getOffset(), scanFilter(ft, conjuncts), indexMap, request.getSRID(), proj);
    }

    @Override
    public int getNumberMatched(GetFeatureRequest request, GetFeatureCollection col) throws Exception {
        FlatgeobufFeatureType ft = (FlatgeobufFeatureType) col.getFt();
        List<Filter> filters = col.getFilters();

        if (isDenied(filters)) {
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
                    hitFilter(ft, conjuncts), containedHitFilter(ft, conjuncts),
                    new int[0], 0, NOPProjectionTransformer.INSTANCE)) {
                return (int) stream.countRemaining();
            }
        }
        try (FlatgeobufSequentialFeatureStream stream = new FlatgeobufSequentialFeatureStream(ft.fgb, 0, scanFilter(ft, conjuncts), new int[0], 0, NOPProjectionTransformer.INSTANCE)) {
            return (int) stream.countRemaining();
        }
    }

    private static boolean isDenied(List<Filter> filters) {
        return filters.stream().anyMatch(it -> it == Filter.DENY);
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
     * What is left to test on an index hit, null if nothing
     */
    private static Predicate<FlatgeobufFeatureValueProvider> hitFilter(FlatgeobufFeatureType ft, List<Filter> conjuncts) {
        return and(ft, conjuncts, FlatgeobufFeatureProducer::isImpliedByHit);
    }

    /**
     * What is left to test on an index hit inside the index query, null if nothing
     */
    private static Predicate<FlatgeobufFeatureValueProvider> containedHitFilter(FlatgeobufFeatureType ft, List<Filter> conjuncts) {
        return and(ft, conjuncts, FlatgeobufFeatureProducer::isImpliedByContainedHit);
    }

    /**
     * Every conjunct, tested on every feature of a scan
     */
    private static Predicate<FlatgeobufFeatureValueProvider> scanFilter(FlatgeobufFeatureType ft, List<Filter> conjuncts) {
        Predicate<FlatgeobufFeatureValueProvider> p = and(ft, conjuncts, __ -> false);
        return p != null ? p : __ -> true;
    }

    /**
     * @param implied conjuncts that hold for every feature the predicate is tested on
     * @return AND of the other conjuncts, null if nothing is left to test
     */
    private static Predicate<FlatgeobufFeatureValueProvider> and(FlatgeobufFeatureType ft, List<Filter> conjuncts, Predicate<Filter> implied) {
        List<FlatgeobufColumn> columns = ft.fgb.header.columns();
        Predicate<FlatgeobufFeatureValueProvider> and = null;
        for (Filter f : conjuncts) {
            if (implied.test(f)) {
                continue;
            }
            Predicate<FlatgeobufFeatureValueProvider> p = FlatgeobufPredicates.toPredicate(columns, f);
            if (p != null) {
                and = and == null ? p : and.and(p);
            }
        }
        return and;
    }

    private static int[] select(FlatgeobufFeatureType ft, List<HakunaProperty> properties) {
        List<FlatgeobufColumn> columns = ft.fgb.header.columns();
        int[] indexMap = new int[properties.size()];
        for (int i = 0; i < properties.size(); i++) {
            indexMap[i] = FlatgeobufFeatureValueProvider.indexOf(columns, properties.get(i));
        }
        return indexMap;
    }

}
