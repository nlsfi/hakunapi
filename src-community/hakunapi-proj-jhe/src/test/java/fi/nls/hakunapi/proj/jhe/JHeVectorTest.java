package fi.nls.hakunapi.proj.jhe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Random;

import org.junit.Test;

import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformerFactory;

/**
 * The vector factory against the series factory.
 *
 * A stage runs the series code below JHeVector.MIN_POINTS and the lanes at or above it, so the same
 * coordinates take different code depending only on how many of them are handed over at once. That is
 * invisible to callers at the module's accuracy and must stay so: these tests transform identical input both
 * ways and hold the two to nanometres, far inside the module's accuracy contract.
 *
 * They do not check the transforms against JHS-197 - JHeMathTransformFactoryTest does that, for all three
 * factories, including a block long enough to take the lanes.
 */
public class JHeVectorTest {

    // SVML is accurate to a few ulp where Math is accurate to half of one, so the two
    // paths are not expected to agree bit for bit. Measured over 1024-point blocks of every
    // supported pair and four seeds: at most 17 nm on projected output (a Web Mercator northing
    // near 8.4e6 m, where one ulp is about 2 nm) and 6 nm, as metres, on geographic output.
    // The bounds sit above that with room for other samples; they are still far inside the
    // 1 mm the round-trip test allows.
    private static final double DELTA_M = 2e-8;
    private static final double DELTA_DEG = 1e-13;

    private static final int[] SRIDS = {
            3046, 3047, 3048, 3067, 3857, 4258, 4326,
            3873, 3874, 3875, 3876, 3877, 3878, 3879, 3880, 3881, 3882, 3883, 3884, 3885
    };

    private static final ProjectionTransformerFactory VECTOR = new JHeVectorProjectionTransformerFactory();
    private static final ProjectionTransformerFactory SERIES = new JHeSeriesProjectionTransformerFactory();

    @Test
    public void testVectorAgreesWithSeriesAcrossEverySupportedPair() throws Exception {
        Random random = new Random(42);
        int n = 4 * JHeVector.MIN_POINTS;

        double worst = 0.0;
        String worstPair = null;
        int pairs = 0;
        for (int from : SRIDS) {
            for (int to : SRIDS) {
                ProjectionTransformer vector = VECTOR.getTransformer(from, to);
                if (vector.isNOP()) {
                    // The pair needs no transform at all, e.g. 4326 against 4258
                    continue;
                }
                pairs++;
                double[] input = randomPoints(random, from, n);

                // One block of n points takes the lanes
                double[] lanes = input.clone();
                vector.transformInPlace(lanes, 0, n);

                // The same block through the series factory, which runs its scalar code
                double[] series = input.clone();
                SERIES.getTransformer(from, to).transformInPlace(series, 0, n);

                // Pairs end in different units, so the worst case is tracked as a
                // fraction of the tolerance that applies to it
                double delta = isGeographic(to) ? DELTA_DEG : DELTA_M;
                for (int i = 0; i < 2 * n; i++) {
                    double diff = Math.abs(lanes[i] - series[i]) / delta;
                    if (diff > worst) {
                        worst = diff;
                        worstPair = from + " -> " + to;
                    }
                    assertEquals(from + " -> " + to + " at " + i, series[i], lanes[i], delta);
                }
            }
        }
        assertTrue("no pair was transformed", pairs > 0);
        assertTrue("worst " + worstPair + " at " + worst + " of tolerance", worst <= 1.0);
    }

    /**
     * The crossover itself: one point either side of MIN_POINTS must come out the
     * same, so a block landing on the boundary cannot shift a result.
     */
    @Test
    public void testResultDoesNotDependOnBlockSize() throws Exception {
        Random random = new Random(7);
        int n = 3 * JHeVector.MIN_POINTS;
        int[] blocks = { 1, 2, JHeVector.MIN_POINTS - 1, JHeVector.MIN_POINTS, JHeVector.MIN_POINTS + 1, n };

        ProjectionTransformer transform = VECTOR.getTransformer(3067, 4326);
        double[] input = randomPoints(random, 3067, n);

        double[] reference = input.clone();
        transform.transformInPlace(reference, 0, n);

        for (int block : blocks) {
            double[] actual = input.clone();
            for (int off = 0; off < n; off += block) {
                transform.transformInPlace(actual, 2 * off, Math.min(block, n - off));
            }
            for (int i = 0; i < 2 * n; i++) {
                assertEquals("block " + block + " at " + i, reference[i], actual[i], DELTA_DEG);
            }
        }
    }

    /** A block that is not a whole number of vector lanes must transform its tail. */
    @Test
    public void testTailBeyondALaneBoundaryIsTransformed() throws Exception {
        Random random = new Random(13);
        int lanes = JHeVector.SPECIES.length();
        int n = JHeVector.MIN_POINTS + lanes + 1;

        double[] input = randomPoints(random, 3067, n);

        double[] vector = input.clone();
        VECTOR.getTransformer(3067, 4326).transformInPlace(vector, 0, n);

        double[] series = input.clone();
        SERIES.getTransformer(3067, 4326).transformInPlace(series, 0, n);

        for (int i = 0; i < 2 * n; i++) {
            assertEquals("at " + i, series[i], vector[i], DELTA_DEG);
        }
    }

    /** A stage must transform only the points it was given. */
    @Test
    public void testOffsetAndLengthAreRespected() throws Exception {
        Random random = new Random(99);
        int n = 2 * JHeVector.MIN_POINTS;
        int pad = 3;

        ProjectionTransformer transform = VECTOR.getTransformer(3067, 4326);
        double[] points = randomPoints(random, 3067, n + 2 * pad);
        double[] actual = points.clone();
        transform.transformInPlace(actual, 2 * pad, n);

        for (int i = 0; i < 2 * pad; i++) {
            assertEquals("leading pad at " + i, points[i], actual[i], 0.0);
        }
        for (int i = 2 * (pad + n); i < actual.length; i++) {
            assertEquals("trailing pad at " + i, points[i], actual[i], 0.0);
        }

        double[] expected = points.clone();
        SERIES.getTransformer(3067, 4326).transformInPlace(expected, 2 * pad, n);
        for (int i = 2 * pad; i < 2 * (pad + n); i++) {
            assertEquals("at " + i, expected[i], actual[i], DELTA_DEG);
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
