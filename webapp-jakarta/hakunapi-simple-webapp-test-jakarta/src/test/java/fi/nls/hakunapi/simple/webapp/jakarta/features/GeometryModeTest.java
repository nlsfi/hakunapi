package fi.nls.hakunapi.simple.webapp.jakarta.features;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.List;
import java.util.Map;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Application;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import com.jayway.jsonpath.JsonPath;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

public class GeometryModeTest extends JerseyTest {

    private static final String EPSG = "http://www.opengis.net/def/crs/EPSG/0/";

    @Override
    protected Application configure() {
        File file = new File(getClass().getClassLoader().getResource("hakuna_geometry_mode/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        return new SimpleFeaturesApplication(sc);
    }

    @Test
    public void testBbox() {
        List<Map<String, Object>> features = JsonPath.read(get(items("bbox").queryParam("crs", EPSG + 3067)), "$.features");
        assertEquals(3, features.size());
        assertBbox(features.get(0), 300000, 6700000, 300600, 6700600);
        assertBbox(features.get(1), 400000, 6800000, 400000, 6800000);
        assertFalse(features.get(2).containsKey("bbox"));
        for (Map<String, Object> feature : features) {
            assertTrue(feature.containsKey("geometry"));
            assertNull(feature.get("geometry"));
        }

        // The bounds of the transformed geometry, in the order of its axes, rounded as its coordinates
        String crs = EPSG + 4326;
        List<List<Double>> points = JsonPath.read(get(items("full").queryParam("crs", crs)), "$.features[0].geometry.coordinates[*][*][*]");
        double[] expected = {
                points.stream().mapToDouble(p -> p.get(0)).min().getAsDouble(),
                points.stream().mapToDouble(p -> p.get(1)).min().getAsDouble(),
                points.stream().mapToDouble(p -> p.get(0)).max().getAsDouble(),
                points.stream().mapToDouble(p -> p.get(1)).max().getAsDouble()
        };
        assertBbox(JsonPath.read(get(items("bbox").queryParam("crs", crs)), "$.features[0]"), expected);
        assertBbox(JsonPath.read(get(target("/collections/areas/items/1").queryParam("geometry-mode", "bbox")
                .queryParam("crs", crs)), "$"), expected);
        assertTrue(expected[0] > 60 && expected[1] < 30);
    }

    @Test
    public void testNone() {
        String response = get(items("none").queryParam("limit", 1));
        Map<String, Object> feature = JsonPath.read(response, "$.features[0]");
        assertTrue(feature.containsKey("geometry"));
        assertNull(feature.get("geometry"));
        assertFalse(feature.containsKey("bbox"));
        assertEquals("11", JsonPath.read(response, "$.features[0].properties.my_prop").toString());

        List<String> next = JsonPath.read(response, "$.links[?(@.rel == 'next')].href");
        assertTrue(next.get(0), next.get(0).contains("geometry-mode=none"));

        // Not read, but still filtered by
        List<Object> ids = JsonPath.read(get(items("none").queryParam("bbox", "25,61,26,62")), "$.features[*].id");
        assertEquals(1, ids.size());
        assertEquals("2", ids.get(0).toString());

        feature = JsonPath.read(get(target("/collections/areas/items/2").queryParam("geometry-mode", "none")), "$");
        assertNull(feature.get("geometry"));
    }

    @Test
    public void testOtherwise() {
        String full = get(items("full").queryParam("limit", 1));
        assertEquals("MultiPolygon", JsonPath.read(full, "$.features[0].geometry.type"));
        assertEquals(400, items("some").request().get().getStatus());
        String html = get(items("none").queryParam("f", "html"));
        assertTrue(html.contains("MultiPolygon"));

        String api = target("/api").request("application/vnd.oai.openapi+json;version=3.0").get(String.class);
        for (String path : new String[] { "/collections/areas/items", "/collections/areas/items/{featureId}" }) {
            List<Object> params = JsonPath.read(api, "$.paths['" + path + "'].get.parameters[*]");
            assertTrue(params.toString(), params.toString().contains("geometry-mode"));
        }
    }

    private WebTarget items(String mode) {
        return target("/collections/areas/items").queryParam("geometry-mode", mode);
    }

    private static String get(WebTarget t) {
        return t.request().get(String.class);
    }

    private static void assertBbox(Map<String, Object> feature, double... expected) {
        List<?> bbox = (List<?>) feature.get("bbox");
        assertEquals(4, bbox.size());
        for (int i = 0; i < 4; i++) {
            assertEquals(expected[i], ((Number) bbox.get(i)).doubleValue(), 1e-9);
        }
    }

}
