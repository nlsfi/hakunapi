package fi.nls.hakunapi.source.flatgeobuf.geometry;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

import org.junit.Test;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.MultiPolygon;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.io.WKTReader;

public class IntersectsRectangleTest {

    private static final GeometryFactory GF = new GeometryFactory();

    private static final String POLYGON_WITH_HOLE = "POLYGON ((0 0, 10 0, 10 10, 0 10, 0 0), (3 3, 7 3, 7 7, 3 7, 3 3))";

    @Test
    public void testVertexInside() throws Exception {
        assertIntersects(true, "POLYGON ((0 0, 10 0, 5 5, 0 0))", new Envelope(4, 6, 4, 6));
    }

    @Test
    public void testSegmentCrossesWithoutVertexInside() throws Exception {
        // A thin triangle whose long edges pass through the rectangle, all vertices outside
        assertIntersects(true, "POLYGON ((-10 4.9, 20 4.9, 20 5.1, -10 4.9))", new Envelope(4, 6, 4, 6));
    }

    @Test
    public void testRectangleInsidePolygon() throws Exception {
        assertIntersects(true, POLYGON_WITH_HOLE, new Envelope(1, 2, 1, 2));
    }

    @Test
    public void testRectangleInsideHole() throws Exception {
        assertIntersects(false, POLYGON_WITH_HOLE, new Envelope(4, 6, 4, 6));
    }

    @Test
    public void testRectangleCoversHole() throws Exception {
        assertIntersects(true, POLYGON_WITH_HOLE, new Envelope(2, 8, 2, 8));
    }

    @Test
    public void testTouchingEdge() throws Exception {
        assertIntersects(true, "POLYGON ((0 0, 10 0, 10 10, 0 10, 0 0))", new Envelope(10, 12, 2, 4));
    }

    @Test
    public void testTouchingCorner() throws Exception {
        assertIntersects(true, "POLYGON ((0 0, 10 0, 10 10, 0 10, 0 0))", new Envelope(10, 12, 10, 12));
    }

    @Test
    public void testDisjointInsideBbox() throws Exception {
        // The rectangle is inside the triangle's bbox but outside the triangle
        assertIntersects(false, "POLYGON ((0 0, 10 0, 0 10, 0 0))", new Envelope(8, 9, 8, 9));
    }

    @Test
    public void testPolygonInsideRectangle() throws Exception {
        assertIntersects(true, "POLYGON ((1 1, 2 1, 2 2, 1 1))", new Envelope(0, 10, 0, 10));
    }

    @Test
    public void testMultiPolygonOnlySecondPartHits() throws Exception {
        assertIntersects(true, "MULTIPOLYGON (((0 0, 1 0, 1 1, 0 1, 0 0)), ((20 20, 30 20, 30 30, 20 30, 20 20)))", new Envelope(25, 26, 25, 26));
        assertIntersects(false, "MULTIPOLYGON (((0 0, 1 0, 1 1, 0 1, 0 0)), ((20 20, 30 20, 30 30, 20 30, 20 20)))", new Envelope(5, 6, 5, 6));
    }

    @Test
    public void testRingsWithoutClosingVertex() throws Exception {
        // The spec does not require the ring to repeat its first vertex, the test closes it
        HakunaGeometryFgbBase g = toFgb((Polygon) new WKTReader().read("POLYGON ((0 0, 10 0, 0 10, 0 0))"), true);
        assertTrue(g.intersectsRectangle(-1, 4, 0, 5));
        assertFalse(g.intersectsRectangle(8, 8, 9, 9));
    }

    @Test
    public void testRandomAgainstJTS() throws Exception {
        Random r = new Random(42);
        Geometry[] geometries = {
                new WKTReader().read(POLYGON_WITH_HOLE),
                new WKTReader().read("POLYGON ((0 0, 10 0, 0 10, 0 0))"),
                new WKTReader().read("MULTIPOLYGON (((0 0, 4 0, 4 4, 0 4, 0 0), (1 1, 3 1, 3 3, 1 3, 1 1)), ((6 6, 10 6, 8 10, 6 6)))"),
        };
        int hits = 0;
        for (int i = 0; i < 20_000; i++) {
            // Integer corners hit edges and vertices exactly
            double x1 = r.nextInt(14) - 2;
            double y1 = r.nextInt(14) - 2;
            double x2 = x1 + r.nextInt(5);
            double y2 = y1 + r.nextInt(5);
            Envelope rect = new Envelope(x1, x2, y1, y2);
            for (Geometry g : geometries) {
                boolean expected = GF.toGeometry(rect).intersects(g);
                assertEquals(g + " " + rect, expected, toFgb(g).intersectsRectangle(x1, y1, x2, y2));
                if (expected) {
                    hits++;
                }
            }
        }
        assertTrue(hits > 1000);
    }

    private static void assertIntersects(boolean expected, String wkt, Envelope rect) throws Exception {
        Geometry g = new WKTReader().read(wkt);
        // The expectation itself is JTS intersects
        assertEquals(expected, GF.toGeometry(rect).intersects(g));
        assertEquals(expected, toFgb(g).intersectsRectangle(rect.getMinX(), rect.getMinY(), rect.getMaxX(), rect.getMaxY()));
    }

    static HakunaGeometryFgbBase toFgb(Geometry g) {
        return toFgb(g, false);
    }

    static HakunaGeometryFgbBase toFgb(Geometry g, boolean dropClosingVertex) {
        ByteBuffer bb = ByteBuffer.allocate(1 << 16).order(ByteOrder.LITTLE_ENDIAN);
        HakunaGeometryFgbBase fgb;
        int table;
        if (g instanceof MultiPolygon mp) {
            table = writeMultiPolygon(bb, mp);
            fgb = new HakunaMultiPolygonGeometryFgb(0);
        } else {
            table = writePolygon(bb, (Polygon) g, dropClosingVertex);
            fgb = new HakunaPolygonGeometryFgb(0);
        }
        fgb.set(MemorySegment.ofArray(bb.array()), table);
        return fgb;
    }

    /**
     * Writes a Geometry table with ends (slot 4) and xy (slot 6): vtable, table,
     * then the vectors. Returns the position of the table.
     */
    private static int writePolygon(ByteBuffer bb, Polygon p, boolean dropClosingVertex) {
        int vtable = bb.position();
        bb.putShort((short) 8).putShort((short) 12).putShort((short) 4).putShort((short) 8);
        int table = bb.position();
        bb.putInt(table - vtable);
        int endsField = bb.position();
        bb.putInt(0);
        int xyField = bb.position();
        bb.putInt(0);

        int numRings = 1 + p.getNumInteriorRing();
        int ends = bb.position();
        bb.putInt(numRings);
        int end = 0;
        for (int i = 0; i < numRings; i++) {
            end += ring(p, i).getNumPoints() - (dropClosingVertex ? 1 : 0);
            bb.putInt(end);
        }
        int xy = bb.position();
        bb.putInt(2 * end);
        for (int i = 0; i < numRings; i++) {
            LinearRing ring = ring(p, i);
            int n = ring.getNumPoints() - (dropClosingVertex ? 1 : 0);
            for (int j = 0; j < n; j++) {
                bb.putDouble(ring.getCoordinateN(j).x).putDouble(ring.getCoordinateN(j).y);
            }
        }
        bb.putInt(endsField, ends - endsField);
        bb.putInt(xyField, xy - xyField);
        return table;
    }

    /**
     * Writes a Geometry table with only parts (slot 18), each part a Polygon table
     */
    private static int writeMultiPolygon(ByteBuffer bb, MultiPolygon mp) {
        int vtable = bb.position();
        bb.putShort((short) 20).putShort((short) 8);
        for (int slot = 4; slot < 18; slot += 2) {
            bb.putShort((short) 0);
        }
        bb.putShort((short) 4);
        int table = bb.position();
        bb.putInt(table - vtable);
        int partsField = bb.position();
        bb.putInt(0);

        int n = mp.getNumGeometries();
        int parts = bb.position();
        bb.putInt(n);
        int first = bb.position();
        bb.position(first + 4 * n);
        for (int i = 0; i < n; i++) {
            int part = writePolygon(bb, (Polygon) mp.getGeometryN(i), false);
            int element = first + 4 * i;
            bb.putInt(element, part - element);
        }
        bb.putInt(partsField, parts - partsField);
        return table;
    }

    private static LinearRing ring(Polygon p, int i) {
        return i == 0 ? p.getExteriorRing() : p.getInteriorRingN(i - 1);
    }

}
