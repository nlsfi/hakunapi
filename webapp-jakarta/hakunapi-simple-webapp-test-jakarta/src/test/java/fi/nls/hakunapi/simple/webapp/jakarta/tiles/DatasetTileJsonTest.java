package fi.nls.hakunapi.simple.webapp.jakarta.tiles;

import static com.jayway.jsonassert.JsonAssert.with;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;

import java.io.File;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.core.Application;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

/** TileJSON zoom range comes from the dataset entries, not from the whole tile matrix set. */
public class DatasetTileJsonTest extends JerseyTest {

    @Override
    protected Application configure() {
        File file = new File(getClass().getClassLoader().getResource("hakuna_tiles_dataset/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        return new SimpleFeaturesApplication(sc);
    }

    @Test
    public void testZoomsFollowDatasetEntries() {
        String response = target("/tiles/WebMercatorQuad/tilejson.json").request().get(String.class);

        with(response)
                .assertThat("$.minzoom", equalTo(6))
                .assertThat("$.maxzoom", equalTo(14))
                .assertThat("$.vector_layers[?(@.id=='roads')].minzoom", contains(6))
                .assertThat("$.vector_layers[?(@.id=='roads')].maxzoom", contains(12))
                .assertThat("$.vector_layers[?(@.id=='places')].minzoom", contains(8))
                .assertThat("$.vector_layers[?(@.id=='places')].maxzoom", contains(14));
    }
}
