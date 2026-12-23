package fi.nls.hakunapi.tiles.servlet.jakarta;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
    public void publicLayersKeepNameOrderAndDescribeFields() {
        FeatureType road = feature("road_link", "Roads");
        FeatureType place = feature("place", "Places");
        List<PublicLayer> layers = List.of(
                new PublicLayer("roads", road, List.of("6")),
                new PublicLayer("places", place, List.of("6")),
                new PublicLayer("missing", null, List.of("6")));

        TileJSON json = TileJSONBuilder.build("name", "desc", "http://x/tiles/t", tms(), layers, List.of(road, place), null);

        assertEquals(List.of("roads", "places", "missing"), ids(json));
        List<VectorLayerJSON> vl = json.getVector_layers();
        assertEquals("Roads", vl.get(0).getDescription());
        assertEquals(Map.of("name", "String", "pop", "Number"), vl.get(0).getFields());
        assertNull(vl.get(2).getDescription());
        assertEquals(Map.of(), vl.get(2).getFields());
    }

    @Test
    public void zoomsSpanTheTileMatricesOfEachLayer() {
        FeatureType road = feature("road_link", "Roads");
        FeatureType place = feature("place", "Places");
        List<PublicLayer> layers = List.of(
                // 50k and 10k entries under one layer name, listed out of order
                new PublicLayer("roads", road, Set.of("12", "6", "7", "8", "9", "10", "11")),
                new PublicLayer("places", place, List.of("8", "14")));

        TileJSON json = TileJSONBuilder.build("name", "desc", "http://x/tiles/t", tms(), layers, List.of(road, place), null);

        assertEquals(6, json.getMinzoom());
        assertEquals(14, json.getMaxzoom());
        assertEquals(6, json.getVector_layers().get(0).getMinzoom());
        assertEquals(12, json.getVector_layers().get(0).getMaxzoom());
        assertEquals(8, json.getVector_layers().get(1).getMinzoom());
        assertEquals(14, json.getVector_layers().get(1).getMaxzoom());

        TileJSON empty = TileJSONBuilder.build("name", "desc", "http://x/tiles/t", tms(), List.of(), List.of(), null);
        assertEquals(0, empty.getMinzoom());
        assertEquals(24, empty.getMaxzoom());
    }
}
