package fi.nls.hakunapi.proj.jhe;

/**
 * Direct inverse series with Clenshaw summation: the formulae of EUREFFINSeries.
 */
final class JHeSeriesAlgorithm implements JHeAlgorithm {

    static final JHeAlgorithm INSTANCE = new JHeSeriesAlgorithm();

    private JHeSeriesAlgorithm() {
        // Use INSTANCE
    }

    @Override
    public JHeStage planeToGeo(double k0, double l0, double E0, boolean isDegrees) {
        if (isDegrees) {
            return (xy, off, n) -> {
                for (int i = 0; i < n; i++) {
                    EUREFFINSeries.planeToGeo(xy[off], xy[off + 1], k0, l0, E0, xy, off);
                    off += 2;
                }
            };
        }
        return (xy, off, n) -> {
            for (int i = 0; i < n; i++) {
                EUREFFINSeries.planeToGeoRad(xy[off], xy[off + 1], k0, l0, E0, xy, off);
                off += 2;
            }
        };
    }

    @Override
    public JHeStage geoToPlane(double k0, double l0, double E0, boolean isDegrees) {
        if (isDegrees) {
            return (xy, off, n) -> {
                for (int i = 0; i < n; i++) {
                    EUREFFINSeries.geoToPlane(xy[off], xy[off + 1], k0, l0, E0, xy, off);
                    off += 2;
                }
            };
        }
        return (xy, off, n) -> {
            for (int i = 0; i < n; i++) {
                EUREFFINSeries.geoToPlaneRad(xy[off], xy[off + 1], k0, l0, E0, xy, off);
                off += 2;
            }
        };
    }

    @Override
    public JHeStage webMercToGeo(boolean isDegrees) {
        if (isDegrees) {
            // EUREFFINSeries has no degree-reading Web Mercator inverse, so the conversion is done here
            return (xy, off, n) -> {
                for (int i = 0; i < n; i++) {
                    EUREFFINSeries.webMercToGeoRad(xy[off], xy[off + 1], xy, off);
                    xy[off] = Math.toDegrees(xy[off]);
                    xy[off + 1] = Math.toDegrees(xy[off + 1]);
                    off += 2;
                }
            };
        }
        return (xy, off, n) -> {
            for (int i = 0; i < n; i++) {
                EUREFFINSeries.webMercToGeoRad(xy[off], xy[off + 1], xy, off);
                off += 2;
            }
        };
    }

    @Override
    public JHeStage geoToWebMerc(boolean isDegrees) {
        if (isDegrees) {
            return (xy, off, n) -> {
                for (int i = 0; i < n; i++) {
                    EUREFFINSeries.geoToWebMerc(xy[off], xy[off + 1], xy, off);
                    off += 2;
                }
            };
        }
        return (xy, off, n) -> {
            for (int i = 0; i < n; i++) {
                EUREFFINSeries.geoToWebMercRad(xy[off], xy[off + 1], xy, off);
                off += 2;
            }
        };
    }

}
