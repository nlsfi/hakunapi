package fi.nls.hakunapi.tiles.servlet.jakarta;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import jakarta.ws.rs.core.Response;

import org.junit.Test;

import fi.nls.hakunapi.core.schemas.FeaturesException;
import fi.nls.hakunapi.tiles.BodyTile;
import fi.nls.hakunapi.tiles.BytesTile;
import fi.nls.hakunapi.tiles.Tile;
import fi.nls.hakunapi.tiles.TileUpstreamException;

public class TileResponseErrorTest {

    @Test
    public void upstreamFailureKeepsStatusWithoutMessage() {
        Response r = TileResponse.error(new TileUpstreamException(504, "timed out: https://upstream.example/wmts"));
        assertEquals(504, r.getStatus());
        assertFalse(description(r).contains("upstream.example"));
        assertNull(r.getHeaderString("Retry-After"));
        assertEquals("no-store", r.getHeaderString("Cache-Control"));
    }

    @Test
    public void tileWithItsOwnCachingKeepsIt() {
        Tile own = new BytesTile("T", "5", 1, 2, "image/png", new byte[3]) {
            @Override
            public String getCacheControl() {
                return "private, max-age=60";
            }

            @Override
            public String getETag() {
                return "\"t1\"";
            }

            @Override
            public String getAge() {
                return "12";
            }
        };
        Response r = TileResponse.ok(own, "image/png", "max-age=3600", null);
        assertEquals("private, max-age=60", r.getHeaderString("Cache-Control"));
        assertEquals("\"t1\"", r.getHeaderString("ETag"));
        assertEquals("12", r.getHeaderString("Age"));
        Response stored = TileResponse.ok(new BytesTile("T", "5", 1, 2, "image/png", new byte[3]), "image/png",
                null, null);
        assertEquals("max-age=3600", stored.getHeaderString("Cache-Control"));

        // rendered from live data: cached only when the service says so
        Tile live = new BodyTile("T", "5", 1, 2, "image/png", out -> { });
        assertNull(TileResponse.ok(live, "image/png", null, null).getHeaderString("Cache-Control"));
        assertEquals("no-cache", TileResponse.ok(live, "image/png", "no-cache", null).getHeaderString("Cache-Control"));
    }

    @Test
    public void retryAfterIsSent() {
        Response r = TileResponse.error(new TileUpstreamException(429, "busy", 7L, null));
        assertEquals(429, r.getStatus());
        assertEquals("7", r.getHeaderString("Retry-After"));
    }

    @Test
    public void otherFailureIs500WithoutMessage() {
        Response r = TileResponse.error(new IllegalStateException("jdbc:postgresql://secret"));
        assertEquals(500, r.getStatus());
        assertFalse(description(r).contains("secret"));
    }

    private static String description(Response r) {
        return ((FeaturesException) r.getEntity()).getDescription();
    }

    @Test
    public void etagFollowsTheContentNotJustTheSize() {
        String a = TileResponse.ok(new BytesTile("T", "5", 1, 2, "image/png", new byte[] { 1 }), "image/png",
                "max-age=3600", null).getHeaderString("ETag");
        String b = TileResponse.ok(new BytesTile("T", "5", 1, 2, "image/png", new byte[] { 2 }), "image/png",
                "max-age=3600", null).getHeaderString("ETag");
        assertNotEquals(a, b);
    }
}
