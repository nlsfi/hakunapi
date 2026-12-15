package fi.nls.hakunapi.proj.jhe;

import jdk.incubator.vector.DoubleVector;
import jdk.incubator.vector.VectorSpecies;

/**
 * What the vector stages share: the species they work in, the block size below
 * which they are not worth entering, and the deinterleaving between the caller's
 * (x, y, x, y, ...) layout and the one-coordinate-per-lane layout that EUREFFINVector
 * needs.
 */
public class JHeVector {

    public static final VectorSpecies<Double> SPECIES = DoubleVector.SPECIES_PREFERRED;

    /**
     * Point count from which a stage uses the lanes; below it the scalar series runs.
     * Measured on a laptop (AVX-512): at 16 points the lanes are about 4.4x the series code.
     * The threshold has not been tuned lower.
     */
    public static final int MIN_POINTS = 16;

    private JHeVector() {
        // Block init
    }

    /** Splits n points of xy into bx and by, one coordinate per lane. */
    public static void deinterleave(double[] xy, int off, int n, double[] bx, double[] by) {
        for (int i = 0; i < n; i++) {
            bx[i] = xy[off + 2 * i];
            by[i] = xy[off + 2 * i + 1];
        }
    }

    /** Writes n points of bx and by back into xy as (x, y) pairs. */
    public static void interleave(double[] bx, double[] by, int n, double[] xy, int off) {
        for (int i = 0; i < n; i++) {
            xy[off + 2 * i] = bx[i];
            xy[off + 2 * i + 1] = by[i];
        }
    }

}
