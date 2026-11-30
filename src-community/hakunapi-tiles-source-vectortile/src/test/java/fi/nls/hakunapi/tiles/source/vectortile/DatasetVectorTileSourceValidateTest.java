package fi.nls.hakunapi.tiles.source.vectortile;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.Test;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.tiles.DefaultTileMatrixSetRegistry;
import fi.nls.hakunapi.tiles.VectorTileLayer;

public class DatasetVectorTileSourceValidateTest {
    private static final String TMS = "WebMercatorQuad";

    private static Properties baseProps() {
        Properties p = new Properties();
        p.setProperty("tiles.layers", "roads");
        p.setProperty("tiles.layers.roads.type", "dataset");
        p.setProperty("tiles.layers.roads.vectortile.generator", "layer-recording");
        p.setProperty("tiles.datasets", "roads");
        p.setProperty("tiles.datasets.roads.entries", "roads_road,places");
        p.setProperty("tiles.datasets.roads.roads_road.tileMatrixSet", TMS);
        p.setProperty("tiles.datasets.roads.roads_road.tileMatrix", "0");
        p.setProperty("tiles.datasets.roads.roads_road.collection", "road_link");
        p.setProperty("tiles.datasets.roads.roads_road.layerName", "road_link");
        p.setProperty("tiles.datasets.roads.places.tileMatrixSet", TMS);
        p.setProperty("tiles.datasets.roads.places.tileMatrix", "0");
        p.setProperty("tiles.datasets.roads.places.collection", "place");
        p.setProperty("tiles.datasets.roads.places.layerName", "place_name");
        return p;
    }

    private static VectorTileLayer parse(Properties p) throws Exception {
        HakunaConfigParser cfg = new HakunaConfigParser(p);
        return new DatasetVectorTileSource().parse(cfg, null, new DefaultTileMatrixSetRegistry(), "roads");
    }

    private static HakunaProperty prop(String name, HakunaPropertyType type) {
        return (HakunaProperty) Proxy.newProxyInstance(HakunaProperty.class.getClassLoader(),
                new Class<?>[] { HakunaProperty.class }, (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "getType" -> type;
                    default -> null;
                });
    }

    private static FeatureType feature(String name, boolean geom, HakunaProperty... props) {
        return (FeatureType) Proxy.newProxyInstance(FeatureType.class.getClassLoader(),
                new Class<?>[] { FeatureType.class }, (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "getGeom" -> geom ? new HakunaPropertyGeometry("geometry", "table", null, false, null,
                            new int[] { 3067 }, 3067, 2, (a, b, c) -> {}) : null;
                    case "getProperties" -> List.of(props);
                    default -> null;
                });
    }

    private static Map<String, FeatureType> collections(FeatureType... fts) {
        Map<String, FeatureType> map = new java.util.LinkedHashMap<>();
        for (FeatureType ft : fts) {
            map.put(ft.getName(), ft);
        }
        return map;
    }

    private static FeatureType road() {
        return feature("road_link", true, prop("name", HakunaPropertyType.STRING));
    }

    private static FeatureType place() {
        return feature("place", true, prop("name", HakunaPropertyType.STRING));
    }

    private static void validate(Properties p, Map<String, FeatureType> collections) throws Exception {
        try (DatasetVectorTileSource source = new DatasetVectorTileSource()) {
            VectorTileLayer layer = parse(p);
            source.validate(layer, collections);
        }
    }

    private static Properties sameLayerName() {
        Properties p = baseProps();
        p.setProperty("tiles.datasets.roads.places.layerName", "road_link");
        p.setProperty("tiles.datasets.roads.places.tileMatrix", "1");
        return p;
    }

    @Test
    public void missingCollectionFails() throws Exception {
        Map<String, FeatureType> cols = collections(road());

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> validate(baseProps(), cols));

        assertTrue(e.getMessage(), e.getMessage().contains("roads"));
        assertTrue(e.getMessage(), e.getMessage().contains("places"));
        assertTrue(e.getMessage(), e.getMessage().contains("place"));
    }

    @Test
    public void collectionWithoutGeometryFails() throws Exception {
        Map<String, FeatureType> cols = collections(road(), feature("place", false));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> validate(baseProps(), cols));

        assertTrue(e.getMessage(), e.getMessage().contains("place"));
        assertTrue(e.getMessage(), e.getMessage().contains("geometry"));
    }

    @Test
    public void extraPropertyInSharedLayerNameFails() throws Exception {
        FeatureType withExtra = feature("place", true, prop("name", HakunaPropertyType.STRING),
                prop("population", HakunaPropertyType.INT));
        Map<String, FeatureType> cols = collections(road(), withExtra);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> validate(sameLayerName(), cols));

        assertTrue(e.getMessage(), e.getMessage().contains("road_link"));
        assertTrue(e.getMessage(), e.getMessage().contains("place"));
        assertTrue(e.getMessage(), e.getMessage().contains("population"));
    }

    @Test
    public void propertyTypeMismatchInSharedLayerNameFails() throws Exception {
        FeatureType intName = feature("place", true, prop("name", HakunaPropertyType.INT));
        Map<String, FeatureType> cols = collections(road(), intName);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> validate(sameLayerName(), cols));

        assertTrue(e.getMessage(), e.getMessage().contains("name"));
        assertTrue(e.getMessage(), e.getMessage().contains("road_link"));
        assertTrue(e.getMessage(), e.getMessage().contains("place"));
    }

    @Test
    public void identicalSchemaInSharedLayerNameOk() throws Exception {
        Map<String, FeatureType> cols = collections(road(), place());

        validate(sameLayerName(), cols);
    }

    @Test
    public void differentLayerNamesMayDiffer() throws Exception {
        FeatureType withExtra = feature("place", true, prop("name", HakunaPropertyType.STRING),
                prop("population", HakunaPropertyType.INT));
        Map<String, FeatureType> cols = collections(road(), withExtra);

        validate(baseProps(), cols);
    }
}
