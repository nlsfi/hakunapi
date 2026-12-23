package fi.nls.hakunapi.simple.webapp.jakarta.features;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.io.File;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.core.Application;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

public class AttributionUnsetTest extends JerseyTest {

    @Override
    protected Application configure() {
        File file = new File(getClass().getClassLoader().getResource("tiles-toggle/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        return new SimpleFeaturesApplication(sc);
    }

    @Test
    public void testNoAttributionOrKeywordsMemberWhenNotSet() {
        String tiles = "/collections/geom_collection/tiles";
        for (String path : new String[] { "/", "/collections", "/collections/geom_collection", tiles,
                tiles + "/WebMercatorQuad", tiles + "/WebMercatorQuad/tilejson.json" }) {
            String body = target(path).request("application/json").get(String.class);
            assertFalse(body, body.contains("attribution"));
            assertFalse(body, body.contains("keywords"));
        }
        // Without languages there is nothing to negotiate, so the header is not even parsed
        assertEquals(200, target(tiles).request("application/json").header("Accept-Language", "en_US").get().getStatus());
    }
}
