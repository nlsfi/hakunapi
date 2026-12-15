package fi.nls.hakunapi.proj.jhe;

public class JHeMathTransformFactory {

    private final JHeStages stages;

    JHeMathTransformFactory(JHeStages stages) {
        this.stages = stages;
    }

    /** The transform for an SRID pair, or null when the pair needs no transform. */
    public JHeStage findMathTransform(int from, int to) {
        from = normalize(from);
        to = normalize(to);

        if (from == to) {
            return null;
        }

        JHeStage[] pipeline = findStages(from, to);
        if (pipeline.length == 1) {
            return pipeline[0];
        }
        return (xy, off, n) -> {
            for (int i = 0; i < pipeline.length; i++) {
                pipeline[i].apply(xy, off, n);
            }
        };
    }

    /**
     * The pipeline for an SRID pair: source CRS to geodetic radians, then geodetic
     * radians to target CRS. A geographic end contributes no stage of its own - the
     * degree conversion is folded into the projection stage next to it, so a pair
     * with one geographic end is a single pass over the coordinates.
     */
    public JHeStage[] findStages(int from, int to) {
        from = normalize(from);
        to = normalize(to);

        if (from == 4258) {
            return new JHeStage[] { stages.fromGeodetic(to, true) };
        }
        if (to == 4258) {
            return new JHeStage[] { stages.toGeodetic(from, true) };
        }
        return new JHeStage[] { stages.toGeodetic(from, false), stages.fromGeodetic(to, false) };
    }

    // 4326 and 84 are treated as EUREF-FIN, the ellipsoid difference is ignored
    private static int normalize(int srid) {
        return srid == 84 || srid == 4326 ? 4258 : srid;
    }

}
