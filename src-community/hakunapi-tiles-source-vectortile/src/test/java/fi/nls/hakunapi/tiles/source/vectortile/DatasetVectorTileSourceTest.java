package fi.nls.hakunapi.tiles.source.vectortile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

import org.junit.Test;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.tiles.DefaultTileMatrixSetRegistry;
import fi.nls.hakunapi.tiles.Tile;
import fi.nls.hakunapi.tiles.TileMatrixSet;
import fi.nls.hakunapi.tiles.VectorTileLayer;

public class DatasetVectorTileSourceTest {
    private static final String TMS = "WebMercatorQuad";
    private static final String MVT = "application/vnd.mapbox-vector-tile";

    private static Properties baseProps() {
        Properties p = new Properties();
        p.setProperty("tiles.layers", "roads");
        p.setProperty("tiles.layers.roads.type", "dataset");
        p.setProperty("tiles.layers.roads.vectortile.generator", "layer-recording");
        p.setProperty("tiles.datasets", "roads");
        p.setProperty("tiles.datasets.roads.entries", "roads_road,places");
        p.setProperty("tiles.datasets.roads.roads_road.tileMatrixSet", TMS);
        p.setProperty("tiles.datasets.roads.roads_road.tileMatrix", "0,1");
        p.setProperty("tiles.datasets.roads.roads_road.collection", "road_link");
        p.setProperty("tiles.datasets.roads.roads_road.layerName", "road_link");
        p.setProperty("tiles.datasets.roads.places.tileMatrixSet", TMS);
        p.setProperty("tiles.datasets.roads.places.tileMatrix", "0");
        p.setProperty("tiles.datasets.roads.places.collection", "place");
        p.setProperty("tiles.datasets.roads.places.layerName", "place_name");
        return p;
    }

    private static VectorTileLayer parse(DatasetVectorTileSource source, Properties p) throws Exception {
        HakunaConfigParser cfg = new HakunaConfigParser(p);
        return source.parse(cfg, null, new DefaultTileMatrixSetRegistry(), "roads");
    }

    private static FeatureType feature(String name) {
        return (FeatureType) Proxy.newProxyInstance(FeatureType.class.getClassLoader(),
                new Class<?>[] { FeatureType.class }, (proxy, method, args) ->
                        method.getName().equals("getName") ? name : null);
    }

    private static Optional<Tile> tile(DatasetVectorTileSource source, VectorTileLayer layer, String matrix,
            long row, long col, FeatureType... collections) throws Exception {
        return source.getTile(layer, TMS, matrix, row, col, List.of(collections), MVT, Map.of());
    }

    @Test
    public void parsesDatasetLayer() throws Exception {
        try (DatasetVectorTileSource source = new DatasetVectorTileSource()) {
            VectorTileLayer layer = parse(source, baseProps());

            assertEquals(List.of("road_link", "place"), layer.getCollectionIds());
            assertEquals(List.of(TMS), layer.getTileMatrixSetIds());
            assertEquals(List.of(MVT), layer.getMediaTypes());
            assertFalse(layer.isCollectionTileset());
        }
    }

    @Test
    public void routesEntriesByTileMatrixSetAndMatrix() throws Exception {
        try (DatasetVectorTileSource source = new DatasetVectorTileSource()) {
            VectorTileLayer layer = parse(source, baseProps());
            FeatureType road = feature("road_link");
            FeatureType place = feature("place");

            int before = LayerNameRecordingGenerator.calls;
            Optional<Tile> both = tile(source, layer, "0", 0, 0, road, place);
            assertTrue(both.isPresent());
            assertEquals(before + 1, LayerNameRecordingGenerator.calls);
            assertEquals(List.of("road_link", "place_name"), LayerNameRecordingGenerator.lastLayerNames);
            assertEquals(List.of(road, place), LayerNameRecordingGenerator.lastCollections);
            assertEquals(MVT, both.get().getMediaType());

            tile(source, layer, "1", 0, 1, road, place);
            assertEquals(before + 2, LayerNameRecordingGenerator.calls);
            assertEquals(List.of("road_link"), LayerNameRecordingGenerator.lastLayerNames);
            assertEquals(List.of(road), LayerNameRecordingGenerator.lastCollections);
        }
    }

    @Test
    public void rendersWholeDatasetWithoutPassedCollectionsOnceBound() throws Exception {
        try (DatasetVectorTileSource source = new DatasetVectorTileSource()) {
            FeatureType road = feature("road_link");
            FeatureType place = feature("place");
            VectorTileLayer layer = source.parse(new HakunaConfigParser(baseProps()), null,
                    new DefaultTileMatrixSetRegistry(), Map.of("road_link", road, "place", place), "roads");

            assertFalse(source.needsCollections(layer));
            tile(source, layer, "0", 0, 0);
            assertEquals(List.of("road_link", "place_name"), LayerNameRecordingGenerator.lastLayerNames);
            assertEquals(List.of(road, place), LayerNameRecordingGenerator.lastCollections);

            tile(source, layer, "1", 0, 1);
            assertEquals(List.of("road_link"), LayerNameRecordingGenerator.lastLayerNames);
        }
    }

    @Test
    public void skipsEntriesWhoseCollectionIsNotPassed() throws Exception {
        try (DatasetVectorTileSource source = new DatasetVectorTileSource()) {
            VectorTileLayer layer = parse(source, baseProps());

            tile(source, layer, "0", 0, 0, feature("road_link"));
            assertEquals(List.of("road_link"), LayerNameRecordingGenerator.lastLayerNames);
        }
    }

    @Test
    public void emptyTileWhenNoEntryMatches() throws Exception {
        try (DatasetVectorTileSource source = new DatasetVectorTileSource()) {
            VectorTileLayer layer = parse(source, baseProps());

            int before = LayerNameRecordingGenerator.calls;
            Optional<Tile> tile = tile(source, layer, "2", 0, 0, feature("road_link"));
            assertTrue(tile.isPresent());
            assertEquals(MVT, tile.get().getMediaType());
            assertEquals(before, LayerNameRecordingGenerator.calls);
        }
    }

    @Test
    public void emptyOptionalForOutOfRangeTile() throws Exception {
        try (DatasetVectorTileSource source = new DatasetVectorTileSource()) {
            VectorTileLayer layer = parse(source, baseProps());

            int before = LayerNameRecordingGenerator.calls;
            assertFalse(tile(source, layer, "1", 2, 0, feature("road_link")).isPresent());
            assertFalse(tile(source, layer, "1", 0, -1, feature("road_link")).isPresent());
            assertEquals(before, LayerNameRecordingGenerator.calls);
        }
    }

    @Test
    public void emptyOptionalForUnsupportedTileMatrixSet() throws Exception {
        try (DatasetVectorTileSource source = new DatasetVectorTileSource()) {
            VectorTileLayer layer = parse(source, baseProps());

            int before = LayerNameRecordingGenerator.calls;
            assertFalse(source.getTile(layer, "WorldCRS84Quad", "0", 0, 0,
                    List.of(feature("road_link")), MVT, Map.of()).isPresent());
            assertEquals(before, LayerNameRecordingGenerator.calls);
        }
    }

    @Test
    public void groupsCollectionsSharingLayerNameUnderPublicLayer() throws Exception {
        Properties p = baseProps();
        p.setProperty("tiles.datasets.roads.entries", "roads_a,roads_b");
        p.setProperty("tiles.datasets.roads.roads_a.tileMatrixSet", TMS);
        p.setProperty("tiles.datasets.roads.roads_a.tileMatrix", "0");
        p.setProperty("tiles.datasets.roads.roads_a.collection", "road_link_a");
        p.setProperty("tiles.datasets.roads.roads_a.layerName", "road_link");
        p.setProperty("tiles.datasets.roads.roads_b.tileMatrixSet", TMS);
        p.setProperty("tiles.datasets.roads.roads_b.tileMatrix", "1");
        p.setProperty("tiles.datasets.roads.roads_b.collection", "road_link_b");
        p.setProperty("tiles.datasets.roads.roads_b.layerName", "road_link");
        try (DatasetVectorTileSource source = new DatasetVectorTileSource()) {
            VectorTileLayer layer = parse(source, p);

            assertEquals(Map.of("road_link", List.of("road_link_a", "road_link_b")),
                    layer.getPublicLayers(TMS));
        }
    }

    @Test
    public void tileMatrixIdsAreThoseOfTheEntriesOfPublicLayer() throws Exception {
        try (DatasetVectorTileSource source = new DatasetVectorTileSource()) {
            VectorTileLayer layer = parse(source, baseProps());
            TileMatrixSet wmq = new DefaultTileMatrixSetRegistry().get(TMS).orElseThrow();

            assertEquals(List.of("0", "1"), layer.getTileMatrixIds(wmq, "road_link"));
            assertEquals(List.of("0"), layer.getTileMatrixIds(wmq, "place_name"));
            assertEquals(List.of(), layer.getTileMatrixIds(wmq, "road_link_a"));
        }
    }

    @Test
    public void parseFailsWhenLayerTileMatrixSetsExcludesEntryTileMatrixSet() {
        Properties p = baseProps();
        p.setProperty("tiles.layers.roads.tileMatrixSets", "WorldCRS84Quad");
        assertThrows(IllegalArgumentException.class, () -> {
            try (DatasetVectorTileSource source = new DatasetVectorTileSource()) {
                parse(source, p);
            }
        });
    }
}
