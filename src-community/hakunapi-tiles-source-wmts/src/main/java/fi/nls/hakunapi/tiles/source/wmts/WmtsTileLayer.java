package fi.nls.hakunapi.tiles.source.wmts;

import java.util.List;

import fi.nls.hakunapi.tiles.MapTileLayer;
import fi.nls.hakunapi.tiles.MapTileSource;

public class WmtsTileLayer extends MapTileLayer {

    private final WmtsConfig wmtsConfig;

    public WmtsTileLayer(String id, String title, String description, MapTileSource source,
            List<String> tileMatrixSetIds, List<String> mediaTypes, double[] bbox, WmtsConfig wmtsConfig) {
        this(id, title, description, source, tileMatrixSetIds, mediaTypes, bbox, wmtsConfig, null);
    }

    public WmtsTileLayer(String id, String title, String description, MapTileSource source,
            List<String> tileMatrixSetIds, List<String> mediaTypes, double[] bbox, WmtsConfig wmtsConfig,
            String attribution) {
        super(id, title, description, source, tileMatrixSetIds, mediaTypes, bbox, attribution);
        this.wmtsConfig = wmtsConfig;
    }

    public WmtsConfig getWmtsConfig() {
        return wmtsConfig;
    }

}
