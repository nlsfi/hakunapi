package fi.nls.hakunapi.encoding.zstd;

import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The system's libzstd with the settings responses are compressed with, and the few native contexts kept for reuse.
 * There can be as many contexts at a time as there are responses being written; those over
 * {@link ZstdSettings#idleContexts()} are freed after use.
 */
public final class Zstd {

    private static final Logger LOG = LoggerFactory.getLogger(Zstd.class);

    private final ZstdLibrary lib;
    private final ZstdSettings settings;
    private final BlockingQueue<ZstdContext> idle;
    private final AtomicInteger inUse = new AtomicInteger();

    private Zstd(ZstdLibrary lib, ZstdSettings settings) {
        this.lib = lib;
        this.settings = settings;
        this.idle = settings.idleContexts() == 0 ? null : new ArrayBlockingQueue<>(settings.idleContexts());
    }

    /**
     * Loads the library. When that fails it is told in the log, on one line, and responses are to be compressed with gzip.
     *
     * @return null when the library cannot be used
     */
    public static Zstd load(ZstdSettings settings) {
        try {
            Zstd zstd = new Zstd(new ZstdLibrary(settings.library()), settings);
            zstd.release(zstd.acquire()); // the settings are good for this library
            LOG.info("Loaded libzstd {}: level {}, window {} kB", zstd.lib.version(), settings.level(),
                    (1 << settings.windowLog()) / 1024);
            return zstd;
        } catch (Exception | LinkageError e) {
            // IllegalCallerException: the JVM was started with --illegal-native-access=deny
            LOG.warn("No zstd, responses are compressed with gzip: {}", e.getMessage());
            return null;
        }
    }

    /**
     * @param small called before a response that turned out shorter than {@link ZstdSettings#minSize()} is written
     *              to {@code out} uncompressed: takes the Content-Encoding away
     */
    public ZstdOutputStream compress(OutputStream out, Runnable small) {
        return new ZstdOutputStream(out, this, settings.minSize(), small);
    }

    /**
     * For something already known to be worth compressing: {@link ZstdSettings#minSize()} is not looked at. If nothing is
     * written there is no frame either.
     */
    public ZstdOutputStream compress(OutputStream out) {
        return new ZstdOutputStream(out, this, 0, () -> { });
    }

    ZstdContext acquire() throws IOException {
        ZstdContext ctx = idle == null ? null : idle.poll();
        if (ctx == null) {
            ctx = new ZstdContext(lib, settings);
        }
        inUse.incrementAndGet();
        return ctx;
    }

    void release(ZstdContext ctx) {
        inUse.decrementAndGet();
        try {
            ctx.reset();
        } catch (IOException e) {
            LOG.warn(e.getMessage(), e);
            ctx.free();
            return;
        }
        if (idle == null || !idle.offer(ctx)) {
            ctx.free();
        }
    }

    int inUse() {
        return inUse.get();
    }

    int idle() {
        return idle == null ? 0 : idle.size();
    }

}
