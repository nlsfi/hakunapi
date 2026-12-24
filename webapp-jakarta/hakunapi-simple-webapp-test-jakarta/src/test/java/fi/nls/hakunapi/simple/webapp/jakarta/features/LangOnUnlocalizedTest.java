package fi.nls.hakunapi.simple.webapp.jakarta.features;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.io.File;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

/**
 * The metadata resources take lang from everyone, so the items do too: a client can ask every page
 * in its own language without knowing whether the service is localized.
 *
 * hakuna_schema declares schema= but no locale=, so it is unlocalized.
 */
public class LangOnUnlocalizedTest extends JerseyTest {

    @Override
    protected Application configure() {
        ClassLoader classLoader = getClass().getClassLoader();
        File file = new File(classLoader.getResource("hakuna_schema/hakuna.properties").getFile());

        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        final HakunaTestServletContext sc = new HakunaTestServletContext();
        final ServletContextEvent sce = new ServletContextEvent(sc);
        new HakunaContextListener().contextInitialized(sce);

        return new SimpleFeaturesApplication(sc);
    }

    @Test
    public void testLangIsAcceptedAndHasNoEffect() {
        for (String path : new String[] { "/collections/fence/items", "/collections/fence/items/1" }) {
            Response r = target(path).queryParam("lang", "fi").request().get();

            assertEquals(200, r.getStatus());
            // Not in the links either
            assertFalse(r.readEntity(String.class).contains("lang=fi"));
        }
    }

    @Test
    public void testOtherUnknownParametersAreStillRejected() {
        assertEquals(400, target("/collections/fence/items").queryParam("language", "fi").request().get().getStatus());
    }

    @Test
    public void testItemsStillWorkWithoutLang() {
        Response r = target("/collections/fence/items").request().get();

        assertEquals(200, r.getStatus());
    }
}
