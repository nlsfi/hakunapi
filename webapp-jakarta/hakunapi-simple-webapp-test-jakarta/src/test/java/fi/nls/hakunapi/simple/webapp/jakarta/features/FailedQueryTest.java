package fi.nls.hakunapi.simple.webapp.jakarta.features;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import java.io.File;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

public class FailedQueryTest extends JerseyTest {

    @Override
    protected Application configure() {
        File file = new File(getClass().getClassLoader().getResource("hakuna_failing/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        return new SimpleFeaturesApplication(sc);
    }

    /** One feature is read before the failure, and little enough is written that nothing has been sent */
    @Test
    public void testFailureIsNotACompleteResult() {
        for (String f : new String[] { "json", "html", "csv" }) {
            assertFailure(500, target("/collections/broken/items").queryParam("f", f).request().get());
            assertFailure(504, target("/collections/timeout/items").queryParam("f", f).request().get());
            Response overload = target("/collections/overload/items").queryParam("f", f).request().get();
            assertEquals("5", overload.getHeaderString("Retry-After"));
            assertFailure(503, overload);
        }
        // Queries already for the response headers
        assertFailure(500, target("/collections/broken/items").queryParam("f", "gpkg").request().get());
        assertFailure(500, target("/items").queryParam("collections", "broken").request().get());
        // PostgreSQL's statement_timeout, and a collection whose responses are cached
        assertFailure(504, target("/collections/cached/items").request().get());
        assertFailure(504, target("/collections/timeout/items/2").request().get());
        // It has a version, but there is nothing to keep
        assertNull(target("/collections/broken/items").request().get().getHeaderString("ETag"));

        assertEquals(500, target("/collections/broken/items").request().head().getStatus());
        assertEquals(504, target("/collections/timeout/items").request().head().getStatus());
    }

    @Test
    public void testBlankFilterIsNoFilter() {
        // Would be 400 or 500 if it was parsed, the failure is the one of the query
        assertFailure(504, target("/collections/timeout/items").queryParam("filter", "%0A%0D").request().get());
        assertFailure(504, target("/collections/timeout/items").queryParam("filter", "%20").request().get());
    }

    private static void assertFailure(int status, Response r) {
        assertEquals(status, r.getStatus());
        String body = r.readEntity(String.class);
        assertFalse(body, body.contains("secret"));
        assertFalse(body, body.contains("my_prop"));
    }

}
