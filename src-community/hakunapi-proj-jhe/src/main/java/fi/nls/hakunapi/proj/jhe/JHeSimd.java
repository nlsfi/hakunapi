package fi.nls.hakunapi.proj.jhe;

import jdk.incubator.vector.DoubleVector;
import jdk.incubator.vector.VectorShuffle;
import jdk.incubator.vector.VectorSpecies;

/**
 * What the SIMD stages share: the species they work in, the block size below which
 * they are not worth entering, reading and writing the caller's (x, y, x, y, ...)
 * layout in place, and the split of a block between the lane passes and the scalar code.
 *
 * Coordinates move between the interleaved layout and one coordinate per lane by two
 * contiguous loads or stores and a two-vector rearrange. A gather or scatter through an
 * index map would read better, but C2 makes a scatter an instruction only on AVX-512:
 * elsewhere, as on AVX2-only cloud machines, it runs lane by lane and allocates.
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

    // Two-vector shuffles between the caller's interleaved (x, y, x, y, ...) and one coordinate
    // per lane. Source indexes of LANES and up select from the second vector of rearrange
    private static final VectorShuffle<Double> EVEN = VectorShuffle.fromOp(SPECIES, i -> 2 * i);
    private static final VectorShuffle<Double> ODD = VectorShuffle.fromOp(SPECIES, i -> 2 * i + 1);
    private static final VectorShuffle<Double> ZIP_LO = VectorShuffle.fromOp(SPECIES,
            i -> i % 2 == 0 ? i / 2 : LANES + i / 2);
    private static final VectorShuffle<Double> ZIP_HI = VectorShuffle.fromOp(SPECIES,
            i -> i % 2 == 0 ? LANES / 2 + i / 2 : LANES + LANES / 2 + i / 2);

    private JHeSimd() {
        // Block init
    }

    /** The x of the LANES points of interleaved coordinates starting at xy[o]. */
    static DoubleVector x(double[] xy, int o) {
        return DoubleVector.fromArray(SPECIES, xy, o).rearrange(EVEN, DoubleVector.fromArray(SPECIES, xy, o + LANES));
    }

    /** The y of the LANES points of interleaved coordinates starting at xy[o]. */
    static DoubleVector y(double[] xy, int o) {
        return DoubleVector.fromArray(SPECIES, xy, o).rearrange(ODD, DoubleVector.fromArray(SPECIES, xy, o + LANES));
    }

    /** Writes LANES points, x and y interleaved, starting at xy[o]. */
    static void store(DoubleVector x, DoubleVector y, double[] xy, int o) {
        x.rearrange(ZIP_LO, y).intoArray(xy, o);
        x.rearrange(ZIP_HI, y).intoArray(xy, o + LANES);
    }

    /**
     * A stage that runs the lane passes, in order, over the whole lanes of a block of MIN_POINTS
     * points or more, and scalar over everything else: shorter blocks, and the remainder beyond
     * the last whole lane. Each pass must accept any multiple of LANES points.
     *
     * A projection is several passes rather than one loop because C2 compiles a loop body into
     * one unit with a node budget (NodeCountInliningCutoff); past it, calls stop being inlined
     * and every vector handed to one is boxed. The passes are called from the one call site
     * below. A projection has three, called equally often, so the site is megamorphic with no
     * dominant receiver and C2 does not inline them: each pass is compiled, and kept within the
     * budget, on its own. With two, C2 would inline both back into one unit.
     */
    static JHeStage split(JHeStage scalar, JHeStage... passes) {
        return (xy, off, n) -> {
            if (n < MIN_POINTS) {
                scalar.apply(xy, off, n);
                return;
            }
            int whole = n - n % LANES;
            for (int i = 0; i < passes.length; i++) {
                passes[i].apply(xy, off, whole);
            }
            scalar.apply(xy, off + 2 * whole, n - whole);
        };
    }

}
