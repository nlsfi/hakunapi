package fi.nls.hakunapi.simple.webapp.jakarta;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.net.URI;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.internal.MapPropertiesDelegate;
import org.glassfish.jersey.server.ContainerRequest;
import org.glassfish.jersey.server.ContainerResponse;
import org.junit.Test;

import fi.nls.hakunapi.simple.servlet.jakarta.GzipFilter;

public class GzipFilterTest {

    @Test
    public void testImagesAreNotGzippedButSvgIs() throws Exception {
        assertNull(contentEncoding("image/png"));
        assertEquals("gzip", contentEncoding("image/svg+xml"));
    }

    private static Object contentEncoding(String mediaType) throws Exception {
        URI uri = URI.create("http://localhost/");
        ContainerRequest request = new ContainerRequest(uri, uri, "GET", null, new MapPropertiesDelegate(), null);
        request.header(HttpHeaders.ACCEPT_ENCODING, "gzip");
        ContainerResponse response = new ContainerResponse(request, Response.ok("x").type(mediaType).build());
        new GzipFilter().filter(request, response);
        return response.getHeaders().getFirst(HttpHeaders.CONTENT_ENCODING);
    }

}
