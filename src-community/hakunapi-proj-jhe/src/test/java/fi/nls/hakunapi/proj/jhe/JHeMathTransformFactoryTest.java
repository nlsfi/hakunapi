package fi.nls.hakunapi.proj.jhe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformerFactory;

public class JHeMathTransformFactoryTest {

    // EUREF-FIN lon 24 lat 60, and the plane coordinates of that same point in
    // every supported projected CRS. Reference values from PROJ 8.2.0:
    //   echo "60 24" | cs2cs -f "%.4f" EPSG:4258 EPSG:<srid>
    // cs2cs emits them in EPSG axis order, so the northing-first ones (3046-3048,
    // 3873-3885) are swapped here -- the transforms are easting-first throughout.
    private static final double LON = 24.0;
    private static final double LAT = 60.0;
    private static final double TM34_E = 667294.8211;
    private static final double TM34_N = 6655205.4835;
    private static final double TM35_E = 332705.1789;
    private static final double TM35_N = 6655205.4835;
    private static final double TM36_E = -961.4045;
    private static final double TM36_N = 6685590.8934;
    private static final double GK19_E = 19778822.7589;
    private static final double GK19_N = 6664618.8880;
    private static final double GK24_E = 24500000.0000;
    private static final double GK24_N = 6654072.8194;
    private static final double GK31_E = 31109887.2536;
    private static final double GK31_N = 6674749.3938;
    private static final double WEBMERC_X = 2671667.7790;
    private static final double WEBMERC_Y = 8399737.8898;

    private static final double DELTA_DEG = 1e-8;

    // Every test runs all four factories against the same references, each with its own
    // projected tolerance. Measured against PROJ over Finland and beyond: exact at most
    // 0.4 um and series at most 0.7 um, so the exact one keeps main's 1 mm bound and the
    // series one gets 0.1 mm, which the 4-decimal references (rounded to 50 um) still resolve.
    // Each SIMD factory is its scalar counterpart to within nanometres (JHeSimdTest), so it gets its bound.
    private record Subject(ProjectionTransformerFactory factory, double deltaM) {}

    private static final Subject[] SUBJECTS = {
            new Subject(new JHeProjectionTransformerFactory(), 1e-3),
            new Subject(new JHeSimdProjectionTransformerFactory(), 1e-3),
            new Subject(new JHeSeriesProjectionTransformerFactory(), 1e-4),
            new Subject(new JHeSeriesSimdProjectionTransformerFactory(), 1e-4),
    };

    @Test
    public void testGeographicToProjected() throws Exception {
        for (Subject s : SUBJECTS) {
            assertTransform(s, 4258, 3046, LON, LAT, TM34_E, TM34_N);
            assertTransform(s, 4258, 3047, LON, LAT, TM35_E, TM35_N);
            assertTransform(s, 4258, 3048, LON, LAT, TM36_E, TM36_N);
            assertTransform(s, 4258, 3067, LON, LAT, TM35_E, TM35_N);
            assertTransform(s, 4258, 3857, LON, LAT, WEBMERC_X, WEBMERC_Y);

            assertTransform(s, 4258, 3873, LON, LAT, GK19_E, GK19_N);
            assertTransform(s, 4258, 3878, LON, LAT, GK24_E, GK24_N);
            assertTransform(s, 4258, 3885, LON, LAT, GK31_E, GK31_N);

            // 4326 and 84 are treated as EUREF-FIN, the ellipsoid difference is ignored
            assertTransform(s, 4326, 3067, LON, LAT, TM35_E, TM35_N);
            assertTransform(s, 84, 3067, LON, LAT, TM35_E, TM35_N);
        }
    }

    @Test
    public void testProjectedToGeographic() throws Exception {
        for (Subject s : SUBJECTS) {
            assertTransform(s, 3046, 4258, TM34_E, TM34_N, LON, LAT);
            assertTransform(s, 3047, 4258, TM35_E, TM35_N, LON, LAT);
            assertTransform(s, 3048, 4258, TM36_E, TM36_N, LON, LAT);
            assertTransform(s, 3067, 4258, TM35_E, TM35_N, LON, LAT);
            assertTransform(s, 3857, 4258, WEBMERC_X, WEBMERC_Y, LON, LAT);

            assertTransform(s, 3873, 4258, GK19_E, GK19_N, LON, LAT);
            assertTransform(s, 3878, 4258, GK24_E, GK24_N, LON, LAT);
            assertTransform(s, 3885, 4258, GK31_E, GK31_N, LON, LAT);

            assertTransform(s, 3067, 4326, TM35_E, TM35_N, LON, LAT);
        }
    }

    @Test
    public void testProjectedToProjected() throws Exception {
        for (Subject s : SUBJECTS) {
            assertTransform(s, 3067, 3046, TM35_E, TM35_N, TM34_E, TM34_N);
            assertTransform(s, 3067, 3048, TM35_E, TM35_N, TM36_E, TM36_N);
            assertTransform(s, 3067, 3857, TM35_E, TM35_N, WEBMERC_X, WEBMERC_Y);
            assertTransform(s, 3067, 3878, TM35_E, TM35_N, GK24_E, GK24_N);
            assertTransform(s, 3857, 3067, WEBMERC_X, WEBMERC_Y, TM35_E, TM35_N);
        }
    }

    // Every GKnn source pair used to decode the zone meridian from the TARGET SRID,
    // yielding NaN for the 3046-3048/3067 targets and a silently wrong result for 3857
    @Test
    public void testGKnnSourceZoneFromSourceSRID() throws Exception {
        for (Subject s : SUBJECTS) {
            assertTransform(s, 3878, 3067, GK24_E, GK24_N, TM35_E, TM35_N);
            assertTransform(s, 3878, 3047, GK24_E, GK24_N, TM35_E, TM35_N);
            assertTransform(s, 3878, 3046, GK24_E, GK24_N, TM34_E, TM34_N);
            assertTransform(s, 3878, 3048, GK24_E, GK24_N, TM36_E, TM36_N);
            assertTransform(s, 3878, 3857, GK24_E, GK24_N, WEBMERC_X, WEBMERC_Y);
            assertTransform(s, 3873, 3885, GK19_E, GK19_N, GK31_E, GK31_N);
        }
    }

    // Every other case of the to == 4258 branch returns degrees; this one returned radians
    @Test
    public void testWebMercatorToGeographicReturnsDegrees() throws Exception {
        for (Subject s : SUBJECTS) {
            double[] xy = transform(s.factory(), 3857, 4258, WEBMERC_X, WEBMERC_Y);
            assertTrue("Expected degrees, got " + xy[0] + " " + xy[1],
                    Math.abs(xy[0]) > 1.0 && Math.abs(xy[1]) > 1.0);
            assertEquals(LON, xy[0], DELTA_DEG);
            assertEquals(LAT, xy[1], DELTA_DEG);
        }
    }

    @Test
    public void testRoundTripAllSupportedPairs() throws Exception {
        int[] srids = { 4258, 4326, 3046, 3047, 3048, 3067, 3857,
                3873, 3874, 3875, 3876, 3877, 3878, 3879, 3880, 3881, 3882, 3883, 3884, 3885 };

        for (Subject s : SUBJECTS) {
            for (int from : srids) {
                double[] start = transform(s.factory(), 4258, from, LON, LAT);
                for (int to : srids) {
                    double[] there = transform(s.factory(), from, to, start[0], start[1]);
                    double[] back = transform(s.factory(), to, from, there[0], there[1]);
                    double delta = isGeographic(from) ? 1e-7 : s.deltaM();
                    assertEquals(from + " -> " + to + " -> " + from + " x", start[0], back[0], delta);
                    assertEquals(from + " -> " + to + " -> " + from + " y", start[1], back[1], delta);
                }
            }
        }
    }

    @Test
    public void testEquivalentSRIDsAreNOP() throws Exception {
        for (Subject s : SUBJECTS) {
            assertTrue(s.factory().getTransformer(3067, 3067).isNOP());
            assertTrue(s.factory().getTransformer(4258, 4326).isNOP());
            assertTrue(s.factory().getTransformer(4326, 84).isNOP());
            assertFalse(s.factory().getTransformer(3067, 4258).isNOP());
        }
    }

    @Test
    public void testUnsupportedSRID() throws Exception {
        for (Subject s : SUBJECTS) {
            assertThrows(IllegalArgumentException.class, () -> s.factory().getTransformer(2393, 3067));
            assertThrows(IllegalArgumentException.class, () -> s.factory().getTransformer(3067, 2393));
        }
    }

    @Test
    public void testTransformsManyPointsAtOffset() throws Exception {
        for (Subject s : SUBJECTS) {
            ProjectionTransformer t = s.factory().getTransformer(4258, 3067);
            double[] xy = { 0, 0, LON, LAT, LON, LAT, 0, 0 };
            t.transformInPlace(xy, 2, 2);

            assertEquals(0.0, xy[0], 0.0);
            assertEquals(0.0, xy[1], 0.0);
            assertEquals(TM35_E, xy[2], s.deltaM());
            assertEquals(TM35_N, xy[3], s.deltaM());
            assertEquals(TM35_E, xy[4], s.deltaM());
            assertEquals(TM35_N, xy[5], s.deltaM());
            assertEquals(0.0, xy[6], 0.0);
            assertEquals(0.0, xy[7], 0.0);
        }
    }

    // transformInPlace over a whole ring: only the first point used to be transformed,
    // because the per-point loop never advanced dstOff
    @Test
    public void testTransformsEveryPointOfARing() throws Exception {
        for (Subject s : SUBJECTS) {
            ProjectionTransformer t = s.factory().getTransformer(4258, 3067);
            double[] ring = { LON, LAT, LON, LAT, LON, LAT, LON, LAT };
            t.transformInPlace(ring, 0, 4);

            for (int i = 0; i < ring.length; i += 2) {
                assertEquals("point " + (i / 2) + " x", TM35_E, ring[i], s.deltaM());
                assertEquals("point " + (i / 2) + " y", TM35_N, ring[i + 1], s.deltaM());
            }
        }
    }

    // Over 16 points, so the SIMD factories take their lanes, with a tail that is not a whole lane
    @Test
    public void testBlockAgreesWithReferenceInBothDirections() throws Exception {
        int n = 33;
        for (Subject s : SUBJECTS) {
            double[] xy = new double[2 * n];
            for (int i = 0; i < n; i++) {
                xy[2 * i] = LON;
                xy[2 * i + 1] = LAT;
            }
            s.factory().getTransformer(4258, 3878).transformInPlace(xy, 0, n);
            for (int i = 0; i < n; i++) {
                assertEquals("x at " + i, GK24_E, xy[2 * i], s.deltaM());
                assertEquals("y at " + i, GK24_N, xy[2 * i + 1], s.deltaM());
            }

            s.factory().getTransformer(3878, 4258).transformInPlace(xy, 0, n);
            for (int i = 0; i < n; i++) {
                assertEquals("lon at " + i, LON, xy[2 * i], DELTA_DEG);
                assertEquals("lat at " + i, LAT, xy[2 * i + 1], DELTA_DEG);
            }
        }
    }

    // The cache is static per factory class: a second instance hands out the same transformer
    @Test
    public void testTransformerIsCachedPerFactory() throws Exception {
        for (Subject s : SUBJECTS) {
            ProjectionTransformer first = s.factory().getTransformer(3067, 4258);
            assertSame(first, s.factory().getTransformer(3067, 4258));

            ProjectionTransformerFactory other = (ProjectionTransformerFactory) s.factory().getClass()
                    .getConstructor().newInstance();
            assertSame(first, other.getTransformer(3067, 4258));
        }
    }

    private static void assertTransform(Subject s, int from, int to,
            double x, double y, double expectedX, double expectedY) throws Exception {
        double[] xy = transform(s.factory(), from, to, x, y);
        double delta = isGeographic(to) ? DELTA_DEG : s.deltaM();
        assertEquals(from + " -> " + to + " x", expectedX, xy[0], delta);
        assertEquals(from + " -> " + to + " y", expectedY, xy[1], delta);
    }

    private static boolean isGeographic(int srid) {
        return srid == 4258 || srid == 4326 || srid == 84;
    }

    private static double[] transform(ProjectionTransformerFactory f, int from, int to,
            double x, double y) throws Exception {
        double[] xy = { x, y };
        f.getTransformer(from, to).transformInPlace(xy, 0, 1);
        return xy;
    }

}
