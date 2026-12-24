package fi.nls.hakunapi.simple.webapp.jakarta.features;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

public class ItemsETagTest extends JerseyTest {

    private static final String ITEMS = "/collections/versioned/items";

    @Override
    protected Application configure() {
        File file = new File(getClass().getClassLoader().getResource("hakuna_etag/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        return new SimpleFeaturesApplication(sc);
    }

    @Test
    public void testNotModified() {
        String etag = target(ITEMS).request().get().getHeaderString("ETag");
        assertTrue(etag, etag.startsWith("W/\""));

        for (String ifNoneMatch : new String[] { etag, "\"other\", " + etag }) {
            Response r = target(ITEMS).request().header("If-None-Match", ifNoneMatch).get();
            assertEquals(304, r.getStatus());
            assertEquals(etag, r.getHeaderString("ETag"));
            assertTrue(r.getHeaderString("Content-Crs"), r.getHeaderString("Content-Crs").contains("CRS84"));
            assertFalse(r.hasEntity());
        }
        assertEquals(200, target(ITEMS).request().header("If-None-Match", "W/\"other\"").get().getStatus());
    }

    @Test
    public void testEveryRepresentationHasItsOwn() {
        Set<String> etags = new HashSet<>();
        etags.add(target(ITEMS).request().get().getHeaderString("ETag"));
        etags.add(target(ITEMS).queryParam("limit", 5).request().get().getHeaderString("ETag"));
        etags.add(target(ITEMS).request("text/html").get().getHeaderString("ETag"));
        etags.add(target(ITEMS).request("text/html").acceptLanguage("fi").get().getHeaderString("ETag"));
        assertEquals(4, etags.size());
        assertFalse(etags.contains(null));

        String vary = String.join(",", target(ITEMS).request().get().getStringHeaders().get("Vary"));
        assertTrue(vary, vary.contains("Accept-Encoding") && vary.contains("Accept-Language"));

        assertNull(target("/collections/plain/items").request().get().getHeaderString("ETag"));
    }

}
