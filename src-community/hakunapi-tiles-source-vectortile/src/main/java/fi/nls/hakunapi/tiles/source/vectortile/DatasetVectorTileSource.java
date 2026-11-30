package fi.nls.hakunapi.tiles.source.vectortile;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.tiles.BodyTile;
import fi.nls.hakunapi.tiles.Tile;
import fi.nls.hakunapi.tiles.TileBody;
import fi.nls.hakunapi.tiles.TileMatrix;
import fi.nls.hakunapi.tiles.TileMatrixSet;
import fi.nls.hakunapi.tiles.TileMatrixSetRegistry;
import fi.nls.hakunapi.tiles.VectorTileLayer;
import fi.nls.hakunapi.tiles.VectorTileSource;
import fi.nls.hakunapi.tiles.config.TilesConfigParser;
import fi.nls.hakunapi.tiles.dataset.TileDataset;
import fi.nls.hakunapi.tiles.dataset.TileDatasetEntry;

/** VectorTileSource that renders the entries of a tile dataset that cover the requested tile. */
public class DatasetVectorTileSource implements VectorTileSource {
    private static final Logger LOG = LoggerFactory.getLogger(DatasetVectorTileSource.class);

    public static final String TYPE = "dataset";

    private TileMatrixSetRegistry tms;

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public VectorTileLayer parse(HakunaConfigParser cfg, Path path, TileMatrixSetRegistry tms, String layerId)
            throws Exception {
        this.tms = tms;

        TilesConfigParser tiles = new TilesConfigParser(cfg);
        String p = "tiles.layers." + layerId + ".";
        String gp = p + "vectortile.";

        String title = cfg.get(p + "title", layerId);
        String description = cfg.get(p + "description", title);
        String datasetId = cfg.get(p + "dataset", layerId);
        TileDataset dataset = tiles.readTileDataset(datasetId, tms);
        List<String> tmsIds = readTileMatrixSetIds(cfg, p, dataset, layerId);
        String mediaType = cfg.get(gp + "format", VectorTileGeneratorSource.DEFAULT_MEDIA_TYPE);
        Set<String> passthrough = Set.of(cfg.getMultiple(gp + "passthroughParams"));

        VectorTileGenerator generator = VectorTileGeneratorSource.bindGenerator(cfg, gp, layerId);

        LOG.info("dataset tile layer {} -> dataset={} generator={} type={} entries={}",
                layerId, datasetId, generator.getType(), mediaType, dataset.entries().size());
        return new DatasetVectorTileLayer(layerId, title, description, this, tmsIds,
                List.of(mediaType), generator, dataset, passthrough);
    }

    private static List<String> readTileMatrixSetIds(HakunaConfigParser cfg, String p, TileDataset dataset,
            String layerId) {
        List<String> entryTmsIds = dataset.entries().stream()
                .map(TileDatasetEntry::tileMatrixSetId)
                .distinct()
                .toList();
        String[] configured = cfg.getMultiple(p + "tileMatrixSets", null);
        if (configured == null) {
            return entryTmsIds;
        }
        List<String> allowed = Arrays.asList(configured);
        for (String entryTmsId : entryTmsIds) {
            if (!allowed.contains(entryTmsId)) {
                throw new IllegalArgumentException("tile layer " + layerId + ": tileMatrixSets " + allowed
                        + " does not include tileMatrixSet " + entryTmsId + " used by dataset " + dataset.id());
            }
        }
        return allowed;
    }

    @Override
    public void validate(VectorTileLayer layer, Map<String, FeatureType> collections) {
        DatasetVectorTileLayer l = (DatasetVectorTileLayer) layer;
        Map<String, Map.Entry<String, FeatureType>> firstByLayerName = new HashMap<>();
        for (TileDatasetEntry entry : l.getDataset().entries()) {
            String where = "tile layer " + l.getId() + ": entry " + entry.id();
            FeatureType ft = collections.get(entry.collectionId());
            if (ft == null) {
                throw new IllegalArgumentException(where + " uses collection " + entry.collectionId()
                        + " which does not exist");
            }
            if (ft.getGeom() == null) {
                throw new IllegalArgumentException(where + " uses collection " + entry.collectionId()
                        + " which has no geometry");
            }
            Map.Entry<String, FeatureType> first = firstByLayerName.putIfAbsent(entry.layerName(),
                    Map.entry(entry.collectionId(), ft));
            if (first != null && !first.getKey().equals(entry.collectionId())) {
                validateSameSchema(l.getId(), entry.layerName(), first.getKey(), first.getValue(),
                        entry.collectionId(), ft);
            }
        }
    }

    private static void validateSameSchema(String layerId, String layerName, String nameA, FeatureType a,
            String nameB, FeatureType b) {
        Map<String, HakunaPropertyType> propsA = propertyTypes(a);
        Map<String, HakunaPropertyType> propsB = propertyTypes(b);
        Set<String> names = new LinkedHashSet<>(propsA.keySet());
        names.addAll(propsB.keySet());
        for (String name : names) {
            HakunaPropertyType typeA = propsA.get(name);
            HakunaPropertyType typeB = propsB.get(name);
            if (typeA == null || typeB == null) {
                throw new IllegalArgumentException("tile layer " + layerId + ": layerName " + layerName
                        + " collections " + nameA + " and " + nameB + " differ: property " + name
                        + " is missing in " + (typeA == null ? nameA : nameB));
            }
            if (typeA != typeB) {
                throw new IllegalArgumentException("tile layer " + layerId + ": layerName " + layerName
                        + " collections " + nameA + " and " + nameB + " differ: property " + name
                        + " type " + typeA + " vs " + typeB);
            }
        }
    }

    private static Map<String, HakunaPropertyType> propertyTypes(FeatureType ft) {
        Map<String, HakunaPropertyType> types = new LinkedHashMap<>();
        for (HakunaProperty p : ft.getProperties()) {
            types.put(p.getName(), p.getType());
        }
        return types;
    }

    @Override
    public Set<String> getPassthroughParams(VectorTileLayer layer) {
        return ((DatasetVectorTileLayer) layer).getPassthroughParams();
    }

    @Override
    public Optional<Tile> getTile(VectorTileLayer layer, String tileMatrixSetId, String tileMatrix,
            long tileRow, long tileCol, List<FeatureType> collections,
            String mediaType, Map<String, String> requestParams) throws Exception {
        DatasetVectorTileLayer l = (DatasetVectorTileLayer) layer;
        if (!l.supportsTileMatrixSet(tileMatrixSetId)) {
            return Optional.empty();
        }

        Optional<TileMatrixSet> tmsOpt = tms.get(tileMatrixSetId);
        if (tmsOpt.isEmpty()) {
            return Optional.empty();
        }
        TileMatrixSet tileMatrixSet = tmsOpt.get();
        Optional<TileMatrix> tmOpt = tileMatrixSet.getTileMatrix(tileMatrix);
        if (tmOpt.isEmpty()) {
            return Optional.empty();
        }
        TileMatrix tm = tmOpt.get();
        if (!tm.contains(tileRow, tileCol)) {
            return Optional.empty();
        }

        List<FeatureType> cols = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (TileDatasetEntry entry : l.getDataset().entries()) {
            if (!entry.tileMatrixSetId().equals(tileMatrixSetId) || !entry.tileMatrixIds().contains(tileMatrix)) {
                continue;
            }
            collections.stream()
                    .filter(ft -> ft.getName().equals(entry.collectionId()))
                    .findFirst()
                    .ifPresent(ft -> {
                        cols.add(ft);
                        names.add(entry.layerName());
                    });
        }

        String format = l.getMediaTypes().get(0);
        if (cols.isEmpty()) {
            return Optional.of(new BodyTile(tileMatrixSetId, tileMatrix, tileRow, tileCol, format, out -> {}));
        }

        TileContext ctx = VectorTileGeneratorSource.toTileContext(tileMatrixSet, tm, tileRow, tileCol);
        Optional<TileBody> body = l.getGenerator().generate(ctx, cols, names, mediaType, requestParams);
        return body.map(b -> new BodyTile(tileMatrixSetId, tileMatrix, tileRow, tileCol, format, b));
    }
}
