package fi.nls.hakunapi.simple.webapp.jakarta.features;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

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
 * Without a formats= setting HTML is not enabled, so a browser's
 * Accept: text/html must get JSON instead of a missing HTML writer error.
 */
public class HtmlDisabledTest extends JerseyTest {

    private static final String BROWSER_ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";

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
    public void testLandingPageServesJsonToBrowser() {
        Response r = target("/").request().header("Accept", BROWSER_ACCEPT).get();

        assertEquals(200, r.getStatus());
        assertTrue(r.getMediaType().toString().startsWith("application/json"));
        assertFalse(r.readEntity(String.class).contains("text/html"));
    }

    @Test
    public void testExplicitHtmlIsRejected() {
        assertEquals(400, target("/").queryParam("f", "html").request().get().getStatus());
    }

    @Test
    public void testConformanceDoesNotClaimHtml() {
        Response r = target("/conformance").request().header("Accept", BROWSER_ACCEPT).get();

        assertEquals(200, r.getStatus());
        assertFalse(r.readEntity(String.class).contains("/conf/html"));
    }
}
