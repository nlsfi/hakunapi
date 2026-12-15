package fi.nls.hakunapi.proj.jhe;

import jdk.incubator.vector.DoubleVector;
import jdk.incubator.vector.VectorOperators;
import jdk.incubator.vector.VectorSpecies;

/**
 * The series formulae of EUREFFINSeries, evaluated over DoubleVector lanes instead of one
 * point at a time.
 *
 * Every transcendental here goes through lanewise(), which binds to the JDK's SVML stubs
 * where the platform has them - that is the point of this class, since Math.sin and friends
 * are scalar intrinsics that compute one lane at a time. Where a platform has no such binding
 * lanewise() falls back to per-lane calls, and this is merely no faster than EUREFFINSeries,
 * never wrong.
 *
 * The formulae are EUREFFINSeries', term for term, including the Clenshaw recurrences: those
 * are straight-line arithmetic with no branches and no data-dependent trip count, which is what
 * makes them expressible over lanes at all. EUREFFINSeries stays the scalar reference this is
 * checked against (JHeVectorTest).
 *
 * SVML is accurate to a few ulp where Math is accurate to half of one, so results may differ
 * from EUREFFINSeries in the last bits. On the ground that is nanometres at most.
 *
 * The kernels work in place on the caller's interleaved (x, y) array through JHeVector.STRIDE2,
 * so a block needs no staging arrays. Each takes a whole number of lanes: the caller runs the
 * remainder through EUREFFINSeries, which keeps the kernels free of masks.
 */
public class EUREFFINVector {

    // Math.toDegrees and Math.toRadians as plain multiplications, so the lanes need
    // no call at all. Same constants those methods use.
    static final double RAD_TO_DEG = 180.0 / Math.PI;
    static final double DEG_TO_RAD = Math.PI / 180.0;

    private EUREFFINVector() {
        // Block init
    }

    /**
     * n points of (E, N) from xy to geodetic, in place, each coordinate multiplied by outScale:
     * 1 for radians, RAD_TO_DEG for degrees. Multiplying by 1 is exact.
     */
    public static void planeToGeo(double[] xy, int off, int n, double k0, double l0, double E0, double outScale) {
        VectorSpecies<Double> species = JHeVector.SPECIES;
        int[] stride = JHeVector.STRIDE2;
        double invA1k0 = 1.0 / (EUREFFINSeries.A1 * k0);
        DoubleVector[] sum = new DoubleVector[2];

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector ks = DoubleVector.fromArray(species, xy, o + 1, stride, 0).mul(invA1k0);
            DoubleVector nn = DoubleVector.fromArray(species, xy, o, stride, 0).sub(E0).mul(invA1k0);

            // ks_ + i*nn_ = (ks + i*nn) - sum(h_k * sin(2k * (ks + i*nn)))
            DoubleVector sinKs = ks.lanewise(VectorOperators.SIN);
            DoubleVector cosKs = ks.lanewise(VectorOperators.COS);
            DoubleVector sinhNn = nn.lanewise(VectorOperators.SINH);
            DoubleVector coshNn = nn.lanewise(VectorOperators.COSH);

            clenshaw(sinKs, cosKs, sinhNn, coshNn,
                    EUREFFINSeries.h1, EUREFFINSeries.h2, EUREFFINSeries.h3, EUREFFINSeries.h4, sum);
            DoubleVector ks_ = ks.sub(sum[0]);
            DoubleVector nn_ = nn.sub(sum[1]);

            // As in EUREFFINSeries: sinB is the asin argument itself and cosB is needed
            // for l regardless, so expanding B to geodetic costs no further call
            DoubleVector sinB = ks_.lanewise(VectorOperators.SIN)
                    .div(nn_.lanewise(VectorOperators.COSH));
            DoubleVector B = sinB.lanewise(VectorOperators.ASIN);
            DoubleVector cosB = B.lanewise(VectorOperators.COS);
            DoubleVector l = nn_.lanewise(VectorOperators.TANH).div(cosB)
                    .lanewise(VectorOperators.ASIN);

            l.add(l0).mul(outScale).intoArray(xy, o, stride, 0);
            B.add(clenshawSin(sinB, cosB, EUREFFINSeries.d1, EUREFFINSeries.d2, EUREFFINSeries.d3, EUREFFINSeries.d4))
                    .mul(outScale)
                    .intoArray(xy, o + 1, stride, 0);
        }
    }

    /**
     * n points of geodetic coordinates in xy to (E, N), in place, each coordinate multiplied by
     * inScale on the way in: 1 for radians, DEG_TO_RAD for degrees.
     */
    public static void geoToPlane(double[] xy, int off, int n, double k0, double l0, double E0, double inScale) {
        VectorSpecies<Double> species = JHeVector.SPECIES;
        int[] stride = JHeVector.STRIDE2;
        double A1k0 = EUREFFINSeries.A1 * k0;
        DoubleVector[] sum = new DoubleVector[2];

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector lonRad = DoubleVector.fromArray(species, xy, o, stride, 0).mul(inScale);
            DoubleVector latRad = DoubleVector.fromArray(species, xy, o + 1, stride, 0).mul(inScale);

            // Conformal latitude directly, rather than through asinh and atanh
            DoubleVector sinLat = latRad.lanewise(VectorOperators.SIN);
            DoubleVector cosLat = latRad.lanewise(VectorOperators.COS);
            DoubleVector B = latRad.add(
                    clenshawSin(sinLat, cosLat, EUREFFINSeries.c1, EUREFFINSeries.c2, EUREFFINSeries.c3, EUREFFINSeries.c4));

            DoubleVector l = lonRad.sub(l0);
            DoubleVector cosB = B.lanewise(VectorOperators.COS);
            DoubleVector sinB = B.lanewise(VectorOperators.SIN);
            DoubleVector n_ = atanh(cosB.mul(l.lanewise(VectorOperators.SIN)));
            DoubleVector ks_ = sinB.mul(n_.lanewise(VectorOperators.COSH))
                    .lanewise(VectorOperators.ASIN);

            // ks + i*nn = (ks_ + i*n_) + sum(h_k_ * sin(2k * (ks_ + i*n_)))
            clenshaw(ks_.lanewise(VectorOperators.SIN), ks_.lanewise(VectorOperators.COS),
                    n_.lanewise(VectorOperators.SINH), n_.lanewise(VectorOperators.COSH),
                    EUREFFINSeries.h1_, EUREFFINSeries.h2_, EUREFFINSeries.h3_, EUREFFINSeries.h4_, sum);

            ks_.add(sum[0]).mul(A1k0).intoArray(xy, o + 1, stride, 0);
            n_.add(sum[1]).mul(A1k0).add(E0).intoArray(xy, o, stride, 0);
        }
    }

    /**
     * n points of geodetic coordinates in xy to Web Mercator, in place, reading them multiplied by
     * inScale (1 for radians, DEG_TO_RAD for degrees).
     */
    public static void geoToWebMerc(double[] xy, int off, int n, double inScale) {
        VectorSpecies<Double> species = JHeVector.SPECIES;
        int[] stride = JHeVector.STRIDE2;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector lonRad = DoubleVector.fromArray(species, xy, o, stride, 0).mul(inScale);
            DoubleVector latRad = DoubleVector.fromArray(species, xy, o + 1, stride, 0).mul(inScale);

            lonRad.mul(EUREFFINSeries.a).intoArray(xy, o, stride, 0);
            latRad.mul(0.5).add(Math.PI / 4.0)
                    .lanewise(VectorOperators.TAN)
                    .lanewise(VectorOperators.LOG)
                    .mul(EUREFFINSeries.a)
                    .intoArray(xy, o + 1, stride, 0);
        }
    }

    /**
     * n points of Web Mercator in xy to geodetic, in place, each coordinate multiplied by outScale:
     * 1 for radians, RAD_TO_DEG for degrees.
     */
    public static void webMercToGeo(double[] xy, int off, int n, double outScale) {
        VectorSpecies<Double> species = JHeVector.SPECIES;
        int[] stride = JHeVector.STRIDE2;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector x = DoubleVector.fromArray(species, xy, o, stride, 0);
            DoubleVector y = DoubleVector.fromArray(species, xy, o + 1, stride, 0);

            x.mul(EUREFFINSeries.inv_a).mul(outScale).intoArray(xy, o, stride, 0);
            y.mul(EUREFFINSeries.inv_a)
                    .lanewise(VectorOperators.EXP)
                    .lanewise(VectorOperators.ATAN)
                    .mul(2.0).sub(Math.PI / 2.0)
                    .mul(outScale)
                    .intoArray(xy, o + 1, stride, 0);
        }
    }

    private static DoubleVector atanh(DoubleVector x) {
        return DoubleVector.broadcast(x.species(), 1.0).add(x)
                .div(DoubleVector.broadcast(x.species(), 1.0).sub(x))
                .lanewise(VectorOperators.LOG)
                .mul(0.5);
    }

    /**
     * EUREFFINSeries.clenshawSin over lanes: sum(g_k * sin(2k * x)) for k = 1..4, given
     * sin(x) and cos(x).
     */
    private static DoubleVector clenshawSin(DoubleVector sinX, DoubleVector cosX,
            double g1, double g2, double g3, double g4) {
        DoubleVector sin2x = sinX.mul(cosX).mul(2.0);
        DoubleVector a = sinX.mul(sinX).mul(-2.0).add(1.0).mul(2.0); // 2 * cos(2x)

        DoubleVector u4 = DoubleVector.broadcast(sinX.species(), g4);
        DoubleVector u3 = a.mul(u4).add(g3);
        DoubleVector u2 = a.mul(u3).sub(u4).add(g2);
        DoubleVector u1 = a.mul(u2).sub(u3).add(g1);

        return sin2x.mul(u1);
    }

    /**
     * EUREFFINSeries.clenshaw over lanes: sum(g_k * sin(2k * z)) for k = 1..4 and
     * z = x + i*y. The sum is complex and both parts are needed, so rather than
     * returning a pair - which would allocate per block iteration - the recurrence
     * is run once into the caller's two accumulators.
     *
     * The caller passes the four transcendentals of x and y rather than x and y
     * themselves, because in the inverse direction it already holds them.
     */
    private static void clenshaw(DoubleVector sinX, DoubleVector cosX,
            DoubleVector sinhY, DoubleVector coshY, double g1, double g2, double g3, double g4,
            DoubleVector[] out) {
        DoubleVector sin2x = sinX.mul(cosX).mul(2.0);
        DoubleVector cos2x = sinX.mul(sinX).mul(-2.0).add(1.0);
        DoubleVector sinh2y = sinhY.mul(coshY).mul(2.0);
        DoubleVector cosh2y = sinhY.mul(sinhY).mul(2.0).add(1.0);

        // ar + i*ai = 2 * cos(2z), the Clenshaw recurrence coefficient
        DoubleVector ar = cos2x.mul(cosh2y).mul(2.0);
        DoubleVector ai = sin2x.mul(sinh2y).mul(-2.0);

        // u_k = (2 cos 2z) u_{k+1} - u_{k+2} + g_k, downwards from k = 4.
        // u4i is zero, so the terms it would contribute are dropped rather than
        // written out - that is exact, not an approximation.
        DoubleVector u4r = DoubleVector.broadcast(sinX.species(), g4);
        DoubleVector u3r = ar.mul(u4r).add(g3);
        DoubleVector u3i = ai.mul(u4r);
        DoubleVector u2r = ar.mul(u3r).sub(ai.mul(u3i)).sub(u4r).add(g2);
        DoubleVector u2i = ar.mul(u3i).add(ai.mul(u3r));
        DoubleVector u1r = ar.mul(u2r).sub(ai.mul(u2i)).sub(u3r).add(g1);
        DoubleVector u1i = ar.mul(u2i).add(ai.mul(u2r)).sub(u3i);

        // sum = sin(2z) * u1
        DoubleVector s2r = sin2x.mul(cosh2y);
        DoubleVector s2i = cos2x.mul(sinh2y);
        out[0] = s2r.mul(u1r).sub(s2i.mul(u1i));
        out[1] = s2r.mul(u1i).add(s2i.mul(u1r));
    }

}
