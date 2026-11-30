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
        private final Map<String, int[]> targetIndexesByCollection;
        // what the whole dataset renders for this tile matrix; resolved at startup by bindCollections
        private volatile Match all = new Match(List.of(), List.of());

        Route(TileMatrixSet tileMatrixSet, TileMatrix tileMatrix, List<Target> targets,
                Map<String, int[]> targetIndexesByCollection) {
            this.tileMatrixSet = tileMatrixSet;
            this.tileMatrix = tileMatrix;
            this.targets = targets;
            this.targetIndexesByCollection = targetIndexesByCollection;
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

        void bindAll(List<FeatureType> datasetCollections) {
            all = compute(datasetCollections);
        }

        /** Picks the passed collections that the tile matrix renders, in dataset entry order. */
        public Match match(List<FeatureType> collections) {
            return compute(collections);
        }

        private Match compute(List<FeatureType> collections) {
            FeatureType[] slots = new FeatureType[targets.size()];
            for (int j = 0; j < collections.size(); j++) {
                FeatureType ft = collections.get(j);
                int[] indexes = targetIndexesByCollection.get(ft.getName());
                if (indexes != null) {
                    for (int i : indexes) {
                        if (slots[i] == null) {
                            slots[i] = ft;
                        }
                    }
                }
            }
            List<FeatureType> cols = new ArrayList<>(slots.length);
            List<String> names = new ArrayList<>(slots.length);
            for (int i = 0; i < slots.length; i++) {
                if (slots[i] != null) {
                    cols.add(slots[i]);
                    names.add(targets.get(i).layerName());
                }
            }
            return new Match(List.copyOf(cols), List.copyOf(names));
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
            TileMatrixSetRegistry tms) {
        super(id, title, description, source, collectionIds(dataset), tileMatrixSetIds, mediaTypes, null);
        this.generator = generator;
        this.dataset = dataset;
        this.passthroughParams = Set.copyOf(passthroughParams);
        this.routes = resolveRoutes(tileMatrixSetIds, dataset, tms);
    }

    private static Map<String, Map<String, Route>> resolveRoutes(List<String> tileMatrixSetIds, TileDataset dataset,
            TileMatrixSetRegistry tms) {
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
                Map<String, List<Integer>> indexes = new HashMap<>();
                for (int i = 0; i < targets.size(); i++) {
                    indexes.computeIfAbsent(targets.get(i).collectionId(), k -> new ArrayList<>()).add(i);
                }
                Map<String, int[]> byCollection = new HashMap<>();
                indexes.forEach((id, list) -> byCollection.put(id, list.stream().mapToInt(Integer::intValue).toArray()));
                byMatrix.put(tm.getId(), new Route(tileMatrixSet, tm, List.copyOf(targets), Map.copyOf(byCollection)));
            }
            routes.put(tmsId, Map.copyOf(byMatrix));
        }
        return Map.copyOf(routes);
    }

    /** Resolves what the whole dataset renders for every tile matrix, once the service collections are known. */
    public void bindCollections(Map<String, FeatureType> collections) {
        List<FeatureType> all = new ArrayList<>();
        for (String id : getCollectionIds()) {
            FeatureType ft = collections.get(id);
            if (ft != null) {
                all.add(ft);
            }
        }
        for (Map<String, Route> byMatrix : routes.values()) {
            for (Route route : byMatrix.values()) {
                route.bindAll(all);
            }
        }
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
