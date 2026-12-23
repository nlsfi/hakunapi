package fi.nls.hakunapi.simple.webapp.jakarta.tiles;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.tiles.MapTileLayer;
import fi.nls.hakunapi.tiles.MapTileSource;
import fi.nls.hakunapi.tiles.Tile;
import fi.nls.hakunapi.tiles.TileMatrixSetRegistry;

/** Map layers for metadata tests, serving no tiles. */
public class TestMapTileSource implements MapTileSource {

    @Override
    public String getType() {
        return "map-test";
    }

    @Override
    public MapTileLayer parse(HakunaConfigParser cfg, Path path, TileMatrixSetRegistry tms, String layerId) {
        return new MapTileLayer(layerId, layerId, layerId, this, List.of("WebMercatorQuad"), List.of("image/png"),
                null, cfg.get("tiles.layers." + layerId + ".attribution"));
    }

    @Override
    public Optional<Tile> getTile(MapTileLayer layer, String tileMatrixSetId, String tileMatrix,
            long tileRow, long tileCol, String mediaType, Map<String, String> requestParams) {
        return Optional.empty();
    }
}
