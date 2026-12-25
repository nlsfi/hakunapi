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

import com.jayway.jsonpath.JsonPath;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

/**
 * What a template directory of formats.html.dir gets: the service on the items pages, and errors as
 * pages when it has an error.ftl. HtmlBackgroundMapTest covers a service without one.
 */
public class CustomTemplatesTest extends JerseyTest {

    private static final String BROWSER = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";
    private static final String ITEMS = "/collections/fence/items";

    @Override
    protected Application configure() {
        File file = new File(getClass().getClassLoader().getResource("hakuna_html_templates/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        return new SimpleFeaturesApplication(sc);
    }

    @Test
    public void testServiceOnItemsPages() {
        String expected = "fi Omat pohjat Service credit https://localhost/hakuna https://localhost/hakuna/";
        assertEquals(expected, page(ITEMS, "lang", "fi", 200));
        assertEquals(expected, page(ITEMS + "/1", "lang", "fi", 200));
        Response r = target("/items").queryParam("collections", "fence").queryParam("lang", "fi").request(BROWSER).get();
        assertEquals(200, r.getStatus());
        assertEquals(expected, r.readEntity(String.class).trim());
    }

    @Test
    public void testPrevLink() {
        String items = "https://localhost/hakuna" + ITEMS;
        assertFalse(page(ITEMS, "limit", "2", 200).contains("offset="));
        // Escaped by the template
        assertEquals(items + "?offset=2&amp;lang=en", prev(4));
        // Never before the first feature
        assertEquals(items + "?offset=0&amp;lang=en", prev(1));
    }

    @Test
    public void testErrorPages() {
        String page = page(ITEMS, "limit", "<b>", 400);
        assertTrue(page, page.startsWith("<html lang=\"en\">400 Invalid value for &#39;limit&#39;"));
        assertEquals("<html lang=\"fi\">404 Feature not found Omat pohjat https://localhost/hakuna",
                page(ITEMS + "/99", "lang", "fi", 404));
        page = page("/collections/nope/items", "lang", "fi", 404);
        assertTrue(page, page.contains("404 Unknown collection"));
        // No such resource: from an exception mapper. A bad f: before a resource is matched
        page = page("/nope", "lang", "fi", 404);
        assertTrue(page, page.startsWith("<html lang=\"fi\">404 "));
        page = page(ITEMS, "f", "<b>", 400);
        assertTrue(page, page.contains("400 Invalid value for param"));
        // An exception without a message: a cursor for a collection paged by offset
        page = page(ITEMS, "next", "MTA6", 500);
        assertTrue(page, page.contains("500 Unexpected error occured"));
        // The header is the error, so there is no language to render a page in
        Response r = target(ITEMS + "/99").request(BROWSER).header("Accept-Language", "!!;q=z").get();
        assertEquals("application/json", r.getMediaType().toString());
    }

    @Test
    public void testErrorsStayJsonForOthers() {
        for (String accept : new String[] { "application/geo+json", "*/*", "application/geo+json,text/html;q=0.5" }) {
            assertJson(target(ITEMS + "/99").request(accept).get());
        }
        assertJson(target(ITEMS + "/99").queryParam("f", "json").request(BROWSER).get());

        Response r = target(ITEMS + "/99").queryParam("f", "html").request("*/*").get();
        assertEquals("text/html", r.getMediaType().toString());
    }

    private static void assertJson(Response r) {
        assertEquals(404, r.getStatus());
        assertEquals("application/json", r.getMediaType().toString());
        assertEquals("404", JsonPath.read(r.readEntity(String.class), "$.code"));
    }

    private String prev(int offset) {
        String page = page(ITEMS, "offset", Integer.toString(offset), 200);
        return page.substring(page.lastIndexOf(' ') + 1);
    }

    private String page(String path, String param, String value, int status) {
        Response r = target(path).queryParam(param, value).request(BROWSER).get();
        assertEquals(status, r.getStatus());
        assertEquals("text/html", r.getMediaType().toString());
        return r.readEntity(String.class).trim();
    }

}
