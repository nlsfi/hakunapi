package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.Properties;

import org.junit.Test;

import fi.nls.hakunapi.core.config.HakunaConfigParser;

public class HttpPageCacheTest {

    @Test
    public void testParseMaxSizeMB() throws Exception {
        assertEquals(HttpPageCache.DEFAULT_MAX_SIZE_MB, HttpPageCache.parseMaxSizeMB(cfg(null)));
        assertEquals(128, HttpPageCache.parseMaxSizeMB(cfg("128")));
        assertEquals(0, HttpPageCache.parseMaxSizeMB(cfg("0")));
        assertEquals(-1, HttpPageCache.parseMaxSizeMB(cfg("-1")));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> HttpPageCache.parseMaxSizeMB(cfg("64MB")));
        assertEquals("Invalid value for http.pageCache.maxSizeMB: 64MB", e.getMessage());
    }

    private static HakunaConfigParser cfg(String maxSizeMB) {
        Properties props = new Properties();
        if (maxSizeMB != null) {
            props.setProperty(HttpPageCache.PROP_MAX_SIZE_MB, maxSizeMB);
        }
        return new HakunaConfigParser(props);
    }

}
