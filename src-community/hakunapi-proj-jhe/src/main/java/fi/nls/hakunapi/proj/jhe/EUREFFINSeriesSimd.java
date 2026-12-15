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
 * checked against (JHeSimdTest).
 *
 * SVML is accurate to a few ulp where Math is accurate to half of one, so results may differ
 * from EUREFFINSeries in the last bits. On the ground that is nanometres at most.
 *
 * Each projection is three passes over the block (see JHeSimd.split): plane, conformal sphere,
 * conformal latitude, geodetic, with the intermediate coordinates parked in xy between them.
 * Each pass works in place on interleaved (x, y) and takes a whole number of lanes: the caller
 * runs the remainder through EUREFFINSeries, which keeps the passes free of masks.
 *
 * Web Mercator does not depend on the algorithm; its kernels are in EUREFFINSimd.
 */
public class EUREFFINSeriesSimd {

    private EUREFFINSeriesSimd() {
        // Block init
    }

    /** (E, N) to the coordinates on the conformal sphere, written as (nn_, ks_). */
    static void planeToSphere(double[] xy, int off, int n, double k0, double E0) {
        VectorSpecies<Double> species = JHeSimd.SPECIES;
        double invA1k0 = 1.0 / (EUREFFINSeries.A1 * k0);

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector ks = JHeSimd.y(xy, o).mul(invA1k0);
            DoubleVector nn = JHeSimd.x(xy, o).sub(E0).mul(invA1k0);

            // ks_ + i*nn_ = (ks + i*nn) - sum(h_k * sin(2k * (ks + i*nn)))
            DoubleVector sinKs = ks.lanewise(VectorOperators.SIN);
            DoubleVector cosKs = ks.lanewise(VectorOperators.COS);
            DoubleVector sinhNn = nn.lanewise(VectorOperators.SINH);
            DoubleVector coshNn = nn.lanewise(VectorOperators.COSH);

            // EUREFFINSeries.clenshaw written out: a helper would have to return the complex sum as a
            // pair, and a vector stored into an array is boxed
            DoubleVector sin2x = sinKs.mul(cosKs).mul(2.0);
            DoubleVector cos2x = sinKs.mul(sinKs).mul(-2.0).add(1.0);
            DoubleVector sinh2y = sinhNn.mul(coshNn).mul(2.0);
            DoubleVector cosh2y = sinhNn.mul(sinhNn).mul(2.0).add(1.0);

            // ar + i*ai = 2 * cos(2z), the Clenshaw recurrence coefficient
            DoubleVector ar = cos2x.mul(cosh2y).mul(2.0);
            DoubleVector ai = sin2x.mul(sinh2y).mul(-2.0);

            // u_k = (2 cos 2z) u_{k+1} - u_{k+2} + g_k, downwards from k = 4.
            // u4i is zero, so the terms it would contribute are dropped rather than
            // written out - that is exact, not an approximation.
            DoubleVector u4r = DoubleVector.broadcast(JHeSimd.SPECIES, EUREFFINSeries.h4);
            DoubleVector u3r = ar.mul(u4r).add(EUREFFINSeries.h3);
            DoubleVector u3i = ai.mul(u4r);
            DoubleVector u2r = ar.mul(u3r).sub(ai.mul(u3i)).sub(u4r).add(EUREFFINSeries.h2);
            DoubleVector u2i = ar.mul(u3i).add(ai.mul(u3r));
            DoubleVector u1r = ar.mul(u2r).sub(ai.mul(u2i)).sub(u3r).add(EUREFFINSeries.h1);
            DoubleVector u1i = ar.mul(u2i).add(ai.mul(u2r)).sub(u3i);

            // sum = sin(2z) * u1
            DoubleVector s2r = sin2x.mul(cosh2y);
            DoubleVector s2i = cos2x.mul(sinh2y);
            DoubleVector sumR = s2r.mul(u1r).sub(s2i.mul(u1i));
            DoubleVector sumI = s2r.mul(u1i).add(s2i.mul(u1r));
            JHeSimd.store(nn.sub(sumI), ks.sub(sumR), xy, o);
        }
    }

    /**
     * (nn_, ks_) on the conformal sphere to the longitude, multiplied by outScale, and the
     * conformal latitude B.
     */
    static void sphereToConformal(double[] xy, int off, int n, double l0, double outScale) {
        VectorSpecies<Double> species = JHeSimd.SPECIES;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector nn_ = JHeSimd.x(xy, o);
            DoubleVector ks_ = JHeSimd.y(xy, o);

            DoubleVector B = ks_.lanewise(VectorOperators.SIN)
                    .div(nn_.lanewise(VectorOperators.COSH))
                    .lanewise(VectorOperators.ASIN);
            DoubleVector l = nn_.lanewise(VectorOperators.TANH).div(B.lanewise(VectorOperators.COS))
                    .lanewise(VectorOperators.ASIN);
            JHeSimd.store(l.add(l0).mul(outScale), B, xy, o);
        }
    }

    /**
     * (longitude, B) to geodetic: the longitude passes through, the latitude is multiplied by
     * outScale (1 for radians, JHeSimd.RAD_TO_DEG for degrees; multiplying by 1 is exact).
     */
    static void conformalToGeo(double[] xy, int off, int n, double outScale) {
        VectorSpecies<Double> species = JHeSimd.SPECIES;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector lon = JHeSimd.x(xy, o);
            DoubleVector B = JHeSimd.y(xy, o);

            DoubleVector lat = B.add(clenshawSin(B.lanewise(VectorOperators.SIN), B.lanewise(VectorOperators.COS),
                    EUREFFINSeries.d1, EUREFFINSeries.d2, EUREFFINSeries.d3, EUREFFINSeries.d4));
            JHeSimd.store(lon, lat.mul(outScale), xy, o);
        }
    }

    /**
     * Geodetic, read multiplied by inScale (1 for radians, JHeSimd.DEG_TO_RAD for degrees), to the
     * longitude from l0 and the conformal latitude, (l, B).
     */
    static void geoToConformal(double[] xy, int off, int n, double l0, double inScale) {
        VectorSpecies<Double> species = JHeSimd.SPECIES;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector lonRad = JHeSimd.x(xy, o).mul(inScale);
            DoubleVector latRad = JHeSimd.y(xy, o).mul(inScale);

            // Conformal latitude directly, rather than through asinh and atanh
            DoubleVector B = latRad.add(clenshawSin(latRad.lanewise(VectorOperators.SIN), latRad.lanewise(VectorOperators.COS),
                    EUREFFINSeries.c1, EUREFFINSeries.c2, EUREFFINSeries.c3, EUREFFINSeries.c4));
            JHeSimd.store(lonRad.sub(l0), B, xy, o);
        }
    }

    /** (l, B) to the coordinates on the conformal sphere, written as (n_, ks_). */
    static void conformalToSphere(double[] xy, int off, int n) {
        VectorSpecies<Double> species = JHeSimd.SPECIES;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector l = JHeSimd.x(xy, o);
            DoubleVector B = JHeSimd.y(xy, o);

            DoubleVector n_ = atanh(B.lanewise(VectorOperators.COS).mul(l.lanewise(VectorOperators.SIN)));
            DoubleVector ks_ = B.lanewise(VectorOperators.SIN).mul(n_.lanewise(VectorOperators.COSH))
                    .lanewise(VectorOperators.ASIN);
            JHeSimd.store(n_, ks_, xy, o);
        }
    }

    /** (n_, ks_) on the conformal sphere to (E, N). */
    static void sphereToPlane(double[] xy, int off, int n, double k0, double E0) {
        VectorSpecies<Double> species = JHeSimd.SPECIES;
        double A1k0 = EUREFFINSeries.A1 * k0;

        for (int i = 0; i < n; i += species.length()) {
            int o = off + 2 * i;
            DoubleVector n_ = JHeSimd.x(xy, o);
            DoubleVector ks_ = JHeSimd.y(xy, o);

            // ks + i*nn = (ks_ + i*n_) + sum(h_k_ * sin(2k * (ks_ + i*n_)))
            DoubleVector sinKs_ = ks_.lanewise(VectorOperators.SIN);
            DoubleVector cosKs_ = ks_.lanewise(VectorOperators.COS);
            DoubleVector sinhN_ = n_.lanewise(VectorOperators.SINH);
            DoubleVector coshN_ = n_.lanewise(VectorOperators.COSH);
            // As in planeToSphere
            DoubleVector sin2x = sinKs_.mul(cosKs_).mul(2.0);
            DoubleVector cos2x = sinKs_.mul(sinKs_).mul(-2.0).add(1.0);
            DoubleVector sinh2y = sinhN_.mul(coshN_).mul(2.0);
            DoubleVector cosh2y = sinhN_.mul(sinhN_).mul(2.0).add(1.0);

            // ar + i*ai = 2 * cos(2z), the Clenshaw recurrence coefficient
            DoubleVector ar = cos2x.mul(cosh2y).mul(2.0);
            DoubleVector ai = sin2x.mul(sinh2y).mul(-2.0);

            // u_k = (2 cos 2z) u_{k+1} - u_{k+2} + g_k, downwards from k = 4.
            // u4i is zero, so the terms it would contribute are dropped rather than
            // written out - that is exact, not an approximation.
            DoubleVector u4r = DoubleVector.broadcast(JHeSimd.SPECIES, EUREFFINSeries.h4_);
            DoubleVector u3r = ar.mul(u4r).add(EUREFFINSeries.h3_);
            DoubleVector u3i = ai.mul(u4r);
            DoubleVector u2r = ar.mul(u3r).sub(ai.mul(u3i)).sub(u4r).add(EUREFFINSeries.h2_);
            DoubleVector u2i = ar.mul(u3i).add(ai.mul(u3r));
            DoubleVector u1r = ar.mul(u2r).sub(ai.mul(u2i)).sub(u3r).add(EUREFFINSeries.h1_);
            DoubleVector u1i = ar.mul(u2i).add(ai.mul(u2r)).sub(u3i);

            // sum = sin(2z) * u1
            DoubleVector s2r = sin2x.mul(cosh2y);
            DoubleVector s2i = cos2x.mul(sinh2y);
            DoubleVector E = n_.add(s2r.mul(u1i).add(s2i.mul(u1r))).mul(A1k0).add(E0);
            DoubleVector N = ks_.add(s2r.mul(u1r).sub(s2i.mul(u1i))).mul(A1k0);
            JHeSimd.store(E, N, xy, o);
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

}
