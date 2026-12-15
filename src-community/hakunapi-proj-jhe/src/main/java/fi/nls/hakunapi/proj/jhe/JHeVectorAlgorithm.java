package fi.nls.hakunapi.proj.jhe;

/**
 * The series algorithm over DoubleVector lanes (EUREFFINVector) for blocks of JHeVector.MIN_POINTS
 * points or more. Shorter blocks run the scalar series of JHeSeriesAlgorithm: the same formulae either
 * way, so splitting a block changes results by nanometres at most (JHeVectorTest).
 */
final class JHeVectorAlgorithm implements JHeAlgorithm {

    static final JHeAlgorithm INSTANCE = new JHeVectorAlgorithm();

    private JHeVectorAlgorithm() {
        // Use INSTANCE. Reading the species here makes a missing --add-modules fail when the factory
        // is created, not on the first block of 16 points, which would otherwise be the first failure
        JHeVector.SPECIES.length();
    }

    @Override
    public JHeStage planeToGeo(double k0, double l0, double E0, boolean isDegrees) {
        JHeStage scalar = JHeSeriesAlgorithm.INSTANCE.planeToGeo(k0, l0, E0, isDegrees);
        return (xy, off, n) -> {
            if (n < JHeVector.MIN_POINTS) {
                scalar.apply(xy, off, n);
                return;
            }
            // Staging arrays per block, not per stage: a stage is shared across requests
            double[] bx = new double[n];
            double[] by = new double[n];
            JHeVector.deinterleave(xy, off, n, bx, by);
            EUREFFINVector.planeToGeoRad(bx, by, n, k0, l0, E0);
            if (isDegrees) {
                EUREFFINVector.toDegrees(bx, n);
                EUREFFINVector.toDegrees(by, n);
            }
            JHeVector.interleave(bx, by, n, xy, off);
        };
    }

    @Override
    public JHeStage geoToPlane(double k0, double l0, double E0, boolean isDegrees) {
        JHeStage scalar = JHeSeriesAlgorithm.INSTANCE.geoToPlane(k0, l0, E0, isDegrees);
        return (xy, off, n) -> {
            if (n < JHeVector.MIN_POINTS) {
                scalar.apply(xy, off, n);
                return;
            }
            double[] bx = new double[n];
            double[] by = new double[n];
            JHeVector.deinterleave(xy, off, n, bx, by);
            if (isDegrees) {
                EUREFFINVector.toRadians(bx, n);
                EUREFFINVector.toRadians(by, n);
            }
            EUREFFINVector.geoToPlaneRad(bx, by, n, k0, l0, E0);
            JHeVector.interleave(bx, by, n, xy, off);
        };
    }

    @Override
    public JHeStage webMercToGeo(boolean isDegrees) {
        JHeStage scalar = JHeSeriesAlgorithm.INSTANCE.webMercToGeo(isDegrees);
        return (xy, off, n) -> {
            if (n < JHeVector.MIN_POINTS) {
                scalar.apply(xy, off, n);
                return;
            }
            double[] bx = new double[n];
            double[] by = new double[n];
            JHeVector.deinterleave(xy, off, n, bx, by);
            EUREFFINVector.webMercToGeoRad(bx, by, n);
            if (isDegrees) {
                EUREFFINVector.toDegrees(bx, n);
                EUREFFINVector.toDegrees(by, n);
            }
            JHeVector.interleave(bx, by, n, xy, off);
        };
    }

    @Override
    public JHeStage geoToWebMerc(boolean isDegrees) {
        JHeStage scalar = JHeSeriesAlgorithm.INSTANCE.geoToWebMerc(isDegrees);
        return (xy, off, n) -> {
            if (n < JHeVector.MIN_POINTS) {
                scalar.apply(xy, off, n);
                return;
            }
            double[] bx = new double[n];
            double[] by = new double[n];
            JHeVector.deinterleave(xy, off, n, bx, by);
            if (isDegrees) {
                EUREFFINVector.toRadians(bx, n);
                EUREFFINVector.toRadians(by, n);
            }
            EUREFFINVector.geoToWebMercRad(bx, by, n);
            JHeVector.interleave(bx, by, n, xy, off);
        };
    }

}
