package fi.nls.hakunapi.simple.servlet.jakarta;

import java.io.IOException;
import java.util.zip.Deflater;

import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.ext.Provider;
import jakarta.ws.rs.ext.WriterInterceptor;
import jakarta.ws.rs.ext.WriterInterceptorContext;

import fi.nls.hakunapi.core.util.GzipOutputStream;

@Provider
@Priority(Priorities.ENTITY_CODER)
public class GzipInterceptor implements WriterInterceptor {

    public static final int DEFAULT_LEVEL = 5;

    private final int level;

    public GzipInterceptor() {
        this(DEFAULT_LEVEL);
    }

    /** @param level 1 (fastest) - 9 (smallest) */
    public GzipInterceptor(int level) throws IllegalArgumentException {
        if (level < 1 || level > 9) {
            throw new IllegalArgumentException("gzip level must be 1-9, was " + level);
        }
        this.level = level;
    }

    @Override
    public void aroundWriteTo(WriterInterceptorContext context)
            throws IOException, WebApplicationException {
        String contentEncoding = (String) context.getHeaders().getFirst(HttpHeaders.CONTENT_ENCODING);
        Object entity = context.getEntity();
        boolean alreadyEncoded = entity instanceof PreEncodedOutput
                || entity instanceof PreEncodedBytes;
        if ("gzip".equals(contentEncoding) && !alreadyEncoded) {
            context.setOutputStream(new GzipOutputStream(context.getOutputStream(), new Deflater(level, true), 8192));
        }
        context.proceed();
    }

}
