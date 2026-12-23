package fi.nls.hakunapi.tiles;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import fi.nls.hakunapi.core.FeatureType;

/** Kept apart from FeatureServiceConfig so hakunapi-core has no dependency on the tiles module. */
public class TilesServiceConfig {

    /**
     * For stored tiles when nothing is configured. Not immutable: tile URLs carry no version, so a client has to
     * be able to see an updated dataset.
     */
    public static final String DEFAULT_CACHE_CONTROL = "max-age=3600";

    private final Map<String, VectorTileLayer> vectorLayers;
    private final Map<String, MapTileLayer> mapLayers;
    private final TileMatrixSetRegistry tileMatrixSets;
    private final Map<String, FeatureType> dataCollections;
    private final String cacheControl;
    private final Map<String, String> layerCacheControls;

    public TilesServiceConfig(List<VectorTileLayer> vectorLayers, List<MapTileLayer> mapLayers,
            TileMatrixSetRegistry tileMatrixSets) {
        this(vectorLayers, mapLayers, tileMatrixSets, Map.of());
    }

    /** dataCollections are all configured collections, also those the service does not publish. */
    public TilesServiceConfig(List<VectorTileLayer> vectorLayers, List<MapTileLayer> mapLayers,
            TileMatrixSetRegistry tileMatrixSets, Map<String, FeatureType> dataCollections) {
        this(vectorLayers, mapLayers, tileMatrixSets, dataCollections, null, Map.of());
    }

    /** cacheControl is the Cache-Control of the service's tiles, layerCacheControls that of each layer by id. */
    public TilesServiceConfig(List<VectorTileLayer> vectorLayers, List<MapTileLayer> mapLayers,
            TileMatrixSetRegistry tileMatrixSets, Map<String, FeatureType> dataCollections,
            String cacheControl, Map<String, String> layerCacheControls) {
        Map<String, VectorTileLayer> vmap = new LinkedHashMap<>();
        for (VectorTileLayer layer : vectorLayers) {
            vmap.put(layer.getId(), layer);
        }
        Map<String, MapTileLayer> mmap = new LinkedHashMap<>();
        for (MapTileLayer layer : mapLayers) {
            mmap.put(layer.getId(), layer);
        }
        this.vectorLayers = vmap;
        this.mapLayers = mmap;
        this.tileMatrixSets = tileMatrixSets;
        this.dataCollections = Map.copyOf(dataCollections);
        this.cacheControl = cacheControl;
        this.layerCacheControls = Map.copyOf(layerCacheControls);
    }

    /** Null when not configured. */
    public String getCacheControl() {
        return cacheControl;
    }

    /** The layer's own or the service's; null when neither is configured. */
    public String getCacheControl(String layerId) {
        return layerCacheControls.getOrDefault(layerId, cacheControl);
    }

    public FeatureType getDataCollection(String id) {
        return dataCollections.get(id);
    }

    public Collection<VectorTileLayer> getVectorLayers() {
        return vectorLayers.values();
    }

    public Optional<VectorTileLayer> getVectorLayer(String id) {
        return Optional.ofNullable(vectorLayers.get(id));
    }

    public boolean hasVectorLayers() {
        return !vectorLayers.isEmpty();
    }

    public Collection<MapTileLayer> getMapLayers() {
        return mapLayers.values();
    }

    public Optional<MapTileLayer> getMapLayer(String id) {
        return Optional.ofNullable(mapLayers.get(id));
    }

    public boolean hasMapLayers() {
        return !mapLayers.isEmpty();
    }

    public boolean hasTileLayers() {
        return !vectorLayers.isEmpty() || !mapLayers.isEmpty();
    }

    public TileMatrixSetRegistry getTileMatrixSets() {
        return tileMatrixSets;
    }

}
