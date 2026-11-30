package fi.nls.hakunapi.tiles.zoom;

import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.ServiceLoader;
import java.util.LinkedHashSet;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.tiles.BytesTile;
import fi.nls.hakunapi.tiles.Tile;
import fi.nls.hakunapi.tiles.TileMatrix;
import fi.nls.hakunapi.tiles.TileMatrixSet;
import fi.nls.hakunapi.tiles.TileMatrixSetRegistry;
import fi.nls.hakunapi.tiles.VectorTileLayer;
import fi.nls.hakunapi.tiles.VectorTileSource;
import fi.nls.hakunapi.tiles.config.TilesConfigParser;
import fi.nls.hakunapi.tiles.mvt.MvtLayerExtract;
import fi.nls.hakunapi.tiles.mvt.MvtLayerRename;

/** Delegates per zoom to the first configured backing covering it; a zoom no backing covers yields an empty tile, not a 404. */
public class ZoomRoutedVectorTileSource implements VectorTileSource {

    private static final Logger LOG = LoggerFactory.getLogger(ZoomRoutedVectorTileSource.class);

    public static final String TYPE = "zoom-routed-vector";

    public static final String DEFAULT_MEDIA_TYPE = "application/vnd.mapbox-vector-tile";

    /** A protobuf Tile with no layers is zero bytes: a well-formed empty tile. */
    private static final byte[] EMPTY_MVT = new byte[0];

    private final Map<String, List<ZoomBacking>> backingsByLayer = new LinkedHashMap<>();

    /** Resolved once and on first use: ServiceLoader finds this class too, so resolving in the constructor recurses. */
    private Map<String, VectorTileSource> backingSources;

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public VectorTileLayer parse(HakunaConfigParser cfg, Path path, TileMatrixSetRegistry tms, String layerId)
            throws Exception {
        TilesConfigParser tiles = new TilesConfigParser(cfg);
        String p = "tiles.layers." + layerId + ".";

        String title = cfg.get(p + "title", layerId);
        String description = cfg.get(p + "description", title);
        List<String> tmsIds = tiles.readTileMatrixSetIds(layerId);
        List<String> collectionIds = List.of(cfg.getMultiple(p + "collections", new String[] { layerId }));

        String[] backingIds = cfg.getMultiple(p + "backings");
        if (backingIds.length == 0) {
            throw new IllegalArgumentException("tile layer " + layerId + ": " + p
                    + "backings must name at least one backing");
        }

        HakunaConfigParser backingCfg = withInheritedDefaults(cfg, layerId, backingIds, tmsIds);

        if (backingSources == null) {
            backingSources = sourcesByType();
        }
        List<ZoomBacking> backings = new ArrayList<>(backingIds.length);
        List<String> mediaTypes = new ArrayList<>();
        for (String backingId : backingIds) {
            ZoomBacking backing = parseBacking(backingCfg, path, tms, layerId, backingId, backingSources);
            backings.add(backing);
            for (String mediaType : backing.layer().getMediaTypes()) {
                if (!mediaTypes.contains(mediaType)) {
                    mediaTypes.add(mediaType);
                }
            }
        }
        validatePublicLayers(layerId, collectionIds, backings);
        backingsByLayer.put(layerId, backings);

        LOG.info("zoom-routed vector tile layer {} -> {} backing(s), collections={}",
                layerId, backings.size(), collectionIds);
        return new VectorTileLayer(layerId, title, description, this, collectionIds, tmsIds,
                mediaTypes, null);
    }

    private ZoomBacking parseBacking(HakunaConfigParser cfg, Path path, TileMatrixSetRegistry tms,
            String layerId, String backingId, Map<String, VectorTileSource> byType) throws Exception {
        String bp = "tiles.layers." + layerId + "." + backingId + ".";

        String type = cfg.get(bp + "type");
        if (type == null) {
            throw new IllegalArgumentException("tile layer " + layerId + " backing " + backingId
                    + ": " + bp + "type is required");
        }
        if (TYPE.equals(type)) {
            throw new IllegalArgumentException("tile layer " + layerId + " backing " + backingId
                    + ": a " + TYPE + " backing cannot itself be " + TYPE);
        }
        VectorTileSource source = byType.get(type);
        if (source == null) {
            throw new IllegalArgumentException("tile layer " + layerId + " backing " + backingId
                    + ": unknown vector tile source type '" + type + "'; on the classpath: "
                    + byType.keySet());
        }

        String resolutionRange = cfg.get(bp + "resolutionLevels");
        String zoomRange = cfg.get(bp + "zoom");
        if (resolutionRange != null && zoomRange != null) {
            throw new IllegalArgumentException("tile layer " + layerId + " backing " + backingId
                + ": configure either resolutionLevels or zoom, not both");
        }
        boolean resolutionLevels = resolutionRange != null;
        String range = resolutionLevels ? resolutionRange : zoomRange;
        String extractedLayerName = cfg.get(bp + "layer");
        String publicLayerName = cfg.get(bp + "layerName");
        if (extractedLayerName != null && publicLayerName != null) {
            throw new IllegalArgumentException("tile layer " + layerId + " backing " + backingId
                + ": configure either layer or layerName, not both");
        }

        // The backing's source sees the backing prefix as its layer id.
        VectorTileLayer backingLayer = source.parse(cfg, path, tms, layerId + "." + backingId);
        int[] levels = parseLevelRange(layerId, backingId, range,
            resolutionLevels ? "resolutionLevels" : "zoom");
        Map<String, List<String>> matrixIdsByTms = new LinkedHashMap<>();
        for (String tmsId : backingLayer.getTileMatrixSetIds()) {
            TileMatrixSet tileMatrixSet = tms.get(tmsId).orElseThrow(() -> new IllegalArgumentException(
                "tile layer " + layerId + " backing " + backingId
                    + ": unknown tile matrix set '" + tmsId + "'"));
            List<String> matrixIds = new ArrayList<>();
            for (TileMatrix matrix : tileMatrixSet.getTileMatrices()) {
            matrixIds.add(matrix.getId());
            }
            matrixIdsByTms.put(tmsId, List.copyOf(matrixIds));
        }

        LOG.info("  backing {} type={} {}={}-{}{}", backingId, type,
            resolutionLevels ? "resolutionLevels" : "zoom", levels[0], levels[1],
                publicLayerName != null ? " layerName=" + publicLayerName
                        : extractedLayerName == null ? "" : " layer=" + extractedLayerName);
        return new ZoomBacking(backingId, levels[0], levels[1], resolutionLevels,
                matrixIdsByTms, extractedLayerName, publicLayerName, backingLayer);
    }

    private static void validatePublicLayers(String layerId, List<String> collectionIds,
            List<ZoomBacking> backings) {
        boolean usesPublicLayerNames = backings.stream().anyMatch(b -> b.publicLayerName() != null);
        if (!usesPublicLayerNames) {
            return;
        }

        Map<String, Set<Integer>> occupied = new LinkedHashMap<>();
        for (ZoomBacking backing : backings) {
            if (backing.publicLayerName() == null) {
                throw new IllegalArgumentException("tile layer " + layerId + " backing " + backing.id()
                        + ": layerName is required when any backing uses layerName");
            }
            if (!backing.resolutionLevels()) {
                throw new IllegalArgumentException("tile layer " + layerId + " backing " + backing.id()
                        + ": layerName requires resolutionLevels");
            }
            List<String> backingCollections = backing.layer().getCollectionIds();
            if (backingCollections.size() != 1) {
                throw new IllegalArgumentException("tile layer " + layerId + " backing " + backing.id()
                        + ": layerName requires exactly one backing collection");
            }
            if (!collectionIds.contains(backingCollections.get(0))) {
                throw new IllegalArgumentException("tile layer " + layerId + " backing " + backing.id()
                        + ": backing collection '" + backingCollections.get(0)
                        + "' must be included in tiles.layers." + layerId + ".collections");
            }
            if (backing.minLevel() < 0) {
                throw new IllegalArgumentException("tile layer " + layerId + " backing " + backing.id()
                        + ": resolutionLevels cannot be negative");
            }

            for (Map.Entry<String, List<String>> tms : backing.matrixIdsByTileMatrixSet().entrySet()) {
                List<String> matrixIds = tms.getValue();
                if (backing.maxLevel() >= matrixIds.size()) {
                    throw new IllegalArgumentException("tile layer " + layerId + " backing " + backing.id()
                            + ": resolutionLevels " + backing.minLevel() + "-" + backing.maxLevel()
                            + " exceed tile matrix set '" + tms.getKey() + "'");
                }
                Set<Integer> levels = occupied.computeIfAbsent(
                        tms.getKey() + "\u0000" + backing.publicLayerName(), key -> new LinkedHashSet<>());
                for (int level = backing.minLevel(); level <= backing.maxLevel(); level++) {
                    if (!levels.add(level)) {
                        throw new IllegalArgumentException("tile layer " + layerId + " has overlapping"
                                + " resolutionLevels for layerName '" + backing.publicLayerName()
                                + "' in tile matrix set '" + tms.getKey() + "'");
                    }
                }
            }
        }
    }

    /** Inherits tileMatrixSets from the layer, else a backing falls back to WebMercatorQuad; a copy because the parser is shared. */
    private static HakunaConfigParser withInheritedDefaults(HakunaConfigParser cfg, String layerId,
            String[] backingIds, List<String> tmsIds) {
        Properties p = new Properties();
        p.putAll(cfg.getProperties());
        String tms = String.join(",", tmsIds);
        for (String backingId : backingIds) {
            String bp = "tiles.layers." + layerId + "." + backingId + ".";
            p.putIfAbsent(bp + "tileMatrixSets", tms);
        }
        return new HakunaConfigParser(p);
    }

    /** Parses n or n-m; required, since a backing with no zoom range would be a catch-all. */
    private static int[] parseLevelRange(String layerId, String backingId, String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("tile layer " + layerId + " backing " + backingId
                    + ": " + property + " is required");
        }
        String s = value.trim();
        int dash = s.indexOf('-');
        try {
            if (dash < 0) {
                int z = Integer.parseInt(s);
                return new int[] { z, z };
            }
            int min = Integer.parseInt(s.substring(0, dash).trim());
            int max = Integer.parseInt(s.substring(dash + 1).trim());
            if (min > max) {
                throw new IllegalArgumentException("tile layer " + layerId + " backing " + backingId
                    + ": " + property + " '" + value + "' is inverted");
            }
            return new int[] { min, max };
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("tile layer " + layerId + " backing " + backingId
                    + ": " + property + " '" + value + "' is not a level or an n-m range");
        }
    }

    private static Map<String, VectorTileSource> sourcesByType() {
        Map<String, VectorTileSource> byType = new LinkedHashMap<>();
        for (VectorTileSource source : ServiceLoader.load(VectorTileSource.class)) {
            if (!TYPE.equals(source.getType())) {
                byType.put(source.getType(), source);
            }
        }
        return byType;
    }

    @Override
    public Set<String> getPassthroughParams(VectorTileLayer layer) {
        Set<String> params = new LinkedHashSet<>();
        for (ZoomBacking backing : backings(layer)) {
            params.addAll(backing.layer().getSource().getPassthroughParams(backing.layer()));
        }
        return params;
    }

    @Override
    public boolean needsCollections(VectorTileLayer layer) {
        for (ZoomBacking backing : backings(layer)) {
            if (backing.layer().getSource().needsCollections(backing.layer())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Optional<Tile> getTile(VectorTileLayer layer, String tileMatrixSetId, String tileMatrix,
            long tileRow, long tileCol, List<FeatureType> collections,
            String mediaType, Map<String, String> requestParams) throws Exception {
        List<ZoomBacking> backings = backings(layer);
        if (backings.get(0).publicLayerName() != null) {
            return getTileWithPublicLayers(layer, tileMatrixSetId, tileMatrix, tileRow, tileCol,
                    collections, mediaType, requestParams, backings);
        }
        for (ZoomBacking backing : backings(layer)) {
            if (!backing.covers(tileMatrixSetId, tileMatrix)) {
                continue;
            }
            VectorTileLayer backingLayer = backing.layer();
            Optional<Tile> tile = backingLayer.getSource().getTile(backingLayer, tileMatrixSetId,
                    tileMatrix, tileRow, tileCol, collections, mediaType, requestParams);
            if (tile.isEmpty()) {
                // The backing owns this zoom: an address it holds no tile for is empty, not a fall-through.
                return empty(layer, tileMatrixSetId, tileMatrix, tileRow, tileCol, mediaType);
            }
            if (backing.extractedLayerName() == null) {
                // Relayed whole so a lazy tile stays lazy.
                return tile;
            }
            String encoding = tile.get().getContentEncoding();
            if (encoding != null) {
                // Extraction needs uncompressed tiles; a compressed backing is served whole, by a layer configured without layer=.
                throw new IllegalStateException("Backing " + backing.id() + " of tile layer "
                        + layer.getId() + " serves " + encoding + "-encoded tiles, which layer '"
                        + backing.extractedLayerName() + "' cannot be extracted from; drop the layer setting"
                        + " and serve the backing whole");
            }
            // Extraction needs the bytes, so a lazy tile is materialised.
            byte[] extracted = MvtLayerExtract.extract(tile.get().getBytes(), backing.extractedLayerName());
            if (extracted == null) {
                // The tile has no layer of that name: empty.
                return empty(layer, tileMatrixSetId, tileMatrix, tileRow, tileCol, mediaType);
            }
            return Optional.of(new BytesTile(tileMatrixSetId, tileMatrix, tileRow, tileCol,
                    tile.get().getMediaType(), extracted));
        }
        return empty(layer, tileMatrixSetId, tileMatrix, tileRow, tileCol, mediaType);
    }

    private Optional<Tile> getTileWithPublicLayers(VectorTileLayer layer, String tileMatrixSetId,
            String tileMatrix, long tileRow, long tileCol, List<FeatureType> collections,
            String mediaType, Map<String, String> requestParams, List<ZoomBacking> backings) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (ZoomBacking backing : backings) {
            if (!backing.covers(tileMatrixSetId, tileMatrix)) {
                continue;
            }
            VectorTileLayer backingLayer = backing.layer();
            List<FeatureType> selected = new ArrayList<>();
            String collectionId = backingLayer.getCollectionIds().get(0);
            for (FeatureType collection : collections) {
                if (collectionId.equals(collection.getName())) {
                    selected.add(collection);
                    break;
                }
            }
            if (selected.isEmpty() && backingLayer.getSource().needsCollections(backingLayer)) {
                continue;
            }
            Optional<Tile> tile = backingLayer.getSource().getTile(backingLayer, tileMatrixSetId,
                    tileMatrix, tileRow, tileCol, selected, mediaType, requestParams);
            if (tile.isEmpty()) {
                continue;
            }
            if (tile.get().getContentEncoding() != null) {
                throw new IllegalStateException("Backing " + backing.id() + " of tile layer "
                        + layer.getId() + " serves encoded tiles that cannot be composed");
            }
            byte[] renamed = MvtLayerRename.rename(tile.get().getBytes(), collectionId,
                    backing.publicLayerName());
            out.writeBytes(renamed);
        }
        if (out.size() == 0) {
            return empty(layer, tileMatrixSetId, tileMatrix, tileRow, tileCol, mediaType);
        }
        return Optional.of(new BytesTile(tileMatrixSetId, tileMatrix, tileRow, tileCol,
                mediaType == null ? DEFAULT_MEDIA_TYPE : mediaType, out.toByteArray()));
    }

    private static Optional<Tile> empty(VectorTileLayer layer, String tileMatrixSetId,
            String tileMatrix, long tileRow, long tileCol, String requestedMediaType) {
        String mediaType = requestedMediaType != null ? requestedMediaType
                : layer.getMediaTypes().isEmpty() ? DEFAULT_MEDIA_TYPE : layer.getMediaTypes().get(0);
        return Optional.of(new BytesTile(tileMatrixSetId, tileMatrix, tileRow, tileCol,
                mediaType, EMPTY_MVT));
    }

    private List<ZoomBacking> backings(VectorTileLayer layer) {
        List<ZoomBacking> backings = backingsByLayer.get(layer.getId());
        if (backings == null) {
            throw new IllegalStateException("No backings parsed for tile layer " + layer.getId());
        }
        return backings;
    }

    @Override
    public void close() throws Exception {
        Exception first = null;
        if (backingSources == null) {
            backingsByLayer.clear();
            return;
        }
        for (VectorTileSource source : backingSources.values()) {
            try {
                source.close();
            } catch (Exception e) {
                if (first == null) {
                    first = e;
                }
            }
        }
        backingSources.clear();
        backingsByLayer.clear();
        if (first != null) {
            throw first;
        }
    }

}
