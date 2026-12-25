package fi.nls.hakunapi.simple.duckdb;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.Test;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.ByteOrderValues;
import org.locationtech.jts.io.WKBWriter;
import org.locationtech.jts.io.WKTReader;

import fi.nls.hakunapi.core.GeometryWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometryEWKB;
import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.projection.EWKBTransformer;
import fi.nls.hakunapi.core.projection.JTSTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;

public class HakunaGeometryDuckDBTest {

    private static final String MULTIPOLYGON = "MULTIPOLYGON (((0 0, 10 0, 10 10, 0 10, 0 0), (2 2, 2 3, 3 3, 2 2)), ((20 20, 30 20, 30 30, 20 20)))";

    @Test
    public void testWritesAsEWKBDoes() throws Exception {
        Geometry g = new WKTReader().read(MULTIPOLYGON);
        for (int byteOrder : new int[] { ByteOrderValues.LITTLE_ENDIAN, ByteOrderValues.BIG_ENDIAN }) {
            byte[] wkb = new WKBWriter(2, byteOrder).write(g);
            assertEquals(log(new HakunaGeometryEWKB(wkb)::write), log(view(wkb)::write));
        }
    }

    @Test
    public void testDimensions() throws Exception {
        // ISO: 1000 + type for Z
        ByteBuffer bb = ByteBuffer.allocate(1 + 4 + 3 * 8).order(ByteOrder.LITTLE_ENDIAN);
        bb.put((byte) 1).putInt(1001).putDouble(1).putDouble(2).putDouble(3);
        HakunaGeometryDuckDB point = view(bb.array());
        assertEquals(1, point.getWKBType());
        assertEquals(3, point.getDimension());
        assertEquals("init POINT 3;xyz 1.0 2.0 3.0;end;", log(point::write));

        // EWKB: high bit flag for Z, as JTS writes it
        Geometry line = new WKTReader().read("LINESTRING Z (1 2 3, 4 5 6)");
        HakunaGeometryDuckDB ewkb = view(new WKBWriter(3).write(line));
        assertEquals(2, ewkb.getWKBType());
        assertEquals(3, ewkb.getDimension());
        assertEquals("init LINESTRING 3;start;xyz 1.0 2.0 3.0;xyz 4.0 5.0 6.0;endring;end;", log(ewkb::write));
    }

    @Test
    public void testResetAndCopies() throws Exception {
        byte[] a = new WKBWriter(2).write(new WKTReader().read("POINT (1 2)"));
        byte[] b = new WKBWriter(2).write(new WKTReader().read("LINESTRING (3 4, 5 6)"));
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment sa = copy(arena, a);
            MemorySegment sb = copy(arena, b);
            HakunaGeometryDuckDB g = new HakunaGeometryDuckDB();

            g.reset(sa.address(), a.length);
            assertEquals("init POINT 2;xy 1.0 2.0;end;", log(g::write));
            // write() can be repeated, it does not consume the view
            assertEquals("init POINT 2;xy 1.0 2.0;end;", log(g::write));

            g.reset(sb.address(), b.length);
            assertEquals("init LINESTRING 2;start;xy 3.0 4.0;xy 5.0 6.0;endring;end;", log(g::write));
            assertArrayEquals(b, g.toEWKB());
            assertEquals(b.length, g.getWKBLength());
            assertArrayEquals(b, g.toWKB());
            assertEquals("LINESTRING (3 4, 5 6)", g.toJTSGeometry().toText());
            assertEquals(3, g.boundedBy().getMinX(), 0.0);
            assertEquals(6, g.boundedBy().getMaxY(), 0.0);
        }
    }

    /** Transforming in place gives what transforming the JTS geometry does, or is not offered */
    @Test
    public void testTransformInPlace() throws Exception {
        String[] inPlace = { "POINT (1 2)", "LINESTRING (1 2, 3 4, 5 6)", MULTIPOLYGON,
                "POLYGON ((0 0, 10 0, 10 10, 0 10, 0 0), (2 2, 2 3, 3 3, 2 2))", "MULTIPOINT ((1 2), (3 4))",
                "MULTILINESTRING ((1 2, 3 4), (5 6, 7 8, 9 10))" };
        String[] viaJTS = { "POINT EMPTY", "LINESTRING EMPTY", "POLYGON EMPTY", "MULTIPOINT EMPTY",
                "MULTILINESTRING EMPTY", "MULTIPOLYGON EMPTY", "MULTIPOLYGON (EMPTY, ((0 0, 1 0, 1 1, 0 0)))",
                "GEOMETRYCOLLECTION (POINT (1 2))" };
        for (int byteOrder : new int[] { ByteOrderValues.LITTLE_ENDIAN, ByteOrderValues.BIG_ENDIAN }) {
            for (String wkt : inPlace) {
                Geometry g = new WKTReader().read(wkt);
                byte[] wkb = new WKBWriter(2, byteOrder).write(g);
                assertTrue(wkt, view(wkb).isTransformableInPlace());
                assertTransforms(wkb);
            }
            for (String wkt : viaJTS) {
                assertFalse(wkt, view(new WKBWriter(2, byteOrder).write(new WKTReader().read(wkt))).isTransformableInPlace());
            }
        }
        assertFalse(view(new WKBWriter(3).write(new WKTReader().read("POINT Z (1 2 3)"))).isTransformableInPlace());

        // JTS reads these as an empty point
        assertFalse(view(point(Double.NaN, 1)).isTransformableInPlace());
        assertFalse(view(point(1, Double.NaN)).isTransformableInPlace());
        assertFalse(view(point(Double.NaN, Double.NaN)).isTransformableInPlace());

        // In a line a NaN is a coordinate
        byte[] line = new WKBWriter(2, ByteOrderValues.LITTLE_ENDIAN).write(new WKTReader().read("LINESTRING (1 2, 3 4, 5 6)"));
        ByteBuffer.wrap(line).order(ByteOrder.LITTLE_ENDIAN).putDouble(1 + 4 + 4 + 16, Double.NaN);
        assertTransforms(line);

        // JTS closes this
        ByteBuffer open = ByteBuffer.allocate(1 + 4 + 4 + 4 + 4 * 16).order(ByteOrder.LITTLE_ENDIAN);
        open.put((byte) 1).putInt(3).putInt(1).putInt(4);
        for (double d : new double[] { 0, 0, 1, 0, 1, 1, 0, 1 }) {
            open.putDouble(d);
        }
        assertFalse(view(open.array()).isTransformableInPlace());
    }

    private static byte[] point(double x, double y) {
        return ByteBuffer.allocate(21).order(ByteOrder.LITTLE_ENDIAN).put((byte) 1).putInt(1).putDouble(x).putDouble(y).array();
    }

    private static void assertTransforms(byte[] wkb) throws Exception {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment s = copy(arena, wkb);
            HakunaGeometryDuckDBInPlace g = new HakunaGeometryDuckDBInPlace(arena);
            // Twice, the second reuses the copy of the first
            for (int i = 0; i < 2; i++) {
                g.reset(s.address(), wkb.length);
                Geometry jts = g.toJTSGeometry();
                jts.apply(new JTSTransformer(SHIFT));
                jts.setSRID(3857);
                new EWKBTransformer(SHIFT).transform(g);
                assertEquals(log(new HakunaGeometryJTS(jts)::write), log(g::write));
                assertEquals(3857, g.getSrid());
                assertArrayEquals(new WKBWriter(2, wkb[0] == 0 ? ByteOrderValues.BIG_ENDIAN : ByteOrderValues.LITTLE_ENDIAN, true).write(jts), g.toEWKB());
                assertEquals(jts.getEnvelopeInternal(), g.boundedBy());
                // DuckDB's memory is not written to
                assertArrayEquals(wkb, s.toArray(ValueLayout.JAVA_BYTE));
            }
        }
    }

    private static final ProjectionTransformer SHIFT = new ProjectionTransformer() {
        @Override
        public void transformInPlace(double[] coords, int off, int n) {
            for (int i = off; i < off + 2 * n; i++) {
                coords[i] = coords[i] * 2 + 1000;
            }
        }

        @Override
        public int getDimension() {
            return 2;
        }

        @Override
        public int getFromSRID() {
            return 3067;
        }

        @Override
        public int getToSRID() {
            return 3857;
        }
    };

    /** A view over memory that is never freed, a few bytes per test */
    private static HakunaGeometryDuckDB view(byte[] wkb) {
        MemorySegment s = copy(Arena.global(), wkb);
        return new HakunaGeometryDuckDB().reset(s.address(), wkb.length);
    }

    private static MemorySegment copy(Arena arena, byte[] b) {
        MemorySegment s = arena.allocate(b.length);
        MemorySegment.copy(b, 0, s, ValueLayout.JAVA_BYTE, 0, b.length);
        return s;
    }

    private interface Writable {
        void write(GeometryWriter w) throws Exception;
    }

    private static String log(Writable g) throws Exception {
        StringBuilder sb = new StringBuilder();
        g.write(new GeometryWriter() {
            @Override
            public void init(HakunaGeometryType type, int srid, int dimension) {
                sb.append("init ").append(type).append(' ').append(dimension).append(';');
            }

            @Override
            public void end() {
                sb.append("end;");
            }

            @Override
            public void writeCoordinate(double x, double y) {
                sb.append("xy ").append(x).append(' ').append(y).append(';');
            }

            @Override
            public void writeCoordinate(double x, double y, double z) {
                sb.append("xyz ").append(x).append(' ').append(y).append(' ').append(z).append(';');
            }

            @Override
            public void writeCoordinate(double x, double y, double z, double m) {
                sb.append("xyzm ").append(x).append(' ').append(y).append(' ').append(z).append(' ').append(m).append(';');
            }

            @Override
            public void startRing() {
                sb.append("start;");
            }

            @Override
            public void endRing() {
                sb.append("endring;");
            }
        });
        return sb.toString();
    }

}
