package fi.nls.hakunapi.proj.jhe;

import jdk.incubator.vector.DoubleVector;
import jdk.incubator.vector.VectorSpecies;

/**
 * What the vector stages share: the species they work in, the block size below
 * which they are not worth entering, and the lane index map that lets a vector read
 * and write the caller's (x, y, x, y, ...) layout in place.
 */
public class JHeVector {

    public static final VectorSpecies<Double> SPECIES = DoubleVector.SPECIES_PREFERRED;

    static final int LANES = SPECIES.length();

    /**
     * Point count from which a stage uses the lanes; below it the scalar series runs.
     * Measured on a laptop (AVX-512): at 16 points the lanes are about 4.4x the series code.
     * The threshold has not been tuned lower.
     */
    public static final int MIN_POINTS = 16;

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

    private JHeVector() {
        // Block init
    }

}
