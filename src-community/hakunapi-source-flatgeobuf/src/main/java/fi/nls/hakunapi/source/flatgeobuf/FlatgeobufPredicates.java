package fi.nls.hakunapi.source.flatgeobuf;

import java.util.Arrays;
import java.util.List;
import java.util.function.BinaryOperator;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.prep.PreparedGeometryFactory;

import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.filter.FilterOp;
import fi.nls.hakunapi.core.filter.LikeFilter;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.source.flatgeobuf.geometry.HakunaGeometryFgbBase;

/**
 * Filters compiled once per request into predicates tested on each feature
 */
public class FlatgeobufPredicates {

    private FlatgeobufPredicates() {}

    /**
     * @return the predicate, null for PASS
     */
    public static Predicate<FlatgeobufFeatureValueProvider> toPredicate(List<FlatgeobufColumn> columns, Filter filter) {
        switch (filter.getOp()) {
        case PASS:
            return null;
        case AND:
            return toPredicate(columns, (List<Filter>) filter.getValue(), Predicate::and);
        case OR:
            return toPredicate(columns, (List<Filter>) filter.getValue(), Predicate::or);
        case NOT:
            return toPredicate(columns, (Filter) filter.getValue()).negate();
        }

        HakunaProperty prop = filter.getProp();
        int i = FlatgeobufFeatureValueProvider.indexOf(columns, prop);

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

    private static Predicate<FlatgeobufFeatureValueProvider> toPredicate(List<FlatgeobufColumn> columns, List<Filter> filters, BinaryOperator<Predicate<FlatgeobufFeatureValueProvider>> reduce) {
        return filters.stream()
                .map(f -> toPredicate(columns, f))
                .filter(p -> p != null)
                .reduce(reduce)
                .orElseGet(() -> __ -> true);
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

}
