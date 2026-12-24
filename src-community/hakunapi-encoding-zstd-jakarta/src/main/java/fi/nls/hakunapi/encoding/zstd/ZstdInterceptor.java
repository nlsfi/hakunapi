package fi.nls.hakunapi.encoding.zstd;

import java.io.IOException;

import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.ext.WriterInterceptor;
import jakarta.ws.rs.ext.WriterInterceptorContext;

import fi.nls.hakunapi.simple.servlet.jakarta.PreEncodedBytes;
import fi.nls.hakunapi.simple.servlet.jakarta.PreEncodedOutput;

/** Compresses what {@link EncodingFilter} marked, as GzipInterceptor does for gzip */
@Priority(Priorities.ENTITY_CODER)
public class ZstdInterceptor implements WriterInterceptor {

    private final Zstd zstd;
    private final int responseBuffer;

    /** @param responseBuffer how many bytes Jersey holds back before the response is committed */
    public ZstdInterceptor(Zstd zstd, int responseBuffer) {
        this.zstd = zstd;
        this.responseBuffer = responseBuffer;
    }

    @Override
    public void aroundWriteTo(WriterInterceptorContext context) throws IOException, WebApplicationException {
        Object entity = context.getEntity();
        boolean alreadyEncoded = entity instanceof PreEncodedOutput
                || entity instanceof PreEncodedBytes;
        if (alreadyEncoded || !EncodingFilter.ZSTD.equals(context.getHeaders().getFirst(HttpHeaders.CONTENT_ENCODING))) {
            context.proceed();
            return;
        }

        ZstdOutputStream out = zstd.compress(context.getOutputStream(),
                () -> context.getHeaders().remove(HttpHeaders.CONTENT_ENCODING));
        context.setOutputStream(out);
        boolean written = false;
        try {
            context.proceed();
            if (context.getOutputStream() == out) {
                out.finish();
            } else {
                // An interceptor after this one put its own stream on top. Jersey closes that, and it this
                out.finishOnClose();
            }
            written = true;
        } finally {
            if (!written) {
                // Jersey ends a committed response as if it were whole
                try {
                    out.reject(responseBuffer);
                } finally {
                    out.abort();
                }
            }
        }
    }

}
