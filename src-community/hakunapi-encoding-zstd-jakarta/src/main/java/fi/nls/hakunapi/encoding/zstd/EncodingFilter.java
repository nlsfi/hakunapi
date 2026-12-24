package fi.nls.hakunapi.encoding.zstd;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;

import fi.nls.hakunapi.simple.servlet.jakarta.PreEncodedBytes;
import fi.nls.hakunapi.simple.servlet.jakarta.PreEncodedOutput;

/**
 * Chooses the Content-Encoding by the request's Accept-Encoding: zstd, gzip or none. In place of GzipFilter, which does
 * not read the weights (RFC 9110, 12.5.3).
 */
@Priority(Priorities.HEADER_DECORATOR)
public class EncodingFilter implements ContainerResponseFilter {

    static final String ZSTD = "zstd";
    static final String GZIP = "gzip";

    private final boolean zstd;

    /** @param zstd false offers gzip only */
    public EncodingFilter(boolean zstd) {
        this.zstd = zstd;
    }

    @Override
    public void filter(ContainerRequestContext request, ContainerResponseContext response) throws IOException {
        // As in GzipFilter: no entity (HEAD, 204, 304, a file sent by the container) has no encoding
        if (!response.hasEntity()) {
            return;
        }
        Object entity = response.getEntity();
        if (entity instanceof PreEncodedOutput || entity instanceof PreEncodedBytes) {
            vary(response); // GunzipInterceptor decodes it for a client without gzip
            return;
        }
        // Encoded by the resource, or a Content-Length promises the uncompressed body
        if (response.getHeaders().getFirst(HttpHeaders.CONTENT_ENCODING) != null
                || response.getHeaders().getFirst(HttpHeaders.CONTENT_LENGTH) != null) {
            return;
        }
        // images are compressed already (PNG, JPEG, WebP); SVG is text
        MediaType mediaType = response.getMediaType();
        if (mediaType != null && "image".equalsIgnoreCase(mediaType.getType())
                && !"svg+xml".equalsIgnoreCase(mediaType.getSubtype())) {
            return;
        }
        vary(response);
        String encoding = choose(request.getHeaders().get(HttpHeaders.ACCEPT_ENCODING), zstd);
        if (encoding != null) {
            response.getHeaders().putSingle(HttpHeaders.CONTENT_ENCODING, encoding);
        }
    }

    private static void vary(ContainerResponseContext response) {
        List<Object> values = response.getHeaders().get(HttpHeaders.VARY);
        if (values != null) {
            for (Object value : values) {
                for (String name : String.valueOf(value).split(",")) {
                    if ("*".equals(name.strip()) || HttpHeaders.ACCEPT_ENCODING.equalsIgnoreCase(name.strip())) {
                        return;
                    }
                }
            }
        }
        response.getHeaders().add(HttpHeaders.VARY, HttpHeaders.ACCEPT_ENCODING);
    }

    /**
     * The encoding with the greatest weight, of equal ones zstd before gzip before none.
     * {@code *} is taken for gzip: a client that names no encoding hardly means one as new as zstd.
     *
     * @param acceptEncoding the values of the request's Accept-Encoding headers, may be null
     * @param zstd           whether zstd is on offer
     * @return {@code zstd}, {@code gzip} or null for none
     */
    public static String choose(List<String> acceptEncoding, boolean zstd) {
        if (acceptEncoding == null) {
            return null;
        }
        // -1: not mentioned
        double qZstd = -1;
        double qGzip = -1;
        double qIdentity = -1;
        double qAny = -1;
        for (String header : acceptEncoding) {
            if (header == null) {
                continue;
            }
            for (String token : header.split(",")) {
                int semicolon = token.indexOf(';');
                String coding = (semicolon < 0 ? token : token.substring(0, semicolon)).strip().toLowerCase(Locale.ROOT);
                double q = semicolon < 0 ? 1 : weight(token.substring(semicolon + 1));
                switch (coding) {
                case ZSTD -> qZstd = Math.max(qZstd, q);
                case GZIP, "x-gzip" -> qGzip = Math.max(qGzip, q);
                case "identity" -> qIdentity = Math.max(qIdentity, q);
                case "*" -> qAny = Math.max(qAny, q);
                default -> { }
                }
            }
        }
        if (qGzip < 0) {
            qGzip = qAny;
        }
        if (zstd && qZstd > 0 && qZstd >= qGzip && qZstd >= qIdentity) {
            return ZSTD;
        }
        return qGzip > 0 && qGzip >= qIdentity ? GZIP : null;
    }

    /** Of the parameters after a coding. One that cannot be read refuses the coding: uncompressed is always readable. */
    private static double weight(String parameters) {
        for (String parameter : parameters.split(";")) {
            String p = parameter.strip();
            if (p.regionMatches(true, 0, "q=", 0, 2)) {
                try {
                    double q = Double.parseDouble(p.substring(2).strip());
                    return q >= 0 && q <= 1 ? q : 0;
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        }
        return 1;
    }

}
