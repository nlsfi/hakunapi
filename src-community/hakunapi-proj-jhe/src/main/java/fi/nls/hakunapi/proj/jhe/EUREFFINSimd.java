package fi.nls.hakunapi.proj.jhe;

import jdk.incubator.vector.DoubleVector;
import jdk.incubator.vector.VectorMask;
import jdk.incubator.vector.VectorOperators;
import jdk.incubator.vector.VectorSpecies;

/**
 * The JHS-197 formulae of EUREFFIN over DoubleVector lanes: the series summed term by term, and
 * the iterative inverse of the isometric latitude run per lane under a mask, so each point gets
 * the iteration count EUREFFIN gives it. Also the Web Mercator kernels, which do not depend on
 * the algorithm and serve EUREFFINSeriesSimd too.
 *
 * One departure in how a term is computed: sin, cos, sinh and cosh of 4, 6 and 8 times the
 * argument come from those of twice it by the multiple-angle identities, so a series costs 4
 * transcendental calls instead of 16. The terms are scaled by h_k of at most 1e-3, so the
 * identities' extra rounding vanishes below that of SVML.
 *
 * SVML is accurate to a few ulp where Math is accurate to half of one, so results differ from
 * EUREFFIN in the last bits, and a point whose final delta lands next to epsilon may take one
 * iteration more or less than in EUREFFIN (JHeSimdTest).
 *
 * Like EUREFFINSeriesSimd, the kernels work in place on interleaved (x, y) through
 * JHeSimd.STRIDE2 and take a whole number of lanes.
 *
 * Each projection runs as three passes over the block, following the steps of JHS-197 - plane,
 * conformal sphere, isometric latitude, geodetic - with the intermediate coordinates parked in xy
 * between passes. In fewer passes a loop body outgrows C2's inlining node budget
 * (NodeCountInliningCutoff), the helpers below stop being inlined, and every vector passed to
 * one is boxed: in one pass with 16 calls per series, measured 4x slower and 528-600 bytes
 * allocated per point.
 */
public class EUREFFINSimd {

    private EUREFFINSimd() {
        // Block init
    }

    /**
     * n points of (E, N) from xy to geodetic, in place, each coordinate multiplied by outScale:
     * 1 for radians, JHeSimd.RAD_TO_DEG for degrees.
     */
    public static void planeToGeo(double[] xy, int off, int n, double k0, double l0, double E0, double outScale) {
        planeToSphere(xy, off, n, k0, E0);
        sphereToIsometric(xy, off, n);
        isometricToGeo(xy, off, n, l0, outScale);
    }

    /**
     * n points of geodetic coordinates in xy to (E, N), in place, each coordinate multiplied by
     * inScale on the way in: 1 for radians, JHeSimd.DEG_TO_RAD for degrees.
     */
    public static void geoToPlane(double[] xy, int off, int n, double k0, double l0, double E0, double inScale) {
        geoToIsometric(xy, off, n, l0, inScale);
        isometricToSphere(xy, off, n);
        sphereToPlane(xy, off, n, k0, E0);
    }

    // (E, N) to the coordinates on the conformal sphere, written as (nn_, ks_)
    private static void planeToSphere(double[] xy, int off, int n, double k0, double E0) {
        VectorSpecies<Double> species = JHeSimd.SPECIES;
        int[] stride = JHeSimd.STRIDE2;
        double A1k0 = EUREFFIN.A1 * k0;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector ks = DoubleVector.fromArray(species, xy, o + 1, stride, 0).div(A1k0);
            DoubleVector nn = DoubleVector.fromArray(species, xy, o, stride, 0).sub(E0).div(A1k0);

            DoubleVector s2 = ks.mul(2.0).lanewise(VectorOperators.SIN);
            DoubleVector c2 = ks.mul(2.0).lanewise(VectorOperators.COS);
            DoubleVector sh2 = nn.mul(2.0).lanewise(VectorOperators.SINH);
            DoubleVector ch2 = nn.mul(2.0).lanewise(VectorOperators.COSH);
            // sin, cos, sinh and cosh of 4, 6 and 8 times the argument from those of twice it
            DoubleVector s4 = s2.mul(c2).mul(2.0);
            DoubleVector c4 = s2.mul(s2).mul(-2.0).add(1.0);
            DoubleVector s6 = s4.mul(c2).add(c4.mul(s2));
            DoubleVector c6 = c4.mul(c2).sub(s4.mul(s2));
            DoubleVector s8 = s4.mul(c4).mul(2.0);
            DoubleVector c8 = s4.mul(s4).mul(-2.0).add(1.0);
            DoubleVector sh4 = sh2.mul(ch2).mul(2.0);
            DoubleVector ch4 = sh2.mul(sh2).mul(2.0).add(1.0);
            DoubleVector sh6 = sh4.mul(ch2).add(ch4.mul(sh2));
            DoubleVector ch6 = ch4.mul(ch2).add(sh4.mul(sh2));
            DoubleVector sh8 = sh4.mul(ch4).mul(2.0);
            DoubleVector ch8 = sh4.mul(sh4).mul(2.0).add(1.0);

            nn.sub(c2.mul(EUREFFIN.h1).mul(sh2))
                    .sub(c4.mul(EUREFFIN.h2).mul(sh4))
                    .sub(c6.mul(EUREFFIN.h3).mul(sh6))
                    .sub(c8.mul(EUREFFIN.h4).mul(sh8))
                    .intoArray(xy, o, stride, 0);
            ks.sub(s2.mul(EUREFFIN.h1).mul(ch2))
                    .sub(s4.mul(EUREFFIN.h2).mul(ch4))
                    .sub(s6.mul(EUREFFIN.h3).mul(ch6))
                    .sub(s8.mul(EUREFFIN.h4).mul(ch8))
                    .intoArray(xy, o + 1, stride, 0);
        }
    }

    // (nn_, ks_) on the conformal sphere to the longitude from l0 and the isometric latitude, (l, Q)
    private static void sphereToIsometric(double[] xy, int off, int n) {
        VectorSpecies<Double> species = JHeSimd.SPECIES;
        int[] stride = JHeSimd.STRIDE2;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector nn_ = DoubleVector.fromArray(species, xy, o, stride, 0);
            DoubleVector ks_ = DoubleVector.fromArray(species, xy, o + 1, stride, 0);

            DoubleVector B = sech(nn_).mul(ks_.lanewise(VectorOperators.SIN))
                    .lanewise(VectorOperators.ASIN);
            nn_.lanewise(VectorOperators.TANH).div(B.lanewise(VectorOperators.COS))
                    .lanewise(VectorOperators.ASIN)
                    .intoArray(xy, o, stride, 0);
            asinh(B.lanewise(VectorOperators.TAN)).intoArray(xy, o + 1, stride, 0);
        }
    }

    // (l, Q) to geodetic, through the iterative inverse of the isometric latitude
    private static void isometricToGeo(double[] xy, int off, int n, double l0, double outScale) {
        VectorSpecies<Double> species = JHeSimd.SPECIES;
        int[] stride = JHeSimd.STRIDE2;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector l = DoubleVector.fromArray(species, xy, o, stride, 0);
            DoubleVector Q = DoubleVector.fromArray(species, xy, o + 1, stride, 0);

            DoubleVector Q1 = Q.add(atanh(Q.lanewise(VectorOperators.TANH).mul(EUREFFIN.e)).mul(EUREFFIN.e));

            // EUREFFIN's do-while per lane: every lane takes at least one round, and a lane
            // keeps the Q2 of the round in which it converged before leaving the active set
            VectorMask<Double> active = species.maskAll(true);
            do {
                DoubleVector Q2 = Q.add(atanh(Q1.lanewise(VectorOperators.TANH).mul(EUREFFIN.e)).mul(EUREFFIN.e));
                DoubleVector delta = Q2.sub(Q1);
                Q1 = Q1.blend(Q2, active);
                active = active.and(delta.lanewise(VectorOperators.ABS).compare(VectorOperators.GT, EUREFFIN.epsilon));
            } while (active.anyTrue());

            l.add(l0).mul(outScale).intoArray(xy, o, stride, 0);
            Q1.lanewise(VectorOperators.SINH).lanewise(VectorOperators.ATAN)
                    .mul(outScale)
                    .intoArray(xy, o + 1, stride, 0);
        }
    }

    // Geodetic to the longitude from l0 and the isometric latitude, (l, Q)
    private static void geoToIsometric(double[] xy, int off, int n, double l0, double inScale) {
        VectorSpecies<Double> species = JHeSimd.SPECIES;
        int[] stride = JHeSimd.STRIDE2;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector lonRad = DoubleVector.fromArray(species, xy, o, stride, 0).mul(inScale);
            DoubleVector latRad = DoubleVector.fromArray(species, xy, o + 1, stride, 0).mul(inScale);

            DoubleVector Q1 = asinh(latRad.lanewise(VectorOperators.TAN));
            DoubleVector Q2 = atanh(latRad.lanewise(VectorOperators.SIN).mul(EUREFFIN.e));

            lonRad.sub(l0).intoArray(xy, o, stride, 0);
            Q1.sub(Q2.mul(EUREFFIN.e)).intoArray(xy, o + 1, stride, 0);
        }
    }

    // (l, Q) to the coordinates on the conformal sphere, written as (n_, ks_)
    private static void isometricToSphere(double[] xy, int off, int n) {
        VectorSpecies<Double> species = JHeSimd.SPECIES;
        int[] stride = JHeSimd.STRIDE2;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector l = DoubleVector.fromArray(species, xy, o, stride, 0);
            DoubleVector Q = DoubleVector.fromArray(species, xy, o + 1, stride, 0);

            DoubleVector B = Q.lanewise(VectorOperators.SINH).lanewise(VectorOperators.ATAN);
            DoubleVector n_ = atanh(B.lanewise(VectorOperators.COS).mul(l.lanewise(VectorOperators.SIN)));

            n_.intoArray(xy, o, stride, 0);
            B.lanewise(VectorOperators.SIN).div(sech(n_))
                    .lanewise(VectorOperators.ASIN)
                    .intoArray(xy, o + 1, stride, 0);
        }
    }

    // (n_, ks_) on the conformal sphere to (E, N)
    private static void sphereToPlane(double[] xy, int off, int n, double k0, double E0) {
        VectorSpecies<Double> species = JHeSimd.SPECIES;
        int[] stride = JHeSimd.STRIDE2;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector n_ = DoubleVector.fromArray(species, xy, o, stride, 0);
            DoubleVector ks_ = DoubleVector.fromArray(species, xy, o + 1, stride, 0);

            DoubleVector s2 = ks_.mul(2.0).lanewise(VectorOperators.SIN);
            DoubleVector c2 = ks_.mul(2.0).lanewise(VectorOperators.COS);
            DoubleVector sh2 = n_.mul(2.0).lanewise(VectorOperators.SINH);
            DoubleVector ch2 = n_.mul(2.0).lanewise(VectorOperators.COSH);
            // As in planeToSphere
            DoubleVector s4 = s2.mul(c2).mul(2.0);
            DoubleVector c4 = s2.mul(s2).mul(-2.0).add(1.0);
            DoubleVector s6 = s4.mul(c2).add(c4.mul(s2));
            DoubleVector c6 = c4.mul(c2).sub(s4.mul(s2));
            DoubleVector s8 = s4.mul(c4).mul(2.0);
            DoubleVector c8 = s4.mul(s4).mul(-2.0).add(1.0);
            DoubleVector sh4 = sh2.mul(ch2).mul(2.0);
            DoubleVector ch4 = sh2.mul(sh2).mul(2.0).add(1.0);
            DoubleVector sh6 = sh4.mul(ch2).add(ch4.mul(sh2));
            DoubleVector ch6 = ch4.mul(ch2).add(sh4.mul(sh2));
            DoubleVector sh8 = sh4.mul(ch4).mul(2.0);
            DoubleVector ch8 = sh4.mul(sh4).mul(2.0).add(1.0);

            DoubleVector ks = ks_
                    .add(s2.mul(EUREFFIN.h1_).mul(ch2))
                    .add(s4.mul(EUREFFIN.h2_).mul(ch4))
                    .add(s6.mul(EUREFFIN.h3_).mul(ch6))
                    .add(s8.mul(EUREFFIN.h4_).mul(ch8));
            DoubleVector nn = n_
                    .add(c2.mul(EUREFFIN.h1_).mul(sh2))
                    .add(c4.mul(EUREFFIN.h2_).mul(sh4))
                    .add(c6.mul(EUREFFIN.h3_).mul(sh6))
                    .add(c8.mul(EUREFFIN.h4_).mul(sh8));

            // A1 * ks * k0 rather than ks * (A1 * k0), which would round differently
            ks.mul(EUREFFIN.A1).mul(k0).intoArray(xy, o + 1, stride, 0);
            nn.mul(EUREFFIN.A1).mul(k0).add(E0).intoArray(xy, o, stride, 0);
        }
    }

    /**
     * n points of geodetic coordinates in xy to Web Mercator, in place, reading them multiplied by
     * inScale (1 for radians, JHeSimd.DEG_TO_RAD for degrees).
     */
    public static void geoToWebMerc(double[] xy, int off, int n, double inScale) {
        VectorSpecies<Double> species = JHeSimd.SPECIES;
        int[] stride = JHeSimd.STRIDE2;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector lonRad = DoubleVector.fromArray(species, xy, o, stride, 0).mul(inScale);
            DoubleVector latRad = DoubleVector.fromArray(species, xy, o + 1, stride, 0).mul(inScale);

            lonRad.mul(EUREFFIN.a).intoArray(xy, o, stride, 0);
            latRad.mul(0.5).add(Math.PI / 4.0)
                    .lanewise(VectorOperators.TAN)
                    .lanewise(VectorOperators.LOG)
                    .mul(EUREFFIN.a)
                    .intoArray(xy, o + 1, stride, 0);
        }
    }

    /**
     * n points of Web Mercator in xy to geodetic, in place, each coordinate multiplied by outScale:
     * 1 for radians, JHeSimd.RAD_TO_DEG for degrees.
     */
    public static void webMercToGeo(double[] xy, int off, int n, double outScale) {
        VectorSpecies<Double> species = JHeSimd.SPECIES;
        int[] stride = JHeSimd.STRIDE2;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector x = DoubleVector.fromArray(species, xy, o, stride, 0);
            DoubleVector y = DoubleVector.fromArray(species, xy, o + 1, stride, 0);

            x.mul(EUREFFIN.inv_a).mul(outScale).intoArray(xy, o, stride, 0);
            y.mul(EUREFFIN.inv_a)
                    .lanewise(VectorOperators.EXP)
                    .lanewise(VectorOperators.ATAN)
                    .mul(2.0).sub(Math.PI / 2.0)
                    .mul(outScale)
                    .intoArray(xy, o + 1, stride, 0);
        }
    }

    // EUREFFIN's own definitions, over lanes
    private static DoubleVector asinh(DoubleVector x) {
        return x.add(x.mul(x).add(1.0).lanewise(VectorOperators.SQRT)).lanewise(VectorOperators.LOG);
    }

    private static DoubleVector sech(DoubleVector x) {
        return DoubleVector.broadcast(x.species(), 1.0).div(x.lanewise(VectorOperators.COSH));
    }

    private static DoubleVector atanh(DoubleVector x) {
        return x.add(1.0).div(x.neg().add(1.0)).lanewise(VectorOperators.LOG).mul(0.5);
    }

}
