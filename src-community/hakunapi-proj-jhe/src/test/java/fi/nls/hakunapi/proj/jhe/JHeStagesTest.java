package fi.nls.hakunapi.proj.jhe;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import fi.nls.hakunapi.core.projection.ProjectionTransformerFactory;

public class JHeStagesTest {

    private static final double LON = 24.0;
    private static final double LAT = 60.0;
    private static final double TM35_E = 332705.1789;
    private static final double TM35_N = 6655205.4835;
    private static final double GK24_E = 24500000.0000;
    private static final double GK24_N = 6654072.8194;
    private static final double WEBMERC_X = 2671667.7790;
    private static final double WEBMERC_Y = 8399737.8898;

    private static final double DELTA_M = 1e-3;
    private static final double DELTA_DEG = 1e-8;
    private static final double DELTA_RAD = 1e-10;

    private static final JHeStages STAGES = new JHeStages(JHeExactAlgorithm.INSTANCE);
    private static final JHeMathTransformFactory MATH = new JHeMathTransformFactory(STAGES);

    // The formulae called per point, as the factory called them before the stage pipeline
    private interface PerPoint {
        void apply(double x, double y, double[] out, int off);
    }

    @Test
    public void testPipelineIsSourceToRadiansThenRadiansToTarget() {
        JHeStage[] stages = MATH.findStages(3067, 3878);
        assertEquals(2, stages.length);

        // Applying the stages by hand must match the resolved transform
        double[] byHand = { TM35_E, TM35_N };
        for (JHeStage stage : stages) {
            stage.apply(byHand, 0, 1);
        }

        double[] byTransform = { TM35_E, TM35_N };
        MATH.findMathTransform(3067, 3878).apply(byTransform, 0, 1);

        assertEquals(byTransform[0], byHand[0], 0.0);
        assertEquals(byTransform[1], byHand[1], 0.0);
    }

    // A geographic end folds its degree conversion into the neighbouring projection
    // stage, so those pairs are a single pass rather than two
    @Test
    public void testGeographicEndIsASinglePass() {
        assertEquals(1, MATH.findStages(4326, 3067).length);
        assertEquals(1, MATH.findStages(3067, 4326).length);
        assertEquals(1, MATH.findStages(3857, 4258).length);
        assertEquals(1, MATH.findStages(4258, 3878).length);

        // Neither end geographic: source projection then target projection
        assertEquals(2, MATH.findStages(3067, 3878).length);
        assertEquals(2, MATH.findStages(3067, 3857).length);
        assertEquals(2, MATH.findStages(3878, 3067).length);
    }

    @Test
    public void testDegreeAndRadianStagesAgree() {
        double lonRad = Math.toRadians(LON);
        double latRad = Math.toRadians(LAT);

        double[] deg = { LON, LAT };
        STAGES.fromGeodetic(3067, true).apply(deg, 0, 1);

        double[] rad = { lonRad, latRad };
        STAGES.fromGeodetic(3067, false).apply(rad, 0, 1);

        assertEquals(deg[0], rad[0], DELTA_M);
        assertEquals(deg[1], rad[1], DELTA_M);
        assertEquals(TM35_E, deg[0], DELTA_M);
        assertEquals(TM35_N, deg[1], DELTA_M);

        double[] back = { TM35_E, TM35_N };
        STAGES.toGeodetic(3067, true).apply(back, 0, 1);
        assertEquals(LON, back[0], DELTA_DEG);
        assertEquals(LAT, back[1], DELTA_DEG);

        back = new double[] { TM35_E, TM35_N };
        STAGES.toGeodetic(3067, false).apply(back, 0, 1);
        assertEquals(lonRad, back[0], DELTA_RAD);
        assertEquals(latRad, back[1], DELTA_RAD);
    }

    @Test
    public void testStageTransformsWholeBlockAtOffset() {
        JHeStage stage = STAGES.fromGeodetic(3067, false);

        double lonRad = Math.toRadians(LON);
        double latRad = Math.toRadians(LAT);
        double[] xy = { -1, -1, lonRad, latRad, lonRad, latRad, lonRad, latRad, -1, -1 };
        stage.apply(xy, 2, 3);

        assertEquals(-1.0, xy[0], 0.0);
        assertEquals(-1.0, xy[1], 0.0);
        for (int i = 2; i < 8; i += 2) {
            assertEquals("point " + (i / 2) + " E", TM35_E, xy[i], DELTA_M);
            assertEquals("point " + (i / 2) + " N", TM35_N, xy[i + 1], DELTA_M);
        }
        assertEquals(-1.0, xy[8], 0.0);
        assertEquals(-1.0, xy[9], 0.0);
    }

    // A single-stage pair is returned as that stage, with no wrapper around it
    @Test
    public void testSingleStagePipelineIsNotWrapped() {
        assertEquals(1, MATH.findStages(3857, 4258).length);
        assertSame(MATH.findStages(3857, 4258)[0], MATH.findMathTransform(3857, 4258));
    }

    // Every stage is built once with the tables, so resolving a pair allocates nothing
    @Test
    public void testStagesAreSharedInstances() {
        assertSame(STAGES.toGeodetic(3067, false), STAGES.toGeodetic(3067, false));
        assertSame(STAGES.fromGeodetic(3878, true), STAGES.fromGeodetic(3878, true));
        assertSame(STAGES.toGeodetic(3857, true), STAGES.toGeodetic(3857, true));

        assertSame(MATH.findStages(3067, 3878)[0], MATH.findStages(3067, 3885)[0]);

        // 3047 and 3067 are the same projection but must stay distinct SRIDs
        assertSame(STAGES.toGeodetic(3047, false), STAGES.toGeodetic(3047, false));
    }

    @Test
    public void testUnsupportedSRIDPerDirection() {
        assertThrows(IllegalArgumentException.class, () -> STAGES.toGeodetic(2393, false));
        assertThrows(IllegalArgumentException.class, () -> STAGES.fromGeodetic(2393, false));
        assertThrows(IllegalArgumentException.class, () -> STAGES.toGeodetic(4258, false));
        assertThrows(IllegalArgumentException.class, () -> STAGES.toGeodetic(3886, false));
        assertThrows(IllegalArgumentException.class, () -> STAGES.toGeodetic(3045, false));
    }

    @Test
    public void testUnsupportedSRIDNamesTheEndThatFailed() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> MATH.findStages(2393, 3067));
        assertEquals("Could not find transform from 2393", e.getMessage());

        e = assertThrows(IllegalArgumentException.class,
                () -> MATH.findStages(3067, 2393));
        assertEquals("Could not find transform to 2393", e.getMessage());
    }

    // The exact stages must give the bits the per-point formulae give: the block loop and
    // the degree folding rearrange the calls, they do not change the arithmetic
    @Test
    public void testExactPipelineIsBitIdenticalToPerPointEUREFFIN() throws Exception {
        ProjectionTransformerFactory f = new JHeProjectionTransformerFactory();

        assertBitIdentical(f, 4258, 3878, grid(LON, LAT, 0.05),
                (x, y, out, off) -> EUREFFIN.geoToGKnn(24, x, y, out, off));
        assertBitIdentical(f, 3067, 4258, grid(TM35_E, TM35_N, 5000.0),
                (x, y, out, off) -> EUREFFIN.planeToGeo(x, y, EUREFFIN.k0_TM, EUREFFIN.l0_TM35, EUREFFIN.E0_TM, out, off));
        assertBitIdentical(f, 3878, 3857, grid(GK24_E, GK24_N, 5000.0), (x, y, out, off) -> {
            EUREFFIN.gkNNtoGeoRad(24, x, y, out, off);
            EUREFFIN.geoToWebMercRad(out[off], out[off + 1], out, off);
        });
        assertBitIdentical(f, 3857, 3067, grid(WEBMERC_X, WEBMERC_Y, 5000.0), (x, y, out, off) -> {
            EUREFFIN.webMercToGeoRad(x, y, out, off);
            EUREFFIN.geoToTM35finRad(out[off], out[off + 1], out, off);
        });
        assertBitIdentical(f, 3857, 4258, grid(WEBMERC_X, WEBMERC_Y, 5000.0), (x, y, out, off) -> {
            EUREFFIN.webMercToGeoRad(x, y, out, off);
            out[off] = Math.toDegrees(out[off]);
            out[off + 1] = Math.toDegrees(out[off + 1]);
        });
    }

    private static void assertBitIdentical(ProjectionTransformerFactory f, int from, int to,
            double[] in, PerPoint perPoint) throws Exception {
        double[] expected = new double[in.length];
        for (int i = 0; i < in.length; i += 2) {
            perPoint.apply(in[i], in[i + 1], expected, i);
        }

        double[] actual = in.clone();
        f.getTransformer(from, to).transformInPlace(actual, 0, in.length / 2);

        assertArrayEquals(from + " -> " + to, bits(expected), bits(actual));
    }

    private static long[] bits(double[] xy) {
        long[] bits = new long[xy.length];
        for (int i = 0; i < xy.length; i++) {
            bits[i] = Double.doubleToRawLongBits(xy[i]);
        }
        return bits;
    }

    // 8 x 8 points, step apart, from (x0, y0)
    private static double[] grid(double x0, double y0, double step) {
        double[] xy = new double[2 * 64];
        for (int i = 0; i < 64; i++) {
            xy[2 * i] = x0 + (i % 8) * step;
            xy[2 * i + 1] = y0 + (i / 8) * step;
        }
        return xy;
    }

}
