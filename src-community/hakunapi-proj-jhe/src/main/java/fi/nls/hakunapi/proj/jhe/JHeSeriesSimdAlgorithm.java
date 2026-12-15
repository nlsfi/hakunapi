package fi.nls.hakunapi.proj.jhe;

/**
 * The series algorithm over DoubleVector lanes (EUREFFINSeriesSimd) for blocks of JHeSimd.MIN_POINTS
 * points or more, and the scalar series of JHeSeriesAlgorithm for the rest (JHeSimd.split): the same
 * formulae either way, so splitting a block changes results by nanometres at most (JHeSimdTest).
 */
final class JHeSeriesSimdAlgorithm implements JHeAlgorithm {

    static final JHeAlgorithm INSTANCE = new JHeSeriesSimdAlgorithm();

    private JHeSeriesSimdAlgorithm() {
        // Use INSTANCE. Reading the species here makes a missing --add-modules fail when the factory
        // is created, not on the first block of 16 points, which would otherwise be the first failure
        JHeSimd.SPECIES.length();
    }

    @Override
    public JHeStage planeToGeo(double k0, double l0, double E0, boolean isDegrees) {
        double outScale = isDegrees ? JHeSimd.RAD_TO_DEG : 1.0;
        return JHeSimd.split(JHeSeriesAlgorithm.INSTANCE.planeToGeo(k0, l0, E0, isDegrees),
                (xy, off, n) -> EUREFFINSeriesSimd.planeToSphere(xy, off, n, k0, E0),
                (xy, off, n) -> EUREFFINSeriesSimd.sphereToConformal(xy, off, n, l0, outScale),
                (xy, off, n) -> EUREFFINSeriesSimd.conformalToGeo(xy, off, n, outScale));
    }

    @Override
    public JHeStage geoToPlane(double k0, double l0, double E0, boolean isDegrees) {
        double inScale = isDegrees ? JHeSimd.DEG_TO_RAD : 1.0;
        return JHeSimd.split(JHeSeriesAlgorithm.INSTANCE.geoToPlane(k0, l0, E0, isDegrees),
                (xy, off, n) -> EUREFFINSeriesSimd.geoToConformal(xy, off, n, l0, inScale),
                (xy, off, n) -> EUREFFINSeriesSimd.conformalToSphere(xy, off, n),
                (xy, off, n) -> EUREFFINSeriesSimd.sphereToPlane(xy, off, n, k0, E0));
    }

    @Override
    public JHeStage webMercToGeo(boolean isDegrees) {
        double outScale = isDegrees ? JHeSimd.RAD_TO_DEG : 1.0;
        return JHeSimd.split(JHeSeriesAlgorithm.INSTANCE.webMercToGeo(isDegrees),
                (xy, off, n) -> EUREFFINSimd.webMercToGeo(xy, off, n, outScale));
    }

    @Override
    public JHeStage geoToWebMerc(boolean isDegrees) {
        double inScale = isDegrees ? JHeSimd.DEG_TO_RAD : 1.0;
        return JHeSimd.split(JHeSeriesAlgorithm.INSTANCE.geoToWebMerc(isDegrees),
                (xy, off, n) -> EUREFFINSimd.geoToWebMerc(xy, off, n, inScale));
    }

}
