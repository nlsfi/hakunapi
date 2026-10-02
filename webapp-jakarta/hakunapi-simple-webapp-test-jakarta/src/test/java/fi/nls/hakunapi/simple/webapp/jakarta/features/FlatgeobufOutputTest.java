package fi.nls.hakunapi.simple.webapp.jakarta.features;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

public class FlatgeobufOutputTest extends JerseyTest {

    private static final byte[] MAGIC = { 'f', 'g', 'b', 3, 'f', 'g', 'b', 1 };
    private static final String MEDIA_TYPE = "application/flatgeobuf";

    @Override
    protected Application configure() {
        ClassLoader classLoader = getClass().getClassLoader();
        File file = new File(classLoader.getResource("hakuna_fgb/hakuna.properties").getFile());

        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        final HakunaTestServletContext sc = new HakunaTestServletContext();
        final ServletContextEvent sce = new ServletContextEvent(sc);
        new HakunaContextListener().contextInitialized(sce);

        return new SimpleFeaturesApplication(sc);
    }

    @Test
    public void testCollectionItems() {
        Response response = target("/collections/building/items").queryParam("f", "fgb").request().get();
        assertEquals(200, response.getStatus());
        assertEquals(MEDIA_TYPE, response.getMediaType().toString());
        assertEquals("attachment; filename=\"building.fgb\"", response.getHeaderString("Content-Disposition"));
        assertEquals("3", response.getHeaderString("OGC-NumberReturned"));
        assertEquals(3, countFeatures(response.readEntity(byte[].class)));
    }

    @Test
    public void testAcceptHeader() {
        Response response = target("/collections/building/items").request(MEDIA_TYPE).get();
        assertEquals(200, response.getStatus());
        assertEquals(MEDIA_TYPE, response.getMediaType().toString());
        assertEquals(3, countFeatures(response.readEntity(byte[].class)));
    }

    @Test
    public void testPaging() {
        Response response = target("/collections/building/items").queryParam("f", "fgb").queryParam("limit", 2).request().get();
        assertEquals(200, response.getStatus());
        assertEquals("2", response.getHeaderString("OGC-NumberReturned"));
        // Only the href, Link.toLinkHeader quotes the parameters wrong
        assertTrue(response.getHeaderString("Link").contains("<https://localhost/hakuna/collections/building/items?f=fgb&limit=2&offset=2>"));
        assertEquals(2, countFeatures(response.readEntity(byte[].class)));

        // The last page, short of the limit
        response = target("/collections/building/items").queryParam("f", "fgb").queryParam("limit", 2).queryParam("offset", 2).request().get();
        assertEquals(200, response.getStatus());
        assertEquals("1", response.getHeaderString("OGC-NumberReturned"));
        assertNull(response.getHeaderString("Link"));
        assertEquals(1, countFeatures(response.readEntity(byte[].class)));
    }

    @Test
    public void testUnlimitedHasNoCounts() {
        Response response = target("/collections/building/items").queryParam("f", "fgb").queryParam("limit", -1).request().get();
        assertEquals(200, response.getStatus());
        assertNull(response.getHeaderString("OGC-NumberReturned"));
        assertNull(response.getHeaderString("OGC-NumberMatched"));
        assertEquals(3, countFeatures(response.readEntity(byte[].class)));
    }

    @Test
    public void testItems() {
        Response response = target("/items").queryParam("f", "fgb").queryParam("collections", "building").request().get();
        assertEquals(200, response.getStatus());
        assertEquals(3, countFeatures(response.readEntity(byte[].class)));

        // One layer per file
        response = target("/items").queryParam("f", "fgb").queryParam("collections", "building,fence").request().get();
        assertEquals(400, response.getStatus());

        // Other formats still take many collections
        response = target("/items").queryParam("f", "json").queryParam("collections", "building,fence").request().get();
        assertEquals(200, response.getStatus());
    }

    @Test
    public void testItemById() {
        Response response = target("/collections/building/items/2").queryParam("f", "fgb").request().get();
        assertEquals(200, response.getStatus());
        assertEquals(MEDIA_TYPE, response.getMediaType().toString());
        // No pages
        assertNull(response.getHeaderString("OGC-NumberReturned"));
        assertNull(response.getHeaderString("Link"));
        byte[] file = response.readEntity(byte[].class);
        assertEquals(1, countFeatures(file));

        response = target("/collections/building/items/999").queryParam("f", "fgb").request().get();
        assertEquals(404, response.getStatus());
    }

    /**
     * Walks the size prefixes, the file must end exactly after the last feature
     */
    private static int countFeatures(byte[] file) {
        assertArrayEquals(MAGIC, Arrays.copyOf(file, 8));
        ByteBuffer bb = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        int p = 12 + bb.getInt(8);
        int n = 0;
        while (p < file.length) {
            p += 4 + bb.getInt(p);
            n++;
        }
        assertEquals(file.length, p);
        return n;
    }

}
