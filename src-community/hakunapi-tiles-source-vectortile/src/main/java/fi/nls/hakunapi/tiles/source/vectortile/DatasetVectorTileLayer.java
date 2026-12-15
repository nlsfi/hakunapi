package fi.nls.hakunapi.tiles.source.vectortile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.tiles.TileMatrix;
import fi.nls.hakunapi.tiles.TileMatrixSet;
import fi.nls.hakunapi.tiles.TileMatrixSetRegistry;
import fi.nls.hakunapi.tiles.VectorTileLayer;
import fi.nls.hakunapi.tiles.VectorTileSource;
import fi.nls.hakunapi.tiles.dataset.TileDataset;
import fi.nls.hakunapi.tiles.dataset.TileDatasetEntry;

public class DatasetVectorTileLayer extends VectorTileLayer {

    /** What a tile of one tile matrix is rendered from: the matching dataset entries in dataset order. */
    public static final class Route {
        private final TileMatrixSet tileMatrixSet;
        private final TileMatrix tileMatrix;
        private final List<Target> targets;
        // what the whole dataset renders for this tile matrix
        private final Match all;

        Route(TileMatrixSet tileMatrixSet, TileMatrix tileMatrix, List<Target> targets,
                Map<String, FeatureType> datasetCollections) {
            this.tileMatrixSet = tileMatrixSet;
            this.tileMatrix = tileMatrix;
            this.targets = targets;
            this.all = select(datasetCollections);
        }

        public TileMatrixSet tileMatrixSet() {
            return tileMatrixSet;
        }

        public TileMatrix tileMatrix() {
            return tileMatrix;
        }

        /** What the whole dataset renders for this tile matrix. */
        public Match all() {
            return all;
        }

        /** Only the passed collections, in dataset entry order; for requests that narrow the dataset. */
        public Match match(List<FeatureType> collections) {
            Map<String, FeatureType> byName = new HashMap<>();
            for (int i = 0; i < collections.size(); i++) {
                byName.putIfAbsent(collections.get(i).getName(), collections.get(i));
            }
            return select(byName);
        }

        private Match select(Map<String, FeatureType> byName) {
            List<FeatureType> collections = new ArrayList<>(targets.size());
            List<String> layerNames = new ArrayList<>(targets.size());
            for (int i = 0; i < targets.size(); i++) {
                Target target = targets.get(i);
                FeatureType ft = byName.get(target.collectionId());
                if (ft != null) {
                    collections.add(ft);
                    layerNames.add(target.layerName());
                }
            }
            return new Match(List.copyOf(collections), List.copyOf(layerNames));
        }
    }

    public record Target(String collectionId, String layerName) {
    }

    public record Match(List<FeatureType> collections, List<String> layerNames) {
    }

    private final VectorTileGenerator generator;
    private final TileDataset dataset;
    private final Set<String> passthroughParams;
    // tile matrix set id -> tile matrix id -> route, resolved once because tiles are requested very often
    private final Map<String, Map<String, Route>> routes;

    public DatasetVectorTileLayer(String id, String title, String description, VectorTileSource source,
            List<String> tileMatrixSetIds, List<String> mediaTypes,
            VectorTileGenerator generator, TileDataset dataset, Set<String> passthroughParams,
            TileMatrixSetRegistry tms, Map<String, FeatureType> collections) {
        super(id, title, description, source, collectionIds(dataset), tileMatrixSetIds, mediaTypes, null);
        this.generator = generator;
        this.dataset = dataset;
        this.passthroughParams = Set.copyOf(passthroughParams);
        this.routes = resolveRoutes(tileMatrixSetIds, dataset, tms, collections);
    }

    private static Map<String, Map<String, Route>> resolveRoutes(List<String> tileMatrixSetIds, TileDataset dataset,
            TileMatrixSetRegistry tms, Map<String, FeatureType> collections) {
        Map<String, Map<String, Route>> routes = new HashMap<>();
        for (String tmsId : tileMatrixSetIds) {
            TileMatrixSet tileMatrixSet = tms.get(tmsId).orElse(null);
            if (tileMatrixSet == null) {
                continue;
            }
            Map<String, Route> byMatrix = new HashMap<>();
            for (TileMatrix tm : tileMatrixSet.getTileMatrices()) {
                List<Target> targets = new ArrayList<>();
                for (TileDatasetEntry entry : dataset.entries()) {
                    if (entry.tileMatrixSetId().equals(tmsId) && entry.tileMatrixIds().contains(tm.getId())) {
                        targets.add(new Target(entry.collectionId(), entry.layerName()));
                    }
                }
                byMatrix.put(tm.getId(), new Route(tileMatrixSet, tm, List.copyOf(targets), collections));
            }
            routes.put(tmsId, Map.copyOf(byMatrix));
        }
        return Map.copyOf(routes);
    }

    /** The route of a tile matrix, or null if the tile matrix set or the tile matrix is not supported. */
    public Route route(String tileMatrixSetId, String tileMatrixId) {
        Map<String, Route> byMatrix = routes.get(tileMatrixSetId);
        return byMatrix == null ? null : byMatrix.get(tileMatrixId);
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
    public List<String> getTileMatrixIds(TileMatrixSet tms, String publicLayer) {
        List<String> ids = new ArrayList<>();
        for (TileDatasetEntry entry : dataset.entries()) {
            if (entry.tileMatrixSetId().equals(tms.getId()) && entry.layerName().equals(publicLayer)) {
                ids.addAll(entry.tileMatrixIds());
            }
        }
        return ids;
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
