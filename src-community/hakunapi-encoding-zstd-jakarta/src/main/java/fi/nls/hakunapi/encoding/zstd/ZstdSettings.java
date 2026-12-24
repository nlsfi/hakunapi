package fi.nls.hakunapi.encoding.zstd;

import java.util.function.UnaryOperator;

/**
 * @param library      path to the libzstd file, or null for the system's
 * @param level        compression level; negative ones are faster than 1
 * @param windowLog    log2 of how far back repeats are looked for, most of the memory of a response
 * @param minSize      a response shorter than this many bytes is sent as it is
 * @param idleContexts how many native contexts are kept for the next responses
 */
public record ZstdSettings(String library, int level, int windowLog, int minSize, int idleContexts) {

    public static final ZstdSettings DEFAULT = new ZstdSettings(null, 1, 16, 1024, 8);

    /** Browsers refuse a window of more than 8 MB (RFC 9659) */
    private static final int MAX_WINDOW_LOG = 23;

    public ZstdSettings {
        check("zstd.level", level, -100, 19);
        check("zstd.window_log", windowLog, 10, MAX_WINDOW_LOG);
        check("zstd.min_size", minSize, 0, 8192);
        check("zstd.idle_contexts", idleContexts, 0, 1000);
    }

    /**
     * Reads the {@code zstd.*} keys.
     *
     * @param config gives a key's value, or null for the default: {@code HakunaConfigParser::get} for one
     */
    public static ZstdSettings from(UnaryOperator<String> config) {
        String library = config.apply("zstd.library");
        return new ZstdSettings(
                library == null || library.isBlank() ? null : library.strip(),
                parse(config, "zstd.level", DEFAULT.level),
                parse(config, "zstd.window_log", DEFAULT.windowLog),
                parse(config, "zstd.min_size", DEFAULT.minSize),
                parse(config, "zstd.idle_contexts", DEFAULT.idleContexts));
    }

    private static int parse(UnaryOperator<String> config, String key, int defaultValue) {
        String value = config.apply(key);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.strip());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " must be an integer, was " + value);
        }
    }

    private static void check(String key, int value, int min, int max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(key + " must be " + min + "-" + max + ", was " + value);
        }
    }

}
