package fi.nls.hakunapi.tiles.servlet.jakarta;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import jakarta.ws.rs.core.Response;

import org.junit.Test;

import fi.nls.hakunapi.core.schemas.FeaturesException;
import fi.nls.hakunapi.tiles.TileUpstreamException;

public class TileResponseErrorTest {

    @Test
    public void upstreamFailureKeepsStatusWithoutMessage() {
        Response r = TileResponse.error(new TileUpstreamException(504, "timed out: https://upstream.example/wmts"));
        assertEquals(504, r.getStatus());
        assertFalse(description(r).contains("upstream.example"));
        assertNull(r.getHeaderString("Retry-After"));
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
}
