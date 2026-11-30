package fi.nls.hakunapi.tiles;

import static org.junit.Assert.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.Test;

public class VectorTileLayerTest {

    @Test
    public void defaultPublicLayersMapsEachCollectionToItself() {
        VectorTileLayer layer = new VectorTileLayer("layer", null, null, null,
                List.of("b", "a", "c"), List.of("WebMercatorQuad"), List.of(), null);

        Map<String, List<String>> publicLayers = layer.getPublicLayers("WebMercatorQuad");

        assertEquals(List.of("b", "a", "c"), List.copyOf(publicLayers.keySet()));
        assertEquals(List.of("b"), publicLayers.get("b"));
        assertEquals(List.of("a"), publicLayers.get("a"));
        assertEquals(List.of("c"), publicLayers.get("c"));
    }

}
