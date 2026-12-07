package fi.nls.hakunapi.simple.webapp.jakarta.tiles;

import static com.jayway.jsonassert.JsonAssert.with;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.io.File;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.core.Application;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import fi.nls.hakunapi.core.ConformanceClass;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

/** hakuna.features=false: the collections back the tiles but the service publishes no Features API. */
public class FeaturesDisabledTest extends JerseyTest {

    @Override
    protected Application configure() {
        File file = new File(getClass().getClassLoader().getResource("hakuna_features_off/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        return new SimpleFeaturesApplication(sc);
    }

    @Test
    public void testConformanceHasNoFeatures() {
        String response = target("/conformance").request().get(String.class);

        with(response)
                .assertThat("$.conformsTo", hasItem(equalTo(ConformanceClass.TILES_CORE.uri)))
                .assertThat("$.conformsTo", not(hasItem(equalTo(ConformanceClass.Core.uri))))
                .assertThat("$.conformsTo", not(hasItem(equalTo(ConformanceClass.CQL2_TEXT.uri))));
    }

    @Test
    public void testApiHasNoItemsPath() {
        assertFalse(target("/api").request().get(String.class).contains("/items"));
    }

    @Test
    public void testItemsNotServedButTilesAre() {
        assertEquals(404, target("/collections/geom_collection/items").request().get().getStatus());
        assertEquals(200, target("/collections/geom_collection/tiles/WebMercatorQuad/0/0/0").request().get().getStatus());
    }

    @Test
    public void testTileJsonHasAttributeFields() {
        String response = target("/tiles/WebMercatorQuad/tilejson.json").request().get(String.class);

        with(response).assertThat("$.vector_layers[?(@.id=='geom_collection')].fields.my_prop", hasItem(notNullValue()));
    }
}
