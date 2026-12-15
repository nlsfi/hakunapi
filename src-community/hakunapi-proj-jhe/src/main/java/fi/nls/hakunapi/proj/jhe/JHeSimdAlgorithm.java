package fi.nls.hakunapi.proj.jhe;

/**
 * JHS-197 over DoubleVector lanes (EUREFFINSimd) for blocks of JHeSimd.MIN_POINTS points or more,
 * and the scalar JHS-197 of JHeExactAlgorithm for the rest (JHeSimd.split).
 */
final class JHeSimdAlgorithm implements JHeAlgorithm {

    static final JHeAlgorithm INSTANCE = new JHeSimdAlgorithm();

    private JHeSimdAlgorithm() {
        // Use INSTANCE. Reading the species here makes a missing --add-modules fail when the factory
        // is created, not on the first block of 16 points, which would otherwise be the first failure
        JHeSimd.SPECIES.length();
    }

    @Override
    public JHeStage planeToGeo(double k0, double l0, double E0, boolean isDegrees) {
        double outScale = isDegrees ? JHeSimd.RAD_TO_DEG : 1.0;
        return JHeSimd.split(JHeExactAlgorithm.INSTANCE.planeToGeo(k0, l0, E0, isDegrees),
                (xy, off, n) -> EUREFFINSimd.planeToSphere(xy, off, n, k0, E0),
                (xy, off, n) -> EUREFFINSimd.sphereToIsometric(xy, off, n),
                (xy, off, n) -> EUREFFINSimd.isometricToGeo(xy, off, n, l0, outScale));
    }

    @Override
    public JHeStage geoToPlane(double k0, double l0, double E0, boolean isDegrees) {
        double inScale = isDegrees ? JHeSimd.DEG_TO_RAD : 1.0;
        return JHeSimd.split(JHeExactAlgorithm.INSTANCE.geoToPlane(k0, l0, E0, isDegrees),
                (xy, off, n) -> EUREFFINSimd.geoToIsometric(xy, off, n, l0, inScale),
                (xy, off, n) -> EUREFFINSimd.isometricToSphere(xy, off, n),
                (xy, off, n) -> EUREFFINSimd.sphereToPlane(xy, off, n, k0, E0));
    }

    @Override
    public JHeStage webMercToGeo(boolean isDegrees) {
        double outScale = isDegrees ? JHeSimd.RAD_TO_DEG : 1.0;
        return JHeSimd.split(JHeExactAlgorithm.INSTANCE.webMercToGeo(isDegrees),
                (xy, off, n) -> EUREFFINSimd.webMercToGeo(xy, off, n, outScale));
    }

    @Override
    public JHeStage geoToWebMerc(boolean isDegrees) {
        double inScale = isDegrees ? JHeSimd.DEG_TO_RAD : 1.0;
        return JHeSimd.split(JHeExactAlgorithm.INSTANCE.geoToWebMerc(isDegrees),
                (xy, off, n) -> EUREFFINSimd.geoToWebMerc(xy, off, n, inScale));
    }

}
