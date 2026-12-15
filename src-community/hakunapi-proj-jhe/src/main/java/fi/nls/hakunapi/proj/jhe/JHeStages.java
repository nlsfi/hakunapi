package fi.nls.hakunapi.proj.jhe;

/**
 * The pipeline stages proj-jhe composes transformations from, for one algorithm. A stage
 * owns the loop over a coordinate block and the projection parameters that are invariant
 * across it; the formulae come from the algorithm (see JHeAlgorithm).
 *
 * The geodetic end of a stage is in radians, so a pipeline whose outer CRS is geographic
 * needs a unit conversion. Rather than paying a separate pass over the block for it, the
 * conversion is folded into the stage that touches those coordinates anyway - hence the
 * isDegrees variant of every projection.
 *
 * Every stage is built once, when the tables are: the supported CRSs are a fixed set, so
 * a lookup returns a shared instance and no stage is ever built per request.
 */
public class JHeStages {

    // The tables are indexed by SRID, spanning EPSG:3046 (ETRS-TM34, its lowest entry)
    // to EPSG:3885 (ETRS-GK31, its highest), with unsupported SRIDs left null
    private static final int SRID_MIN = 3046;

    // ETRS-GKnn, EPSG:3873-3885, zone nn being the central meridian in degrees
    private static final int GK_MIN = 3873;
    private static final int GK_MAX = 3885;
    private static final int GK_MIN_ZONE = 19;

    private static final int WEB_MERCATOR = 3857;

    private final JHeStage[] toGeoRad = new JHeStage[GK_MAX - SRID_MIN + 1];
    private final JHeStage[] toGeoDeg = new JHeStage[GK_MAX - SRID_MIN + 1];
    private final JHeStage[] fromGeoRad = new JHeStage[GK_MAX - SRID_MIN + 1];
    private final JHeStage[] fromGeoDeg = new JHeStage[GK_MAX - SRID_MIN + 1];

    JHeStages(JHeAlgorithm algorithm) {
        put(algorithm, 3046, EUREFFIN.k0_TM, EUREFFIN.l0_TM34, EUREFFIN.E0_TM);
        put(algorithm, 3047, EUREFFIN.k0_TM, EUREFFIN.l0_TM35, EUREFFIN.E0_TM);
        put(algorithm, 3048, EUREFFIN.k0_TM, EUREFFIN.l0_TM36, EUREFFIN.E0_TM);
        // ETRS-TM35FIN, the same projection as ETRS-TM35 above
        put(algorithm, 3067, EUREFFIN.k0_TM, EUREFFIN.l0_TM35, EUREFFIN.E0_TM);
        for (int srid = GK_MIN; srid <= GK_MAX; srid++) {
            int nn = srid - GK_MIN + GK_MIN_ZONE;
            put(algorithm, srid, 1.0, Math.toRadians(nn), 1_000_000 * nn + 500_000);
        }

        int i = WEB_MERCATOR - SRID_MIN;
        toGeoRad[i] = algorithm.webMercToGeo(false);
        toGeoDeg[i] = algorithm.webMercToGeo(true);
        fromGeoRad[i] = algorithm.geoToWebMerc(false);
        fromGeoDeg[i] = algorithm.geoToWebMerc(true);
    }

    /**
     * Source CRS to geodetic, in degrees when isDegrees and radians otherwise.
     * Throws when the CRS is not one this module supports.
     */
    public JHeStage toGeodetic(int srid, boolean isDegrees) throws IllegalArgumentException {
        JHeStage stage = get(isDegrees ? toGeoDeg : toGeoRad, srid);
        if (stage == null) {
            throw new IllegalArgumentException("Could not find transform from " + srid);
        }
        return stage;
    }

    /**
     * Geodetic to target CRS, reading degrees when isDegrees and radians otherwise.
     * Throws when the CRS is not one this module supports.
     */
    public JHeStage fromGeodetic(int srid, boolean isDegrees) throws IllegalArgumentException {
        JHeStage stage = get(isDegrees ? fromGeoDeg : fromGeoRad, srid);
        if (stage == null) {
            throw new IllegalArgumentException("Could not find transform to " + srid);
        }
        return stage;
    }

    private static JHeStage get(JHeStage[] stages, int srid) {
        int i = srid - SRID_MIN;
        return i >= 0 && i < stages.length ? stages[i] : null;
    }

    private void put(JHeAlgorithm algorithm, int srid, double k0, double l0, double E0) {
        int i = srid - SRID_MIN;
        toGeoRad[i] = algorithm.planeToGeo(k0, l0, E0, false);
        toGeoDeg[i] = algorithm.planeToGeo(k0, l0, E0, true);
        fromGeoRad[i] = algorithm.geoToPlane(k0, l0, E0, false);
        fromGeoDeg[i] = algorithm.geoToPlane(k0, l0, E0, true);
    }

}
