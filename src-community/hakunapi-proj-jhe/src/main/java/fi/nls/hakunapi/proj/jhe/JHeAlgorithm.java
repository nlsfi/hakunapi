package fi.nls.hakunapi.proj.jhe;

/**
 * The algorithm-specific stages of a pipeline: how a TM / GKnn stage and a Web Mercator
 * stage transform a block. JHeStages builds its tables from one of these per algorithm.
 * Each implementation calls its own formulae directly inside the loop, so the per-point
 * call is never dispatched through this interface.
 */
interface JHeAlgorithm {

    public JHeStage planeToGeo(double k0, double l0, double E0, boolean isDegrees);

    public JHeStage geoToPlane(double k0, double l0, double E0, boolean isDegrees);

    public JHeStage webMercToGeo(boolean isDegrees);

    public JHeStage geoToWebMerc(boolean isDegrees);

}
