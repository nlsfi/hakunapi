package fi.nls.hakunapi.proj.jhe;

/**
 * JHS-197: the term-by-term series and the iterative inverse of EUREFFIN.
 */
final class JHeExactAlgorithm implements JHeAlgorithm {

    static final JHeAlgorithm INSTANCE = new JHeExactAlgorithm();

    private JHeExactAlgorithm() {
        // Use INSTANCE
    }

    @Override
    public JHeStage planeToGeo(double k0, double l0, double E0, boolean isDegrees) {
        if (isDegrees) {
            return (xy, off, n) -> {
                for (int i = 0; i < n; i++) {
                    EUREFFIN.planeToGeo(xy[off], xy[off + 1], k0, l0, E0, xy, off);
                    off += 2;
                }
            };
        }
        return (xy, off, n) -> {
            for (int i = 0; i < n; i++) {
                EUREFFIN.planeToGeoRad(xy[off], xy[off + 1], k0, l0, E0, xy, off);
                off += 2;
            }
        };
    }

    @Override
    public JHeStage geoToPlane(double k0, double l0, double E0, boolean isDegrees) {
        if (isDegrees) {
            return (xy, off, n) -> {
                for (int i = 0; i < n; i++) {
                    EUREFFIN.geoToPlane(xy[off], xy[off + 1], k0, l0, E0, xy, off);
                    off += 2;
                }
            };
        }
        return (xy, off, n) -> {
            for (int i = 0; i < n; i++) {
                EUREFFIN.geoToPlaneRad(xy[off], xy[off + 1], k0, l0, E0, xy, off);
                off += 2;
            }
        };
    }

    @Override
    public JHeStage webMercToGeo(boolean isDegrees) {
        if (isDegrees) {
            // EUREFFIN has no degree-reading Web Mercator inverse, so the conversion is done here
            return (xy, off, n) -> {
                for (int i = 0; i < n; i++) {
                    EUREFFIN.webMercToGeoRad(xy[off], xy[off + 1], xy, off);
                    xy[off] = Math.toDegrees(xy[off]);
                    xy[off + 1] = Math.toDegrees(xy[off + 1]);
                    off += 2;
                }
            };
        }
        return (xy, off, n) -> {
            for (int i = 0; i < n; i++) {
                EUREFFIN.webMercToGeoRad(xy[off], xy[off + 1], xy, off);
                off += 2;
            }
        };
    }

    @Override
    public JHeStage geoToWebMerc(boolean isDegrees) {
        if (isDegrees) {
            return (xy, off, n) -> {
                for (int i = 0; i < n; i++) {
                    EUREFFIN.geoToWebMerc(xy[off], xy[off + 1], xy, off);
                    off += 2;
                }
            };
        }
        return (xy, off, n) -> {
            for (int i = 0; i < n; i++) {
                EUREFFIN.geoToWebMercRad(xy[off], xy[off + 1], xy, off);
                off += 2;
            }
        };
    }

}
