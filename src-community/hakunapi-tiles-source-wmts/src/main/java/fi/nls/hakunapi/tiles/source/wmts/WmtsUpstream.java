package fi.nls.hakunapi.tiles.source.wmts;

import java.net.URI;
import java.net.http.HttpHeaders;
import java.time.Duration;
import java.util.Map;

/**
 * Fetches one upstream GetTile request. An embedding application supplies its own (credentials, address checks,
 * size limits) with {@link WmtsTileSource#WmtsTileSource(WmtsUpstream)}. Must not follow redirects: a 3xx is
 * returned as is. May throw {@link fi.nls.hakunapi.tiles.TileUpstreamException} to choose the response status
 * itself; an {@link java.net.http.HttpTimeoutException} becomes 504 and any other {@link java.io.IOException} 502.
 */
@FunctionalInterface
public interface WmtsUpstream {

    Response get(URI uri, Duration timeout) throws Exception;

    /**
     * {@code contentType}: the Content-Type header, null when missing. {@code headers}: the upstream's response
     * headers; a tile keeps its {@code Cache-Control} and {@code ETag}, a 429 its {@code Retry-After}.
     */
    record Response(int status, String contentType, byte[] body, HttpHeaders headers) {

        public Response(int status, String contentType, byte[] body) {
            this(status, contentType, body, HttpHeaders.of(Map.of(), (name, value) -> true));
        }
    }

}
