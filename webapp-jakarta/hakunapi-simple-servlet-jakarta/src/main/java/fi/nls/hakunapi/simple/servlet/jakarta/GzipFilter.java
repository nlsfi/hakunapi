package fi.nls.hakunapi.simple.servlet.jakarta;

import java.io.IOException;
import java.util.List;

import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.ext.Provider;

@Provider
@Priority(Priorities.HEADER_DECORATOR)
public class GzipFilter implements ContainerResponseFilter {

    @Override
    public void filter(ContainerRequestContext request, ContainerResponseContext response) throws IOException {
        // if Content-Encoding is already set, don't do anything
        if (response.getHeaders().getFirst(HttpHeaders.CONTENT_ENCODING) != null) {
            return;
        }
        // Nothing for GzipInterceptor to encode: a response without entity (an
        // empty OPTIONS or HEAD answer, a file the container sends itself with
        // sendfile) must not claim an encoding its body does not have
        if (!response.hasEntity()) {
            return;
        }

        // a Content-Length promises the uncompressed body, which GzipInterceptor would shorten
        if (response.getHeaders().getFirst(HttpHeaders.CONTENT_LENGTH) != null) {
            return;
        }

        // images are compressed already (PNG, JPEG, WebP); SVG is text
        MediaType mediaType = response.getMediaType();
        if (mediaType != null && "image".equalsIgnoreCase(mediaType.getType())
                && !"svg+xml".equalsIgnoreCase(mediaType.getSubtype())) {
            return;
        }

        // Also when not compressed: a shared cache must not give this to a client that asks otherwise
        response.getHeaders().add(HttpHeaders.VARY, HttpHeaders.ACCEPT_ENCODING);

        List<String> acceptEncoding = request.getHeaders().get(HttpHeaders.ACCEPT_ENCODING);
        // if empty, don't do anything
        if (acceptEncoding == null || acceptEncoding.isEmpty()) {
            return;
        }

        if (acceptEncoding.stream().anyMatch(it -> it.toLowerCase().contains("gzip"))) {
            response.getHeaders().putSingle(HttpHeaders.CONTENT_ENCODING, "gzip");
        }
    }

}
