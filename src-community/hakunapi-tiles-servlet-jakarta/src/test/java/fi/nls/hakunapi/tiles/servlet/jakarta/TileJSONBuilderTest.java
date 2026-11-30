package fi.nls.hakunapi.tiles.servlet.jakarta;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.tiles.DefaultTileMatrixSetRegistry;
import fi.nls.hakunapi.tiles.TileMatrixSet;
import fi.nls.hakunapi.tiles.schemas.TileJSON;
import fi.nls.hakunapi.tiles.schemas.VectorLayerJSON;

public class TileJSONBuilderTest {

    private static HakunaProperty prop(String name, HakunaPropertyType type) {
        return (HakunaProperty) Proxy.newProxyInstance(HakunaProperty.class.getClassLoader(),
                new Class<?>[] { HakunaProperty.class }, (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "getType" -> type;
                    default -> null;
                });
    }

    private static FeatureType feature(String name, String description) {
        List<HakunaProperty> props = List.of(prop("name", HakunaPropertyType.STRING),
                prop("pop", HakunaPropertyType.INT));
        return (FeatureType) Proxy.newProxyInstance(FeatureType.class.getClassLoader(),
                new Class<?>[] { FeatureType.class }, (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "getDescription" -> description;
                    case "getProperties" -> props;
                    default -> null;
                });
    }

    private static TileMatrixSet tms() {
        return new DefaultTileMatrixSetRegistry().get(DefaultTileMatrixSetRegistry.WEB_MERCATOR_QUAD).orElseThrow();
    }

    private static List<String> ids(TileJSON json) {
        return json.getVector_layers().stream().map(VectorLayerJSON::getId).toList();
    }

    @Test
    public void publicLayerOverloadUsesPublicNamesInOrder() {
        FeatureType road = feature("road_link", "Roads");
        FeatureType place = feature("place", "Places");
        Map<String, FeatureType> layers = new LinkedHashMap<>();
        layers.put("roads", road);
        layers.put("places", place);
        layers.put("missing", null);

        TileJSON json = TileJSONBuilder.build("name", "desc", "http://x/tiles/t", tms(), layers, List.of(road, place));

        assertEquals(List.of("roads", "places", "missing"), ids(json));
        List<VectorLayerJSON> vl = json.getVector_layers();
        assertEquals("Roads", vl.get(0).getDescription());
        assertEquals(Map.of("name", "String", "pop", "Number"), vl.get(0).getFields());
        assertNull(vl.get(2).getDescription());
        assertEquals(Map.of(), vl.get(2).getFields());
    }

    @Test
    public void collectionOverloadKeepsCollectionNamesAsLayerIds() {
        FeatureType road = feature("road_link", "Roads");
        FeatureType place = feature("place", "Places");

        TileJSON json = TileJSONBuilder.build("name", "desc", "http://x/tiles/t", tms(), List.of(place, road));

        assertEquals(List.of("place", "road_link"), ids(json));
        assertEquals("Places", json.getVector_layers().get(0).getDescription());
        assertEquals(Map.of("name", "String", "pop", "Number"), json.getVector_layers().get(1).getFields());
    }

    @Test
    public void publicLayerOverloadMatchesCollectionOverloadForIdentityNames() {
        FeatureType road = feature("road_link", "Roads");
        FeatureType place = feature("place", "Places");
        Map<String, FeatureType> layers = new LinkedHashMap<>();
        layers.put("place", place);
        layers.put("road_link", road);

        TileJSON byPublic = TileJSONBuilder.build("name", "desc", "http://x/tiles/t", tms(), layers, List.of(place, road));
        TileJSON byCollection = TileJSONBuilder.build("name", "desc", "http://x/tiles/t", tms(), List.of(place, road));

        assertEquals(ids(byCollection), ids(byPublic));
        assertEquals(byCollection.getMinzoom(), byPublic.getMinzoom());
        assertEquals(byCollection.getMaxzoom(), byPublic.getMaxzoom());
        assertEquals(byCollection.getVector_layers().get(1).getFields(), byPublic.getVector_layers().get(1).getFields());
    }
}
