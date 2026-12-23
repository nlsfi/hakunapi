package fi.nls.hakunapi.simple.webapp.jakarta.features;

import static com.jayway.jsonassert.JsonAssert.with;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.List;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.core.Application;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

public class AttributionTest extends JerseyTest {

    private static final String SERVICE = "<a href=\"https://example.org\">Service credit</a>";

    @Override
    protected Application configure() {
        File file = new File(getClass().getClassLoader().getResource("hakuna_attribution/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        return new SimpleFeaturesApplication(sc);
    }

    @Test
    public void testAttributionInTheNegotiatedLanguage() {
        assertLanguage("en", SERVICE, "Collection credit");
        assertLanguage("fi", "Palvelun lähde", "Kokoelman lähde");

        String html = get("/", "en", "text/html");
        assertTrue(html, html.contains("&lt;a href=&quot;https://example.org&quot;&gt;Service credit"));
        html = get("/collections/credited", "fi", "text/html");
        assertTrue(html, html.contains("Kokoelman lähde"));
    }

    @Test
    public void testKeywordsInTheNegotiatedLanguage() {
        // The catalog translates the collection only, the service falls back to the base config
        for (String lang : new String[] { "en", "fi" }) {
            List<String> collection = "en".equals(lang) ? List.of("roads", "streets") : List.of("tiet", "kadut");
            with(get("/", lang, "application/json")).assertThat("$.keywords", equalTo(List.of("<b>maps</b>", "open data")));
            with(get("/collections/credited", lang, "application/json")).assertThat("$.keywords", equalTo(collection));
            with(get("/collections", lang, "application/json")).assertThat("$.collections[0].keywords", equalTo(collection));
        }
        assertFalse(get("/collections/plain", "en", "application/json").contains("keywords"));

        String html = get("/", "en", "text/html");
        assertTrue(html, html.contains("&lt;b&gt;maps&lt;/b&gt;, open data"));
        html = get("/collections/credited", "fi", "text/html");
        assertTrue(html, html.contains("tiet, kadut"));
    }

    private void assertLanguage(String lang, String service, String collection) {
        assertAttribution("/", lang, "$.attribution", service);
        assertAttribution("/collections/credited", lang, "$.attribution", collection);
        assertAttribution("/collections", lang, "$.collections[0].attribution", collection);

        assertAttribution("/tiles", lang, "$.attribution", service);
        assertAttribution("/tiles", lang, "$.tilesets[0].attribution", service);
        assertAttribution("/tiles/WebMercatorQuad", lang, "$.attribution", service);
        assertAttribution("/tiles/WebMercatorQuad/tilejson.json", lang, "$.attribution", service);

        String tiles = "/collections/credited/tiles";
        assertAttribution(tiles, lang, "$.tilesets[0].attribution", collection);
        assertAttribution(tiles + "/WebMercatorQuad", lang, "$.attribution", collection);
        assertAttribution(tiles + "/WebMercatorQuad/tilejson.json", lang, "$.attribution", collection);
        assertAttribution("/collections/plain/tiles/WebMercatorQuad", lang, "$.attribution", service);

        assertAttribution("/collections/basemap/map/tiles", lang, "$.tilesets[0].attribution", service);
        assertAttribution("/collections/ortho/map/tiles/WebMercatorQuad", lang, "$.attribution", "Layer credit");
        assertAttribution("/collections/ortho", lang, "$.attribution", "Layer credit");
    }

    private void assertAttribution(String path, String lang, String jsonPath, String expected) {
        with(get(path, lang, "application/json")).assertThat(jsonPath, equalTo(expected));
    }

    private String get(String path, String lang, String accept) {
        return target(path).queryParam("lang", lang).request(accept).get(String.class);
    }
}
