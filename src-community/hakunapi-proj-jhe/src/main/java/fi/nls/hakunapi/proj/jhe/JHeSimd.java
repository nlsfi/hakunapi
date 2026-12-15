package fi.nls.hakunapi.proj.jhe;

import jdk.incubator.vector.DoubleVector;
import jdk.incubator.vector.VectorSpecies;

/**
 * What the SIMD stages share: the species they work in, the block size below which
 * they are not worth entering, the lane index map that lets a vector read and write
 * the caller's (x, y, x, y, ...) layout in place, and the split of a block between
 * the lanes and the scalar code.
 */
public class JHeSimd {

    public static final VectorSpecies<Double> SPECIES = DoubleVector.SPECIES_PREFERRED;

    static final int LANES = SPECIES.length();

    /**
     * Point count from which a stage uses the lanes; below it the scalar code runs.
     * Measured on a laptop (AVX-512) for the series: at 16 points the lanes are about 4.4x
     * the series code. The threshold has not been tuned lower, nor for JHS-197.
     */
    public static final int MIN_POINTS = 16;

    // Math.toDegrees and Math.toRadians as plain multiplications, so the lanes need
    // no call at all. Same constants those methods use.
    static final double RAD_TO_DEG = 180.0 / Math.PI;
    static final double DEG_TO_RAD = Math.PI / 180.0;

    /**
     * Lane j addresses point j of a block of interleaved coordinates: with offset o, the x of
     * lane j is at o + STRIDE2[j] and its y at o + 1 + STRIDE2[j]. Gathers and scatters use it
     * instead of staging the block in separate x and y arrays.
     */
    static final int[] STRIDE2 = new int[LANES];

    static {
        for (int j = 0; j < LANES; j++) {
            STRIDE2[j] = 2 * j;
        }
    }

    private JHeSimd() {
        // Block init
    }

    /**
     * A stage that runs lanes over the whole lanes of a block of MIN_POINTS points or more, and
     * scalar over everything else: shorter blocks, and the remainder beyond the last whole lane.
     * lanes must accept any multiple of LANES points.
     */
    static JHeStage split(JHeStage lanes, JHeStage scalar) {
        return (xy, off, n) -> {
            if (n < MIN_POINTS) {
                scalar.apply(xy, off, n);
                return;
            }
            int whole = n - n % LANES;
            lanes.apply(xy, off, whole);
            scalar.apply(xy, off + 2 * whole, n - whole);
        };
    }

}
