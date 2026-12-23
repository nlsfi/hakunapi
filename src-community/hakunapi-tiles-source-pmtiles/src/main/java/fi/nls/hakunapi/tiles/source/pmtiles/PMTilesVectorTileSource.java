package fi.nls.hakunapi.tiles.source.pmtiles;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.tiles.BytesTile;
import fi.nls.hakunapi.tiles.Tile;
import fi.nls.hakunapi.tiles.TileMatrixSetRegistry;
import fi.nls.hakunapi.tiles.VectorTileLayer;
import fi.nls.hakunapi.tiles.VectorTileSource;

public class PMTilesVectorTileSource implements VectorTileSource {
    private static final Logger LOG = LoggerFactory.getLogger(PMTilesVectorTileSource.class);

    public static final String TYPE = "pmtiles-vector";

    private final List<PMTilesArchive> archives = new ArrayList<>();

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public VectorTileLayer parse(HakunaConfigParser cfg, Path path, TileMatrixSetRegistry tms, String layerId)
            throws Exception {
        PMTilesTileSource.Parsed parsed = PMTilesTileSource.parse(cfg, path, layerId, archives, true);
        List<String> collectionIds = List.of(
                cfg.getMultiple("tiles.layers." + layerId + ".collections", new String[] { layerId }));
        return new PMTilesVectorTileLayer(layerId, parsed.title(), parsed.description(), this,
                collectionIds, parsed.tmsIds(), List.of(parsed.config().mediaType()), null,
                parsed.config(), layerName(cfg, layerId, parsed.config().archive()));
    }

    /** The layer name inside the tiles, or null when unknown and the collection id has to do. */
    private static String layerName(HakunaConfigParser cfg, String layerId, PMTilesArchive archive) {
        String configured = cfg.get("tiles.layers." + layerId + ".pmtiles.layer");
        if (configured != null) {
            return configured;
        }
        try {
            Optional<String> name = archive.singleVectorLayerName();
            if (name.isEmpty()) {
                LOG.info("pmtiles tile layer {}: metadata does not name exactly one vector layer,"
                        + " using the collection id", layerId);
            }
            return name.orElse(null);
        } catch (Exception e) {
            LOG.warn("pmtiles tile layer {}: could not read metadata, using the collection id", layerId, e);
            return null;
        }
    }

    @Override
    public boolean needsCollections(VectorTileLayer layer) {
        return false;
    }

    @Override
    public Optional<Tile> getTile(VectorTileLayer layer, String tileMatrixSetId, String tileMatrix,
            long tileRow, long tileCol, List<FeatureType> collections, String mediaType,
            Map<String, String> requestParams) throws Exception {
        PMTilesConfig cfg = ((PMTilesVectorTileLayer) layer).getPMTilesConfig();
        return PMTilesTileSource.readTile(cfg, tileMatrixSetId, tileMatrix, tileRow, tileCol);
    }

    @Override
    public void close() throws Exception {
        PMTilesTileSource.closeAll(archives);
    }
}
