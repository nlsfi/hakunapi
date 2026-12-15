package fi.nls.hakunapi.geojson.hakuna;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.FloatingPointFormatter;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyStatic;

/**
 * The properties of each collection prepared for writing: the name as UTF-8 and, for a static property,
 * the whole "key":value encoded. Per number formatter, since a static double is encoded with it.
 *
 * <p>One per output format, shared by all its writers: nothing here depends on the request, so the
 * first request to a collection prepares it and every later one only looks it up.
 */
public class PreparedProperties {

    private final Map<FloatingPointFormatter, Map<String, Map<String, Property>>> byFormatter = new ConcurrentHashMap<>();

    /** The prepared properties of ft for json's number formatter, by name. json encodes them if needed. */
    public Map<String, Property> get(FeatureType ft, HakunaJsonWriter json) throws IOException {
        FloatingPointFormatter formatter = json.getFormatter();
        Map<String, Map<String, Property>> byCollection = byFormatter.get(formatter);
        if (byCollection == null) {
            byCollection = new ConcurrentHashMap<>();
            Map<String, Map<String, Property>> prev = byFormatter.putIfAbsent(formatter, byCollection);
            if (prev != null) {
                byCollection = prev;
            }
        }
        // By name: the FeatureType instance may be a fresh per-request wrapper (LocalizedFeatureType)
        Map<String, Property> properties = byCollection.get(ft.getName());
        if (properties == null) {
            properties = prepare(ft, json);
            // Without computeIfAbsent: concurrent first requests may each prepare, the results are equal
            Map<String, Property> prev = byCollection.putIfAbsent(ft.getName(), properties);
            if (prev != null) {
                properties = prev;
            }
        }
        return properties;
    }

    private static Map<String, Property> prepare(FeatureType ft, HakunaJsonWriter json) throws IOException {
        Map<String, Property> properties = new HashMap<>();
        for (HakunaProperty prop : ft.getProperties()) {
            byte[] key = prop.getName().getBytes(StandardCharsets.UTF_8);
            if (prop instanceof HakunaPropertyStatic s) {
                properties.put(prop.getName(), Property.of(key, json.encodeField(key, s.getValue()), s.getValue()));
            } else {
                properties.put(prop.getName(), Property.of(key, null, null));
            }
        }
        return properties;
    }

    /**
     * A property's UTF-8 key and, for a static, the value it was encoded with and the encoded
     * "key":value. A write whose value matches is the same bytes whether or not it comes from the
     * static, so a match by value is always correct. Strings match by identity: the static writer
     * passes the same instance every time, and equals would cost a dynamic value a full compare.
     * Immutable, as it is shared between threads.
     */
    public static final class Property {

        public static final int NONE = 0;
        public static final int STRING = 1;
        public static final int INT = 2;
        public static final int LONG = 3;
        public static final int DOUBLE = 4;
        public static final int BOOLEAN = 5;
        public static final int NULL = 6;

        public final byte[] key;
        public final int kind;
        public final String string;
        // int, long, double (raw bits, so -0.0 and NaN do not match 0.0) or boolean (1/0)
        public final long bits;
        public final byte[] field;

        private Property(byte[] key, int kind, String string, long bits, byte[] field) {
            this.key = key;
            this.kind = kind;
            this.string = string;
            this.bits = bits;
            this.field = field;
        }

        /** field is null when there is nothing prepared, a dynamic property or one that could not be encoded. */
        public static Property of(byte[] key, byte[] field, Object value) {
            if (field == null) {
                return new Property(key, NONE, null, 0, null);
            }
            if (value == null) {
                return new Property(key, NULL, null, 0, field);
            }
            if (value instanceof String s) {
                return new Property(key, STRING, s, 0, field);
            }
            if (value instanceof Integer i) {
                return new Property(key, INT, null, i, field);
            }
            if (value instanceof Long l) {
                return new Property(key, LONG, null, l, field);
            }
            if (value instanceof Double d) {
                return new Property(key, DOUBLE, null, Double.doubleToRawLongBits(d), field);
            }
            if (value instanceof Boolean b) {
                return new Property(key, BOOLEAN, null, b ? 1 : 0, field);
            }
            return new Property(key, NONE, null, 0, null);
        }

    }

}
