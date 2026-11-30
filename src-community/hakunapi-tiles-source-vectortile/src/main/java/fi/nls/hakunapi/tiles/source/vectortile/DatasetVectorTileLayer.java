package fi.nls.hakunapi.tiles.source.vectortile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import fi.nls.hakunapi.tiles.VectorTileLayer;
import fi.nls.hakunapi.tiles.VectorTileSource;
import fi.nls.hakunapi.tiles.dataset.TileDataset;
import fi.nls.hakunapi.tiles.dataset.TileDatasetEntry;

public class DatasetVectorTileLayer extends VectorTileLayer {
    private final VectorTileGenerator generator;
    private final TileDataset dataset;
    private final Set<String> passthroughParams;

    public DatasetVectorTileLayer(String id, String title, String description, VectorTileSource source,
            List<String> tileMatrixSetIds, List<String> mediaTypes,
            VectorTileGenerator generator, TileDataset dataset, Set<String> passthroughParams) {
        super(id, title, description, source, collectionIds(dataset), tileMatrixSetIds, mediaTypes, null);
        this.generator = generator;
        this.dataset = dataset;
        this.passthroughParams = Set.copyOf(passthroughParams);
    }

    private static List<String> collectionIds(TileDataset dataset) {
        return dataset.entries().stream()
                .map(TileDatasetEntry::collectionId)
                .distinct()
                .toList();
    }

    @Override
    public Map<String, List<String>> getPublicLayers(String tileMatrixSetId) {
        Map<String, List<String>> layers = new LinkedHashMap<>();
        for (TileDatasetEntry entry : dataset.entries()) {
            if (!entry.tileMatrixSetId().equals(tileMatrixSetId)) {
                continue;
            }
            List<String> collectionIds = layers.computeIfAbsent(entry.layerName(), k -> new ArrayList<>());
            if (!collectionIds.contains(entry.collectionId())) {
                collectionIds.add(entry.collectionId());
            }
        }
        Map<String, List<String>> immutable = new LinkedHashMap<>();
        layers.forEach((name, ids) -> immutable.put(name, List.copyOf(ids)));
        return immutable;
    }

    @Override
    public boolean isCollectionTileset() {
        return false;
    }

    public VectorTileGenerator getGenerator() {
        return generator;
    }

    public TileDataset getDataset() {
        return dataset;
    }

    public Set<String> getPassthroughParams() {
        return passthroughParams;
    }
}
