package fi.nls.hakunapi.simple.webapp.jakarta.tiles;

import static com.jayway.jsonassert.JsonAssert.with;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import java.io.File;
import java.util.Map;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import fi.nls.hakunapi.core.ConformanceClass;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

public class TilesOnlyServiceTest extends JerseyTest {

    @Override
    protected Application configure() {
        File file = new File(getClass().getClassLoader().getResource("hakuna_tiles_only/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        return new SimpleFeaturesApplication(sc);
    }

    @Test
    public void testConformanceHasTilesButNoFeatures() {
        String response = target("/conformance").request().get(String.class);

        with(response)
                .assertThat("$.conformsTo", hasItems(
                        equalTo(ConformanceClass.COMMON_CORE.uri),
                        equalTo(ConformanceClass.TILES_CORE.uri),
                        equalTo(ConformanceClass.TILES_DATASET_TILESETS.uri)))
                .assertThat("$.conformsTo", not(hasItem(equalTo(ConformanceClass.Core.uri))))
                .assertThat("$.conformsTo", not(hasItem(equalTo(ConformanceClass.COMMON_COLLECTIONS.uri))))
                .assertThat("$.conformsTo", not(hasItem(equalTo(ConformanceClass.GeoJSON.uri))))
                .assertThat("$.conformsTo", not(hasItem(equalTo(ConformanceClass.QUERYABLES.uri))))
                .assertThat("$.conformsTo", not(hasItem(equalTo(ConformanceClass.CQL2_TEXT.uri))));
    }

    @Test
    public void testLandingPageLinksTiles() {
        String response = target("/").request().get(String.class);

        with(response).assertThat("$.links[*].href", hasItems(
                org.hamcrest.Matchers.endsWith("/tiles"),
                org.hamcrest.Matchers.endsWith("/tileMatrixSets")));
    }

    @Test
    public void testApiHasNoFeaturesPaths() {
        String response = target("/api").request().get(String.class);
        // Only the path keys: $refs to #/components/schemas/... contain "/schema" too
        String paths = com.jayway.jsonpath.JsonPath.<Map<String, Object>>read(response, "$.paths").keySet().toString();

        assertFalse(paths, paths.contains("/items"));
        assertFalse(paths, paths.contains("/schema"));
        assertFalse(paths, paths.contains("/queryables"));
        assertFalse(paths, paths.contains("/functions"));
        assertFalse(paths, paths.contains("/collections/{collectionId}/tiles"));
        org.junit.Assert.assertTrue(paths, paths.contains("/tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}"));
    }

    @Test
    public void testDatasetTilesServed() {
        assertEquals(200, target("/tiles").request().get().getStatus());
        Response tile = target("/tiles/WebMercatorQuad/0/0/0").request().get();
        assertEquals(200, tile.getStatus());
        assertEquals("application/vnd.mapbox-vector-tile", tile.getMediaType().toString());
    }

    @Test
    public void testPrecomputedTileNotGzipped() {
        Response tile = target("/tiles/WebMercatorQuad/0/0/0").request().acceptEncoding("gzip").get();
        assertEquals(200, tile.getStatus());
        assertNull(tile.getHeaderString("Content-Encoding"));
        assertEquals("3", tile.getHeaderString("Content-Length"));
        assertArrayEquals(new byte[] { 1, 2, 3 }, tile.readEntity(byte[].class));
    }

    @Test
    public void testJsonStillGzipped() {
        Response conformance = target("/conformance").request().acceptEncoding("gzip").get();
        assertEquals("gzip", conformance.getHeaderString("Content-Encoding"));
    }

    @Test
    public void testNoCollectionTilesNorItems() {
        assertEquals(404, target("/collections/basemap/tiles").request().get().getStatus());
        assertEquals(404, target("/collections/roads/items").request().get().getStatus());
    }

    @Test
    public void testCollectionsNotPublished() {
        assertEquals(404, target("/collections").request().get().getStatus());
        assertFalse(target("/").request().get(String.class).contains("/collections"));
    }

    @Test
    public void testCollectionsParamBlocked() {
        assertEquals(400, target("/tiles/WebMercatorQuad/0/0/0").queryParam("collections", "roads")
                .request().get().getStatus());
        assertFalse(target("/api").request().get(String.class).contains("collections parameter"));
    }

    @Test
    public void testHtmlNotOffered() {
        assertEquals(400, target("/").queryParam("f", "html").request().get().getStatus());
    }

    @Test
    public void testLayerCacheControlAndNotModified() {
        Response tile = target("/tiles/WebMercatorQuad/0/0/0").request().get();
        assertEquals("max-age=20", tile.getHeaderString("Cache-Control"));

        Response again = target("/tiles/WebMercatorQuad/0/0/0").request()
                .header("If-None-Match", tile.getHeaderString("ETag")).get();
        assertEquals(304, again.getStatus());
        assertEquals("max-age=20", again.getHeaderString("Cache-Control"));
        assertEquals(tile.getHeaderString("ETag"), again.getHeaderString("ETag"));
    }
}
