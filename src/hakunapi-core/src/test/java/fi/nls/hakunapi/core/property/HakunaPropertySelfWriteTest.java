package fi.nls.hakunapi.core.property;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.Test;

import fi.nls.hakunapi.core.FeatureWriter;
import fi.nls.hakunapi.core.ObjectArrayValueContainer;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.geom.HakunaGeometry;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.geom.HakunaPoint2D;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyBoolean;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyDate;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyDouble;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyFloat;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyInt;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyLong;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyString;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyTimestamp;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyTimestamptz;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyUUID;
import fi.nls.hakunapi.core.schemas.Link;

public class HakunaPropertySelfWriteTest {

    private static final HakunaPropertyType[] TYPES = {
            HakunaPropertyType.BOOLEAN,
            HakunaPropertyType.INT,
            HakunaPropertyType.LONG,
            HakunaPropertyType.FLOAT,
            HakunaPropertyType.DOUBLE,
            HakunaPropertyType.DATE,
            HakunaPropertyType.TIMESTAMP,
            HakunaPropertyType.TIMESTAMPTZ,
            HakunaPropertyType.STRING,
            HakunaPropertyType.UUID,
            HakunaPropertyType.JSON
    };

    @Test
    public void testWritesAsTheSimplePropertyWriter() throws Exception {
        for (HakunaPropertyType type : TYPES) {
            for (boolean nullable : new boolean[] { true, false }) {
                HakunaProperty prop = create(type, nullable);
                HakunaPropertyWriter expected = HakunaPropertyWriters.getSimplePropertyWriter("p", type, nullable);
                ValueProvider vp = values(sample(type));
                assertEquals(write(expected, vp), write(prop, vp));
                if (nullable) {
                    vp = values((Object) null);
                    assertEquals(write(expected, vp), write(prop, vp));
                }
            }
        }
    }

    @Test
    public void testNotNullablePrimitiveSkipsIsNull() throws Exception {
        HakunaPropertyType[] primitives = {
                HakunaPropertyType.BOOLEAN,
                HakunaPropertyType.INT,
                HakunaPropertyType.LONG,
                HakunaPropertyType.FLOAT,
                HakunaPropertyType.DOUBLE
        };
        for (HakunaPropertyType type : primitives) {
            ObjectArrayValueContainer vp = new ObjectArrayValueContainer(1) {
                @Override
                public boolean isNull(int i) {
                    throw new AssertionError("isNull called for " + type);
                }
            };
            vp.setObject(0, sample(type));
            assertEquals("p=" + sample(type) + ";", write(create(type, false), vp));
        }
    }

    @Test
    public void testCustomWriterIsUsed() throws Exception {
        HakunaPropertyInt hidden = new HakunaPropertyInt("p", "t", "c", true, false, HakunaPropertyWriters.HIDDEN);
        assertSame(HakunaPropertyWriters.HIDDEN, hidden.getPropertyWriter());
        assertEquals("", write(hidden, values(42)));

        HakunaPropertyInt custom = new HakunaPropertyInt("p", "t", "c", true, false, (vp, i, w) -> w.writeProperty("custom", "x"));
        assertEquals("custom=x;", write(custom, values(42)));
    }

    @Test
    public void testGetPropertyWriterWritesAsWrite() throws Exception {
        for (HakunaPropertyType type : TYPES) {
            HakunaProperty prop = create(type, true);
            HakunaPropertyWriter writer = prop.getPropertyWriter();
            assertNotSame(HakunaPropertyWriters.HIDDEN, writer);
            ValueProvider vp = values(sample(type));
            assertEquals(write(prop, vp), write(writer, vp));
        }
    }

    @Test
    public void testGeometry() throws Exception {
        HakunaGeometry g = new HakunaPoint2D(1, 2, 3067);
        int[] srid = { 3067 };

        HakunaPropertyGeometry def = new HakunaPropertyGeometry("geom", "t", "c", true, HakunaGeometryType.GEOMETRY, srid, 3067, 2, true);
        HakunaPropertyGeometry other = new HakunaPropertyGeometry("geom", "t", "c", true, HakunaGeometryType.GEOMETRY, srid, 3067, 2, false);
        for (Object v : new Object[] { g, null }) {
            ValueProvider vp = values(v);
            assertEquals(write(HakunaPropertyWriters.getGeometryPropertyWriter("geom", true), vp), write(def, vp));
            assertEquals(write(HakunaPropertyWriters.getGeometryPropertyWriter("geom", false), vp), write(other, vp));
        }
        assertEquals("geometry:geom=POINT;", write(def, values(g)));
        assertEquals("geom=POINT;", write(other, values(g)));

        HakunaPropertyGeometry point = def.withGeometryType(HakunaGeometryType.POINT);
        assertEquals(HakunaGeometryType.POINT, point.getGeometryType());
        assertEquals("geometry:geom=POINT;", write(point, values(g)));

        HakunaPropertyGeometry hidden = new HakunaPropertyGeometry("geom", "t", "c", true, HakunaGeometryType.GEOMETRY, srid, 3067, 2, HakunaPropertyWriters.HIDDEN);
        assertSame(HakunaPropertyWriters.HIDDEN, hidden.withGeometryType(HakunaGeometryType.POINT).getPropertyWriter());
    }

    private static HakunaProperty create(HakunaPropertyType type, boolean nullable) {
        switch (type) {
        case BOOLEAN:
            return new HakunaPropertyBoolean("p", "t", "c", nullable, false);
        case INT:
            return new HakunaPropertyInt("p", "t", "c", nullable, false);
        case LONG:
            return new HakunaPropertyLong("p", "t", "c", nullable, false);
        case FLOAT:
            return new HakunaPropertyFloat("p", "t", "c", nullable, false);
        case DOUBLE:
            return new HakunaPropertyDouble("p", "t", "c", nullable, false);
        case DATE:
            return new HakunaPropertyDate("p", "t", "c", nullable, false);
        case TIMESTAMP:
            return new HakunaPropertyTimestamp("p", "t", "c", nullable, false);
        case TIMESTAMPTZ:
            return new HakunaPropertyTimestamptz("p", "t", "c", nullable, false);
        case STRING:
            return new HakunaPropertyString("p", "t", "c", nullable, false);
        case UUID:
            return new HakunaPropertyUUID("p", "t", "c", nullable, false);
        case JSON:
            return new HakunaPropertyJSON("p", "t", "c", type, nullable, false);
        default:
            throw new IllegalArgumentException();
        }
    }

    private static Object sample(HakunaPropertyType type) {
        switch (type) {
        case BOOLEAN:
            return true;
        case INT:
            return 42;
        case LONG:
            return 9876543210L;
        case FLOAT:
            return 2.5f;
        case DOUBLE:
            return 1.5;
        case DATE:
            return LocalDate.of(2026, 10, 2);
        case TIMESTAMP:
            return LocalDateTime.of(2026, 10, 2, 12, 34, 56);
        case TIMESTAMPTZ:
            return Instant.parse("2026-10-02T12:34:56Z");
        case STRING:
            return "foo";
        case UUID:
            return UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
        case JSON:
            return "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
        default:
            throw new IllegalArgumentException();
        }
    }

    private static ValueProvider values(Object value) {
        ObjectArrayValueContainer vp = new ObjectArrayValueContainer(1) {
            @Override
            public byte[] getJSON(int i) {
                return (byte[]) getObject(i);
            }
        };
        vp.setObject(0, value);
        return vp;
    }

    private static String write(HakunaProperty prop, ValueProvider vp) throws Exception {
        RecordingWriter w = new RecordingWriter();
        prop.write(vp, 0, w);
        return w.sb.toString();
    }

    private static String write(HakunaPropertyWriter writer, ValueProvider vp) throws Exception {
        RecordingWriter w = new RecordingWriter();
        writer.write(vp, 0, w);
        return w.sb.toString();
    }

    private static class RecordingWriter implements FeatureWriter {

        private final StringBuilder sb = new StringBuilder();

        private void add(String name, Object value) {
            sb.append(name).append('=').append(value).append(';');
        }

        @Override
        public void init(OutputStream out, SRIDCode srid) {}
        @Override
        public void end(boolean timeStamp, List<Link> links, int numberReturned) {}
        @Override
        public void writeTimeStamp() {}
        @Override
        public void writeLinks(List<Link> link) {}
        @Override
        public void writeNumberReturned(int numberReturned) {}
        @Override
        public void writeAttribute(String name, String value) {}
        @Override
        public void writeStartObject(String name) {}
        @Override
        public void writeCloseObject() {}
        @Override
        public void writeStartArray(String name) {}
        @Override
        public void writeCloseArray() {}
        @Override
        public void close() {}

        @Override
        public void writeGeometry(String name, HakunaGeometry geometry) {
            add("geometry:" + name, geometry == null ? null : "POINT");
        }
        @Override
        public void writeProperty(String name, HakunaGeometry geometry) {
            add(name, "POINT");
        }
        @Override
        public void writeProperty(String name, String value) {
            add(name, value);
        }
        @Override
        public void writeProperty(String name, LocalDate value) {
            add(name, value);
        }
        @Override
        public void writeProperty(String name, LocalDateTime value) {
            add(name, value);
        }
        @Override
        public void writeProperty(String name, Instant value) {
            add(name, value);
        }
        @Override
        public void writeProperty(String name, boolean value) {
            add(name, value);
        }
        @Override
        public void writeProperty(String name, int value) {
            add(name, value);
        }
        @Override
        public void writeProperty(String name, long value) {
            add(name, value);
        }
        @Override
        public void writeProperty(String name, float value) {
            add(name, value);
        }
        @Override
        public void writeProperty(String name, double value) {
            add(name, value);
        }
        @Override
        public void writeNullProperty(String name) {
            add(name, "null");
        }
        @Override
        public void writeJsonProperty(String name, byte[] bytes) {
            add(name, new String(bytes, StandardCharsets.UTF_8));
        }

    }

}
