package fi.nls.hakunapi.tiles.dataset;

import java.util.List;
import java.util.Objects;

/**
 * One collection mapped to a tile matrix set and a set of tile matrices within a tile dataset.
 */
public record TileDatasetEntry(String id, String tileMatrixSetId, List<String> tileMatrixIds, String collectionId,
        String layerName) {

    public TileDatasetEntry {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(tileMatrixSetId, "tileMatrixSetId");
        Objects.requireNonNull(tileMatrixIds, "tileMatrixIds");
        Objects.requireNonNull(collectionId, "collectionId");
        Objects.requireNonNull(layerName, "layerName");
        tileMatrixIds = List.copyOf(tileMatrixIds);
    }
}
