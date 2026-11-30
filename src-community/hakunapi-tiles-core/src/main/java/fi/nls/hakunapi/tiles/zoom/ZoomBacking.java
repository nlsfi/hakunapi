package fi.nls.hakunapi.tiles.zoom;

import java.util.List;
import java.util.Map;

import fi.nls.hakunapi.tiles.VectorTileLayer;

/** layerName is the Layer.name to extract from the backing tiles, or null to relay them whole. */
public record ZoomBacking(
        String id,
        int minLevel,
        int maxLevel,
        boolean resolutionLevels,
        Map<String, List<String>> matrixIdsByTileMatrixSet,
        String extractedLayerName,
        String publicLayerName,
        VectorTileLayer layer) {

    public ZoomBacking {
        matrixIdsByTileMatrixSet = Map.copyOf(matrixIdsByTileMatrixSet);
    }

    public boolean covers(String tileMatrixSetId, String tileMatrix) {
        List<String> matrixIds = matrixIdsByTileMatrixSet.get(tileMatrixSetId);
        if (matrixIds == null) {
            return false;
        }

        int level;
        if (resolutionLevels) {
            level = matrixIds.indexOf(tileMatrix);
        } else {
            try {
                level = Integer.parseInt(tileMatrix);
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return level >= minLevel && level <= maxLevel;
    }

}
