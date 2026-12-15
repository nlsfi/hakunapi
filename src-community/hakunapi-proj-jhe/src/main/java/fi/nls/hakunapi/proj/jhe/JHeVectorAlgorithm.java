package fi.nls.hakunapi.proj.jhe;

/**
 * The series algorithm over DoubleVector lanes (EUREFFINVector) for blocks of JHeVector.MIN_POINTS
 * points or more. The lanes take the whole lanes of a block and the scalar series of
 * JHeSeriesAlgorithm the remainder, as it does for shorter blocks: the same formulae either way, so
 * splitting a block changes results by nanometres at most (JHeVectorTest).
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
        double outScale = isDegrees ? EUREFFINVector.RAD_TO_DEG : 1.0;
        return (xy, off, n) -> {
            if (n < JHeVector.MIN_POINTS) {
                scalar.apply(xy, off, n);
                return;
            }
            int whole = n - n % JHeVector.LANES;
            EUREFFINVector.planeToGeo(xy, off, whole, k0, l0, E0, outScale);
            scalar.apply(xy, off + 2 * whole, n - whole);
        };
    }

    @Override
    public JHeStage geoToPlane(double k0, double l0, double E0, boolean isDegrees) {
        JHeStage scalar = JHeSeriesAlgorithm.INSTANCE.geoToPlane(k0, l0, E0, isDegrees);
        double inScale = isDegrees ? EUREFFINVector.DEG_TO_RAD : 1.0;
        return (xy, off, n) -> {
            if (n < JHeVector.MIN_POINTS) {
                scalar.apply(xy, off, n);
                return;
            }
            int whole = n - n % JHeVector.LANES;
            EUREFFINVector.geoToPlane(xy, off, whole, k0, l0, E0, inScale);
            scalar.apply(xy, off + 2 * whole, n - whole);
        };
    }

    @Override
    public JHeStage webMercToGeo(boolean isDegrees) {
        JHeStage scalar = JHeSeriesAlgorithm.INSTANCE.webMercToGeo(isDegrees);
        double outScale = isDegrees ? EUREFFINVector.RAD_TO_DEG : 1.0;
        return (xy, off, n) -> {
            if (n < JHeVector.MIN_POINTS) {
                scalar.apply(xy, off, n);
                return;
            }
            int whole = n - n % JHeVector.LANES;
            EUREFFINVector.webMercToGeo(xy, off, whole, outScale);
            scalar.apply(xy, off + 2 * whole, n - whole);
        };
    }

    @Override
    public JHeStage geoToWebMerc(boolean isDegrees) {
        JHeStage scalar = JHeSeriesAlgorithm.INSTANCE.geoToWebMerc(isDegrees);
        double inScale = isDegrees ? EUREFFINVector.DEG_TO_RAD : 1.0;
        return (xy, off, n) -> {
            if (n < JHeVector.MIN_POINTS) {
                scalar.apply(xy, off, n);
                return;
            }
            int whole = n - n % JHeVector.LANES;
            EUREFFINVector.geoToWebMerc(xy, off, whole, inScale);
            scalar.apply(xy, off + 2 * whole, n - whole);
        };
    }

}
