package fi.nls.hakunapi.simple.webapp.jakarta.tiles;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.tiles.BytesTile;
import fi.nls.hakunapi.tiles.Tile;
import fi.nls.hakunapi.tiles.TileMatrixSetRegistry;
import fi.nls.hakunapi.tiles.VectorTileLayer;
import fi.nls.hakunapi.tiles.VectorTileSource;
import fi.nls.hakunapi.tiles.config.TilesConfigParser;

/** Serves a precomputed-style dataset tileset whose layers are not feature collections of the service. */
public class TilesOnlyVectorTileSource implements VectorTileSource {

    public static final String TYPE = "tiles-only-test";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public VectorTileLayer parse(HakunaConfigParser cfg, Path path, TileMatrixSetRegistry tms, String layerId) {
        String p = "tiles.layers." + layerId + ".";
        List<String> tmsIds = new TilesConfigParser(cfg).readTileMatrixSetIds(layerId);
        return new VectorTileLayer(layerId, cfg.get(p + "title", layerId), layerId, this,
                List.of("roads", "places"), tmsIds, List.of("application/vnd.mapbox-vector-tile"), null);
    }

    @Override
    public boolean needsCollections(VectorTileLayer layer) {
        return false;
    }

    @Override
    public Optional<Tile> getTile(VectorTileLayer layer, String tileMatrixSetId, String tileMatrix,
            long tileRow, long tileCol, List<FeatureType> collections, String mediaType,
            Map<String, String> requestParams) {
        return Optional.of(new BytesTile(tileMatrixSetId, tileMatrix, tileRow, tileCol,
                layer.getMediaTypes().get(0), new byte[] { 1, 2, 3 }));
    }
}
