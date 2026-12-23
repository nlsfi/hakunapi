package fi.nls.hakunapi.simple.webapp.jakarta.features;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.List;
import java.util.Map;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.After;
import org.junit.Test;

import com.jayway.jsonpath.JsonPath;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;
import fi.nls.hakunapi.simple.webapp.jakarta.TestApiExtensionFactory.TestPathOperation;

/**
 * Parameters of a collection that is gone from the service are not in the next document.
 *
 * The OpenAPI generator is one singleton for the whole service, so whatever it
 * collected for an earlier document must not survive into the next one.
 */
public class OpenApiRemovedCollectionTest extends JerseyTest {

    @Override
    protected Application configure() {
        File file = new File(getClass().getClassLoader().getResource("hakuna_api_extension/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        return new SimpleFeaturesApplication(sc);
    }

    @After
    public void resetPaths() {
        TestPathOperation.paths = List.of();
    }

    private Map<String, Object> componentParameters() {
        Response r = target("/api").request("application/vnd.oai.openapi+json;version=3.0").get();
        String body = r.readEntity(String.class);
        assertEquals(body, 200, r.getStatus());
        return JsonPath.read(body, "$.components.parameters");
    }

    @Test
    public void testParameterOfRemovedCollectionLeavesTheNextDocument() {
        TestPathOperation.paths = List.of("/test-ext/a/items", "/test-ext/b/items");
        Map<String, Object> before = componentParameters();
        assertTrue(before.toString(), before.containsKey("test-ext-a"));
        assertTrue(before.toString(), before.containsKey("test-ext-b"));

        TestPathOperation.paths = List.of("/test-ext/b/items");
        Map<String, Object> after = componentParameters();
        assertFalse(after.toString(), after.containsKey("test-ext-a"));
        assertTrue(after.toString(), after.containsKey("test-ext-b"));
    }

}
