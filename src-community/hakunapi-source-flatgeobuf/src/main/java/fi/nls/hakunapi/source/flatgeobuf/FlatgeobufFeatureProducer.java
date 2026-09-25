package fi.nls.hakunapi.source.flatgeobuf;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BinaryOperator;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.prep.PreparedGeometryFactory;

import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.QueryContext;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.filter.FilterOp;
import fi.nls.hakunapi.core.filter.LikeFilter;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.projection.NOPProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.util.EmptyFeatureStream;
import fi.nls.hakunapi.source.flatgeobuf.geometry.HakunaGeometryFgbBase;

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
            return (int) ft.fgb.meta.featuresCount();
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
        return countFeatures(new FlatgeobufSequentialFeatureStream(ft.fgb, 0, filterFn, new int[0], 0, NOPProjectionTransformer.INSTANCE));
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
        Envelope all = ft.fgb.meta.envelope();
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
            Predicate<FlatgeobufFeatureValueProvider> p = toPredicate(ft, f);
            if (p != null) {
                and = and == null ? p : and.and(p);
            }
        }
        return and;
    }

    private static Predicate<FlatgeobufFeatureValueProvider> orPassAll(Predicate<FlatgeobufFeatureValueProvider> p) {
        return p != null ? p : __ -> true;
    }

    private int countFeatures(FeatureStream stream) throws Exception {
        int count = 0;
        try (stream) {
            while (stream.hasNext()) {
                stream.next();
                count++;
            }
        }
        return count;
    }

    private static int[] select(FlatgeobufFeatureType ft, List<HakunaProperty> properties, QueryContext ctx) {
        List<FlatgeobufColumn> allColumns = ft.fgb.meta.columns();
        int[] indexMap = new int[properties.size()];
        for (int i = 0; i < properties.size(); i++) {
            HakunaProperty property = properties.get(i);
            if (property instanceof HakunaPropertyGeometry) {
                indexMap[i] = 0;
            } else {
                indexMap[i] = 1 + indexOf(allColumns, property.getColumn());
            }
        }
        return indexMap;
    }

    private Predicate<FlatgeobufFeatureValueProvider> toPredicate(FlatgeobufFeatureType ft, List<Filter> filters, BinaryOperator<Predicate<FlatgeobufFeatureValueProvider>> reduce) {
        return filters.stream()
                .map(f -> toPredicate(ft, f))
                .filter(p -> p != null)
                .reduce(reduce)
                .orElseGet(() -> __ -> true);
    }

    private Predicate<FlatgeobufFeatureValueProvider> toPredicate(FlatgeobufFeatureType ft, Filter filter) {
        switch (filter.getOp()) {
        case PASS:
            return null;
        case AND:
            return toPredicate(ft, (List<Filter>) filter.getValue(), Predicate::and);
        case OR:
            return toPredicate(ft, (List<Filter>) filter.getValue(), Predicate::or);
        case NOT:
            return toPredicate(ft, (Filter) filter.getValue()).negate();
        }

        HakunaProperty prop = filter.getProp();
        int i = prop instanceof HakunaPropertyGeometry ? 0 : indexOf(ft.fgb.meta.columns(), prop.getColumn()) + 1;

        switch (filter.getOp()) {
        case NULL:
            return vp -> vp.isNull(i);
        case NOT_NULL:
            return vp -> !vp.isNull(i);
        }

        Object value = filter.getValue();
        if (value instanceof String) {
            boolean casei = filter.isCaseInsensitive();
            String s = (String) value;
            String lc = s.toLowerCase();
            switch (filter.getOp()) {
            case EQUAL_TO:
                return casei
                        ? vp -> !vp.isNull(i) && s.equalsIgnoreCase(vp.getString(i))
                        : vp -> !vp.isNull(i) && s.equals(vp.getString(i));
            case NOT_EQUAL_TO:
                return casei 
                        ? vp -> !vp.isNull(i) && !s.equalsIgnoreCase(vp.getString(i))
                        : vp -> !vp.isNull(i) && !s.equals(vp.getString(i));
            case GREATER_THAN:
                return casei
                        ? vp -> !vp.isNull(i) && lc.compareTo(vp.getString(i).toLowerCase()) > 0
                        : vp -> !vp.isNull(i) && s.compareTo(vp.getString(i)) > 0;
            case GREATER_THAN_OR_EQUAL_TO:
                return casei
                        ? vp -> !vp.isNull(i) && lc.compareTo(vp.getString(i).toLowerCase()) >= 0
                        : vp -> !vp.isNull(i) && s.compareTo(vp.getString(i)) >= 0;
            case LESS_THAN:
                return casei
                        ? vp -> !vp.isNull(i) && lc.compareTo(vp.getString(i).toLowerCase()) < 0
                        : vp -> !vp.isNull(i) && s.compareTo(vp.getString(i)) < 0;
            case LESS_THAN_OR_EQUAL_TO:
                return casei
                        ? vp -> !vp.isNull(i) && lc.compareTo(vp.getString(i).toLowerCase()) <= 0
                        : vp -> !vp.isNull(i) && s.compareTo(vp.getString(i)) <= 0;
            case LIKE:
                return toPredicate((LikeFilter) filter, i);
            case NOT_LIKE:
                return toPredicate((LikeFilter) filter, i).negate();
            }
        }
        if (value instanceof Comparable) {
            Comparable c = (Comparable) value;
            switch (filter.getOp()) {
            case EQUAL_TO:
                return vp -> !vp.isNull(i) && c.equals(vp.getObject(i));
            case NOT_EQUAL_TO:
                return vp -> !vp.isNull(i) && !c.equals(vp.getObject(i));
            case GREATER_THAN:
                return vp -> !vp.isNull(i) && c.compareTo(vp.getObject(i)) < 0;
            case GREATER_THAN_OR_EQUAL_TO:
                return vp -> !vp.isNull(i) && c.compareTo(vp.getObject(i)) >= 0;
            case LESS_THAN:
                return vp -> !vp.isNull(i) && c.compareTo(vp.getObject(i)) > 0;
            case LESS_THAN_OR_EQUAL_TO:
                return vp -> !vp.isNull(i) && c.compareTo(vp.getObject(i)) >= 0;
            }
        }
        if (value instanceof Geometry) {
            // Filter geometries are in storage CRS, so is the geometry they are tested on
            Geometry g = (Geometry) value;
            switch (filter.getOp()) {
            case INTERSECTS_INDEX: {
                Envelope env = g.getEnvelopeInternal();
                if (env.isNull()) {
                    // As JTS: an empty envelope intersects nothing, not even a NaN one
                    return __ -> false;
                }
                double minX = env.getMinX();
                double minY = env.getMinY();
                double maxX = env.getMaxX();
                double maxY = env.getMaxY();
                return vp -> {
                    HakunaGeometryFgbBase fg = vp.getStorageGeometry();
                    return fg != null && fg.envelopeIntersects(minX, minY, maxX, maxY);
                };
            }
            case INTERSECTS:
                if (g.isRectangle()) {
                    Envelope rect = g.getEnvelopeInternal();
                    double minX = rect.getMinX();
                    double minY = rect.getMinY();
                    double maxX = rect.getMaxX();
                    double maxY = rect.getMaxY();
                    return vp -> {
                        HakunaGeometryFgbBase fg = vp.getStorageGeometry();
                        return fg != null && fg.intersectsRectangle(minX, minY, maxX, maxY);
                    };
                }
                return geometry(PreparedGeometryFactory.prepare(g)::intersects);
            case EQUALS:
                return geometry(g::equals);
            case DISJOINT:
                return geometry(PreparedGeometryFactory.prepare(g)::disjoint);
            case TOUCHES:
                return geometry(PreparedGeometryFactory.prepare(g)::touches);
            case WITHIN:
                // The feature within g, as in ST_Within(feature, g)
                return geometry(PreparedGeometryFactory.prepare(g)::contains);
            case OVERLAPS:
                return geometry(PreparedGeometryFactory.prepare(g)::overlaps);
            case CROSSES:
                return geometry(PreparedGeometryFactory.prepare(g)::crosses);
            case CONTAINS:
                // The feature contains g, as in ST_Contains(feature, g)
                return geometry(PreparedGeometryFactory.prepare(g)::within);
            }
        }
        if (filter.getOp() == FilterOp.ARRAY_OVERLAPS) {
            final List<Object> v = (List<Object>) value;
            return vp -> !vp.isNull(i) && Arrays.stream(vp.getArray(i)).anyMatch(v::contains);
        }

        throw new IllegalArgumentException("Could not convert to predicate: " + filter.getOp() + " " + prop.getName());
    }

    private static Predicate<FlatgeobufFeatureValueProvider> geometry(Predicate<Geometry> p) {
        return vp -> {
            HakunaGeometryFgbBase fg = vp.getStorageGeometry();
            return fg != null && p.test(fg.toJTSGeometry());
        };
    }

    private static Predicate<FlatgeobufFeatureValueProvider> toPredicate(LikeFilter like, int idx) {
        char wild = like.getWildCard();
        char single = like.getSingleChar();
        char escape = like.getEscape();
        String v = (String) like.getValue();

        StringBuilder regexBuilder = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == escape) {
                if (i < v.length() - 1) {
                    regexBuilder.append('\\');
                    regexBuilder.append(v.charAt(++i));
                }
            } else if (c == wild) {
                regexBuilder.append('.');
                regexBuilder.append('*');
            } else if (c == single) {
                regexBuilder.append('.');
            } else {
                if ("\\.[]{}()<>*+-=!?^$|".indexOf(c) >= 0) {
                    regexBuilder.append('\\');
                }
                regexBuilder.append(c);
            }
        }
        String regex = regexBuilder.toString(); 

        int flags = 0;
        if (like.isCaseInsensitive()) {
            flags += Pattern.CASE_INSENSITIVE;
        }

        Pattern pattern = Pattern.compile(regex, flags);
        return vp -> !vp.isNull(idx) && pattern.matcher(vp.getString(idx)).matches();
    }

    private static int indexOf(List<FlatgeobufColumn> column, String name) {
        for (int i = 0; i < column.size(); i++) {
            if (column.get(i).name().equals(name)) {
                return i;
            }
        }
        return -1;
    }

}
