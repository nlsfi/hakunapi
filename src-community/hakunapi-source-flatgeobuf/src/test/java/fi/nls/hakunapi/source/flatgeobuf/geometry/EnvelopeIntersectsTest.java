package fi.nls.hakunapi.source.flatgeobuf.geometry;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.foreign.MemorySegment;
import java.util.Random;

import org.junit.Test;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.WKTReader;

import fi.nls.hakunapi.source.flatgeobuf.FlatBuffers;

/**
 * envelopeIntersects() against JTS getEnvelopeInternal().intersects(), the
 * INTERSECTS_INDEX residual it replaces
 */
public class EnvelopeIntersectsTest {

    private static final double SENTINEL = 12345;

    @Test
    public void testRandomAgainstJTS() throws Exception {
        Random r = new Random(42);
        Geometry[] geometries = {
                new WKTReader().read("POLYGON ((0 0, 10 0, 10 10, 0 10, 0 0), (3 3, 7 3, 7 7, 3 7, 3 3))"),
                new WKTReader().read("POLYGON ((0 0, 10 0, 0 10, 0 0))"),
                new WKTReader().read("MULTIPOLYGON (((0 0, 4 0, 4 4, 0 4, 0 0), (1 1, 3 1, 3 3, 1 3, 1 1)), ((6 6, 10 6, 8 10, 6 6)))"),
                // Parts apart: the envelope covers the gap between them, no part's envelope does
                new WKTReader().read("MULTIPOLYGON (((0 0, 1 0, 1 1, 0 0)), ((9 9, 10 9, 10 10, 9 9)))"),
        };
        int hits = 0;
        int misses = 0;
        for (int i = 0; i < 20_000; i++) {
            // Integer corners and zero-area rectangles hit the envelope edges exactly
            double x1 = r.nextInt(16) - 3;
            double y1 = r.nextInt(16) - 3;
            double x2 = x1 + r.nextInt(4);
            double y2 = y1 + r.nextInt(4);
            Envelope rect = new Envelope(x1, x2, y1, y2);
            for (Geometry g : geometries) {
                boolean expected = rect.intersects(g.getEnvelopeInternal());
                assertEquals(g + " " + rect, expected, IntersectsRectangleTest.toFgb(g).envelopeIntersects(x1, y1, x2, y2));
                if (expected) {
                    hits++;
                } else {
                    misses++;
                }
            }
        }
        assertTrue(hits > 1000);
        assertTrue(misses > 1000);
    }

    @Test
    public void testGapBetweenParts() throws Exception {
        HakunaGeometryFgbBase g = IntersectsRectangleTest.toFgb(new WKTReader().read("MULTIPOLYGON (((0 0, 1 0, 1 1, 0 0)), ((9 9, 10 9, 10 10, 9 9)))"));
        assertTrue(g.envelopeIntersects(4, 4, 5, 5));
        assertFalse(g.envelopeIntersects(11, 4, 12, 5));
    }

    @Test
    public void testHoleOutsideShellIsIgnored() throws Exception {
        // Invalid, but JTS takes a Polygon's envelope from its shell only
        Geometry g = new WKTReader().read("POLYGON ((0 0, 10 0, 10 10, 0 10, 0 0), (20 20, 30 20, 30 30, 20 20))");
        assertFalse(g.getEnvelopeInternal().intersects(new Envelope(25, 26, 25, 26)));
        assertFalse(IntersectsRectangleTest.toFgb(g).envelopeIntersects(25, 25, 26, 26));
    }

    @Test
    public void testEmpty() throws Exception {
        assertFalse(IntersectsRectangleTest.toFgb(new WKTReader().read("POLYGON EMPTY")).envelopeIntersects(-1e9, -1e9, 1e9, 1e9));
        assertFalse(IntersectsRectangleTest.toFgb(new WKTReader().read("MULTIPOLYGON EMPTY")).envelopeIntersects(-1e9, -1e9, 1e9, 1e9));
        // An empty first part adds nothing
        HakunaGeometryFgbBase g = IntersectsRectangleTest.toFgb(new WKTReader().read("MULTIPOLYGON (EMPTY, ((9 9, 10 9, 10 10, 9 9)))"));
        assertTrue(g.envelopeIntersects(9, 9, 9, 9));
        assertFalse(g.envelopeIntersects(0, 0, 1, 1));
    }

    @Test
    public void testReusedAcrossFeatures() throws Exception {
        // The running envelope must not leak from one call into the next
        HakunaGeometryFgbBase g = IntersectsRectangleTest.toFgb(new WKTReader().read("MULTIPOLYGON (((0 0, 1 0, 1 1, 0 0)), ((9 9, 10 9, 10 10, 9 9)))"));
        assertFalse(g.envelopeIntersects(20, 20, 21, 21));
        assertFalse(g.envelopeIntersects(20, 20, 21, 21));
        assertTrue(g.envelopeIntersects(10, 10, 21, 21));
        assertFalse(g.envelopeIntersects(-3, -3, -2, -2));
    }

    @Test
    public void testNaNLikeJTS() throws Exception {
        // A NaN first coordinate makes an envelope that intersects everything
        HakunaGeometryFgbBase g = withNaN("POLYGON ((12345 12345, 10 0, 10 10, 12345 12345))");
        assertTrue(jtsEnvelope(Double.NaN, Double.NaN, 10, 0, 10, 10).intersects(new Envelope(100, 101, 100, 101)));
        assertTrue(g.envelopeIntersects(100, 100, 101, 101));
        // A later NaN is ignored
        g = withNaN("POLYGON ((0 0, 12345 12345, 10 10, 0 0))");
        Envelope jts = jtsEnvelope(0, 0, Double.NaN, Double.NaN, 10, 10);
        assertFalse(jts.intersects(new Envelope(100, 101, 100, 101)));
        assertFalse(g.envelopeIntersects(100, 100, 101, 101));
        assertTrue(jts.intersects(new Envelope(5, 6, 5, 6)));
        assertTrue(g.envelopeIntersects(5, 5, 6, 6));
    }

    /**
     * JTS will not build a ring whose ends are NaN, so the geometry is built with
     * a sentinel and the sentinel replaced with NaN in the FlatGeobuf bytes
     */
    private static HakunaGeometryFgbBase withNaN(String wkt) throws Exception {
        HakunaGeometryFgbBase g = IntersectsRectangleTest.toFgb(new WKTReader().read(wkt));
        MemorySegment seg = g.seg;
        for (long p = 0; p + 8 <= seg.byteSize(); p += 4) {
            if (seg.get(FlatBuffers.DOUBLE, p) == SENTINEL) {
                seg.set(FlatBuffers.DOUBLE, p, Double.NaN);
            }
        }
        return g;
    }

    private static Envelope jtsEnvelope(double... xy) {
        Envelope e = new Envelope();
        for (int i = 0; i < xy.length; i += 2) {
            e.expandToInclude(xy[i], xy[i + 1]);
        }
        return e;
    }

}
