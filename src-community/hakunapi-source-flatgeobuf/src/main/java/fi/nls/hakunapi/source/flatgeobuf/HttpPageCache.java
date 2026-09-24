package fi.nls.hakunapi.source.flatgeobuf;

import java.lang.foreign.MemorySegment;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Weigher;

import fi.nls.hakunapi.core.config.HakunaConfigParser;

/**
 * Shared page cache for FlatGeobuf files read over HTTP.
 *
 * Enabled by default with DEFAULT_MAX_SIZE_MB, sized with http.pageCache.maxSizeMB.
 * A value <= 0 disables it: getInstance() then returns null and pages are loaded
 * directly without caching.
 */
public class HttpPageCache {

    private static final Logger LOG = LoggerFactory.getLogger(HttpPageCache.class);

    public static final String PROP_MAX_SIZE_MB = "http.pageCache.maxSizeMB";
    public static final int DEFAULT_MAX_SIZE_MB = 64;

    private static volatile HttpPageCache instance;
    private static volatile boolean initialized = false;

    private final Cache<PageKey, MemorySegment> cache;
    private final int maxSizeMB;

    /**
     * Key for cached pages - combines URL and page index.
     */
    public record PageKey(String url, int pageIndex) {}

    private HttpPageCache(int maxSizeMB) {
        this.maxSizeMB = maxSizeMB;
        long maxBytes = (long) maxSizeMB * 1024 * 1024;

        this.cache = Caffeine.newBuilder()
                .maximumWeight(maxBytes)
                .weigher((Weigher<PageKey, MemorySegment>) (key, page) -> (int) page.byteSize())
                .build();

        LOG.info("Initialized HTTP page cache with max size {} MB", maxSizeMB);
    }

    /**
     * Get the shared cache instance, or null if caching is disabled.
     *
     * @return the cache instance, or null if not configured
     */
    public static HttpPageCache getInstance() {
        return instance;
    }

    /**
     * Initialize the shared cache from the service configuration. Called for every
     * collection read over HTTP, only the first call takes effect.
     */
    public static synchronized void init(HakunaConfigParser cfg) throws IllegalArgumentException {
        if (initialized) {
            return;
        }
        int maxSizeMB = parseMaxSizeMB(cfg);
        initialized = true;

        if (maxSizeMB <= 0) {
            LOG.info("HTTP page cache disabled ({} = {})", PROP_MAX_SIZE_MB, maxSizeMB);
            return;
        }

        instance = new HttpPageCache(maxSizeMB);
    }

    protected static int parseMaxSizeMB(HakunaConfigParser cfg) throws IllegalArgumentException {
        String maxSizeStr = cfg.get(PROP_MAX_SIZE_MB);
        if (maxSizeStr == null) {
            return DEFAULT_MAX_SIZE_MB;
        }
        try {
            return Integer.parseInt(maxSizeStr);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid value for " + PROP_MAX_SIZE_MB + ": " + maxSizeStr);
        }
    }

    /**
     * Check if caching is enabled.
     */
    public static boolean isEnabled() {
        return instance != null;
    }

    /**
     * Get a page from cache, or load it using the provided loader.
     * If caching is disabled, just calls the loader directly.
     *
     * @param url the URL of the file
     * @param pageIndex the page index
     * @param loader function to load the page if not cached
     * @return the page
     */
    public static MemorySegment getOrLoad(String url, int pageIndex, Function<Integer, MemorySegment> loader) {
        HttpPageCache cache = instance;
        if (cache == null) {
            return loader.apply(pageIndex);
        }
        return cache.get(url, pageIndex, loader);
    }

    /**
     * Get a page from cache, loading it if not present.
     */
    public MemorySegment get(String url, int pageIndex, Function<Integer, MemorySegment> loader) {
        return cache.get(new PageKey(url, pageIndex), key -> loader.apply(key.pageIndex()));
    }

    /**
     * Get a page from cache, or null if not present.
     */
    public MemorySegment getIfPresent(String url, int pageIndex) {
        return cache.getIfPresent(new PageKey(url, pageIndex));
    }

    /**
     * Put a page into the cache.
     */
    public void put(String url, int pageIndex, MemorySegment page) {
        cache.put(new PageKey(url, pageIndex), page);
    }

    /**
     * Invalidate all cached pages for a specific URL.
     */
    public void invalidate(String url) {
        cache.asMap().keySet().removeIf(key -> key.url().equals(url));
    }

    /**
     * Invalidate all cached pages.
     */
    public void invalidateAll() {
        cache.invalidateAll();
    }

    /**
     * Get approximate number of cached entries.
     */
    public long estimatedSize() {
        return cache.estimatedSize();
    }

    public int getMaxSizeMB() {
        return maxSizeMB;
    }
}
