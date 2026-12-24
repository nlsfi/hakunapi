package fi.nls.hakunapi.encoding.zstd;

import jakarta.ws.rs.RuntimeType;
import jakarta.ws.rs.core.Feature;
import jakarta.ws.rs.core.FeatureContext;

import org.glassfish.jersey.CommonProperties;
import org.glassfish.jersey.message.internal.CommittingOutputStream;

/**
 * Responses in zstd for the clients that read it, in gzip for the others. An application registers this in place of
 * GzipFilter and keeps the rest: GzipInterceptor, GunzipInterceptor and PreEncodedBytesWriter.
 */
public class ZstdFeature implements Feature {

    private final Zstd zstd;

    /** @param zstd from {@link Zstd#load}; null, when there is no library, leaves gzip */
    public ZstdFeature(Zstd zstd) {
        this.zstd = zstd;
    }

    @Override
    public boolean configure(FeatureContext context) {
        context.register(new EncodingFilter(zstd != null));
        if (zstd != null) {
            int responseBuffer = CommonProperties.getValue(context.getConfiguration().getProperties(), RuntimeType.SERVER,
                    CommonProperties.OUTBOUND_CONTENT_LENGTH_BUFFER, CommittingOutputStream.DEFAULT_BUFFER_SIZE, Integer.class);
            context.register(new ZstdInterceptor(zstd, responseBuffer));
        }
        return true;
    }

}
