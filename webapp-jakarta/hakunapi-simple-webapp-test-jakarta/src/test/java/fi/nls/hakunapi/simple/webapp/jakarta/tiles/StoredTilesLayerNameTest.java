package fi.nls.hakunapi.simple.webapp.jakarta.tiles;

import static com.jayway.jsonassert.JsonAssert.with;
import static org.hamcrest.Matchers.contains;

import java.io.File;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.core.Application;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;
import fi.nls.hakunapi.tiles.source.pmtiles.Compression;
import fi.nls.hakunapi.tiles.source.pmtiles.PMTilesWriter;

/** Stored tiles keep their own layer name, so the metadata must advertise that and not the collection id. */
public class StoredTilesLayerNameTest extends JerseyTest {

    @Override
    protected Application configure() {
        File file = new File(getClass().getClassLoader().getResource("hakuna_tiles_pmtiles/hakuna.properties").getFile());
        File archive = new File(file.getParentFile(), "data.pmtiles");
        try (PMTilesWriter writer = new PMTilesWriter(archive.toPath(), Compression.NONE, (byte) 1)) {
            writer.add(0, 0, 0, new byte[] { 0 });
            writer.finish("{\"vector_layers\":[{\"id\":\"data\"}]}", new int[4], new int[2], 0);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        return new SimpleFeaturesApplication(sc);
    }

    @Test
    public void metadataDocumentsUseTheLayerNameOfTheArchive() {
        with(target("/collections/tiet/tiles/WebMercatorQuad/tilejson.json").request().get(String.class))
                .assertThat("$.vector_layers[*].id", contains("data"));
        with(target("/tiles/WebMercatorQuad/tilejson.json").request().get(String.class))
                .assertThat("$.vector_layers[*].id", contains("data"));
        with(target("/tiles/WebMercatorQuad").request().get(String.class))
                .assertThat("$.layers[*].id", contains("data"));
    }
}
