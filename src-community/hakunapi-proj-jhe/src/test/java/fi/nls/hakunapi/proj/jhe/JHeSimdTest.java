package fi.nls.hakunapi.proj.jhe;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Random;

import org.junit.Test;

import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformerFactory;

/**
 * Each SIMD factory against the scalar factory of the same algorithm.
 *
 * A stage runs the lanes over the whole lanes of a block of JHeSimd.MIN_POINTS points or more, and the
 * scalar code over everything else: shorter blocks, and the remainder beyond the last whole lane. So the
 * same coordinates take different code depending on how many of them are handed over at once. That is
 * invisible to callers at the module's accuracy and must stay so: these tests transform identical input both
 * ways and hold the two to nanometres, far inside the module's accuracy contract.
 *
 * They do not check the transforms against PROJ - JHeMathTransformFactoryTest does that, for all four
 * factories.
 */
public class JHeSimdTest {

    // SVML is accurate to a few ulp where Math is accurate to half of one, so the two paths are not
    // expected to agree bit for bit. Measured on a laptop over 1024-point blocks of every supported pair
    // and several seeds, series: at most 17 nm on projected output (a Web Mercator northing near 8.4e6 m,
    // where one ulp is about 2 nm) and 6 nm, as metres, on geographic output; JHS-197: 24 nm and 8 nm.
    // The samples here are smaller, so the series bounds leave a wide margin: 100 nm and 1e-12 degrees,
    // still far inside the 1 mm of the round trip. JHS-197 gets 1 um and 1e-11 degrees: a point whose last
    // iteration delta lands next to epsilon may take one round more or less on the lanes, which moves its
    // latitude by up to e^2 * cos(lat) * 1e-10 rad, about 0.5 um. Never seen in the samples, but not ruled out.

    private static final int[] SRIDS = {
            3046, 3047, 3048, 3067, 3857, 4258, 4326,
            3873, 3874, 3875, 3876, 3877, 3878, 3879, 3880, 3881, 3882, 3883, 3884, 3885
    };

    // Each SIMD factory with the scalar factory of its algorithm, which runs its short blocks and remainders
    private record Pair(ProjectionTransformerFactory simd, ProjectionTransformerFactory scalar,
            double deltaM, double deltaDeg) {}

    private static final Pair[] PAIRS = {
            new Pair(new JHeSimdProjectionTransformerFactory(), new JHeProjectionTransformerFactory(), 1e-6, 1e-11),
            new Pair(new JHeSeriesSimdProjectionTransformerFactory(), new JHeSeriesProjectionTransformerFactory(), 1e-7, 1e-12),
    };

    private static final ProjectionTransformerFactory SERIES = new JHeSeriesProjectionTransformerFactory();

    @Test
    public void testSimdAgreesWithScalarAcrossEverySupportedPair() throws Exception {
        int n = 4 * JHeSimd.MIN_POINTS;

        for (Pair p : PAIRS) {
            Random random = new Random(42);
            double worst = 0.0;
            String worstPair = null;
            int pairs = 0;
            for (int from : SRIDS) {
                for (int to : SRIDS) {
                    ProjectionTransformer simd = p.simd().getTransformer(from, to);
                    if (simd.isNOP()) {
                        // The pair needs no transform at all, e.g. 4326 against 4258
                        continue;
                    }
                    pairs++;
                    double[] input = randomPoints(random, from, n);

                    // One block of n points takes the lanes
                    double[] lanes = input.clone();
                    simd.transformInPlace(lanes, 0, n);

                    // The same block through the scalar factory
                    double[] scalar = input.clone();
                    p.scalar().getTransformer(from, to).transformInPlace(scalar, 0, n);

                    // Pairs end in different units, so the worst case is tracked as a
                    // fraction of the tolerance that applies to it
                    double delta = isGeographic(to) ? p.deltaDeg() : p.deltaM();
                    String name = p.simd().getClass().getSimpleName() + " " + from + " -> " + to;
                    for (int i = 0; i < 2 * n; i++) {
                        double diff = Math.abs(lanes[i] - scalar[i]) / delta;
                        if (diff > worst) {
                            worst = diff;
                            worstPair = name;
                        }
                        assertEquals(name + " at " + i, scalar[i], lanes[i], delta);
                    }
                }
            }
            assertTrue("no pair was transformed", pairs > 0);
            assertTrue("worst " + worstPair + " at " + worst + " of tolerance", worst <= 1.0);
        }
    }

    /**
     * Blocks cut either side of MIN_POINTS and of the lane boundary, the last of them with a remainder
     * beyond the whole lanes, and placed at an offset in a larger array, must match the scalar factory
     * over the whole input. n = 0 must touch nothing.
     */
    @Test
    public void testBlockShapeAndOffsetDoNotChangeResult() throws Exception {
        int n = 3 * JHeSimd.MIN_POINTS + JHeSimd.LANES + 1;
        int pad = 3;
        int[] blocks = { 1, 2, JHeSimd.MIN_POINTS - 1, JHeSimd.MIN_POINTS, JHeSimd.MIN_POINTS + 1, n };

        for (Pair p : PAIRS) {
            ProjectionTransformer simd = p.simd().getTransformer(3067, 4326);
            double[] input = randomPoints(new Random(7), 3067, n);

            double[] reference = input.clone();
            p.scalar().getTransformer(3067, 4326).transformInPlace(reference, 0, n);

            double[] untouched = input.clone();
            simd.transformInPlace(untouched, 0, 0);
            assertArrayEquals(input, untouched, 0.0);

            for (int block : blocks) {
                double[] points = new double[2 * (n + 2 * pad)];
                System.arraycopy(input, 0, points, 2 * pad, 2 * n);
                for (int off = 0; off < n; off += block) {
                    simd.transformInPlace(points, 2 * (pad + off), Math.min(block, n - off));
                }

                for (int i = 0; i < 2 * pad; i++) {
                    assertEquals("leading pad at " + i, 0.0, points[i], 0.0);
                }
                for (int i = 0; i < 2 * n; i++) {
                    assertEquals("block " + block + " at " + i, reference[i], points[2 * pad + i], p.deltaDeg());
                }
                for (int i = 2 * (pad + n); i < points.length; i++) {
                    assertEquals("trailing pad at " + i, 0.0, points[i], 0.0);
                }
            }
        }
    }

    private static boolean isGeographic(int srid) {
        return srid == 4326 || srid == 4258;
    }

    /** n random points inside the extent the given CRS is used over. */
    private static double[] randomPoints(Random random, int srid, int n) throws Exception {
        double[] xy = new double[2 * n];
        for (int i = 0; i < n; i++) {
            double lon = 20.0 + random.nextDouble() * 8.0;
            double lat = 60.0 + random.nextDouble() * 8.0;
            if (isGeographic(srid)) {
                xy[2 * i] = lon;
                xy[2 * i + 1] = lat;
            } else {
                double[] projected = { lon, lat };
                SERIES.getTransformer(4326, srid).transformInPlace(projected, 0, 1);
                xy[2 * i] = projected[0];
                xy[2 * i + 1] = projected[1];
            }
        }
        return xy;
    }

}
