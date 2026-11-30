package fi.nls.hakunapi.tiles.zoom;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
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

public class StubVectorTileSource implements VectorTileSource {

    public static final String TYPE = "stub";

    private final Map<String, byte[]> bodyByLayer = new HashMap<>();

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public VectorTileLayer parse(HakunaConfigParser cfg, Path path, TileMatrixSetRegistry tms, String layerId) {
        String p = "tiles.layers." + layerId + ".";
        boolean absent = Boolean.parseBoolean(cfg.get(p + "stub.absent", "false"));
        if (!absent) {
            String mvtLayerName = cfg.get(p + "stub.mvt.layer");
            bodyByLayer.put(layerId, mvtLayerName == null
                    ? cfg.get(p + "stub.body", layerId).getBytes(StandardCharsets.UTF_8)
                    : mvtTile(mvtLayerName));
        }
        List<String> tmsIds = new TilesConfigParser(cfg).readTileMatrixSetIds(layerId);
        String mediaType = cfg.get(p + "format", "application/vnd.mapbox-vector-tile");
        List<String> collectionIds = List.of(cfg.getMultiple(p + "collections", new String[] { layerId }));
        return new VectorTileLayer(layerId, layerId, layerId, this, collectionIds, tmsIds,
                List.of(mediaType), null);
    }

    @Override
    public boolean needsCollections(VectorTileLayer layer) {
        return false;
    }

    @Override
    public Optional<Tile> getTile(VectorTileLayer layer, String tileMatrixSetId, String tileMatrix,
            long tileRow, long tileCol, List<FeatureType> collections,
            String mediaType, Map<String, String> requestParams) {
        byte[] body = bodyByLayer.get(layer.getId());
        if (body == null) {
            return Optional.empty();
        }
        return Optional.of(new BytesTile(tileMatrixSetId, tileMatrix, tileRow, tileCol,
                layer.getMediaTypes().get(0), body));
    }

    private static byte[] mvtTile(String layerName) {
        byte[] name = layerName.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream layer = new ByteArrayOutputStream();
        layer.write(0x0a);
        writeVarint(layer, name.length);
        layer.writeBytes(name);

        ByteArrayOutputStream tile = new ByteArrayOutputStream();
        tile.write(0x1a);
        writeVarint(tile, layer.size());
        tile.writeBytes(layer.toByteArray());
        return tile.toByteArray();
    }

    private static void writeVarint(ByteArrayOutputStream out, long value) {
        long remaining = value;
        while ((remaining & ~0x7fL) != 0) {
            out.write((int) ((remaining & 0x7f) | 0x80));
            remaining >>>= 7;
        }
        out.write((int) remaining);
    }

}
