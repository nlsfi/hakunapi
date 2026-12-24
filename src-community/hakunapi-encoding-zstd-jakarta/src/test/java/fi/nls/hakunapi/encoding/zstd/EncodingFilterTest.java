package fi.nls.hakunapi.encoding.zstd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class EncodingFilterTest {

    @Test
    public void testBrowsers() {
        assertEquals("zstd", choose("gzip, deflate, br, zstd"));
        assertEquals("gzip", choose("gzip, deflate, br"));
        assertNull(choose("deflate, br"));
    }

    @Test
    public void testWithoutLibrary() {
        assertEquals("gzip", EncodingFilter.choose(List.of("gzip, deflate, br, zstd"), false));
        assertNull(EncodingFilter.choose(List.of("zstd"), false));
    }

    @Test
    public void testNothingAsked() {
        assertNull(EncodingFilter.choose(null, true));
        assertNull(EncodingFilter.choose(Arrays.asList((String) null), true));
        assertNull(choose());
        assertNull(choose(""));
        assertNull(choose("identity"));
    }

    @Test
    public void testWeights() {
        assertEquals("gzip", choose("zstd;q=0.5, gzip;q=0.8"));
        assertEquals("zstd", choose("gzip;q=0.8, zstd;q=0.8"));
        assertEquals("gzip", choose("zstd;q=0, gzip"));
        assertEquals("zstd", choose("zstd ; Q=0.001, gzip;q=0.000"));
        assertNull(choose("zstd;q=0, gzip;q=0.0"));
        assertNull(choose("identity, gzip;q=0.5, zstd;q=0.9"));
        assertEquals("zstd", choose("identity;q=0.5, gzip;q=0.5, zstd;q=0.5"));
        assertEquals("gzip", choose("identity;q=0, gzip"));
    }

    @Test
    public void testAnyIsGzip() {
        assertEquals("gzip", choose("*"));
        assertEquals("zstd", choose("zstd, *"));
        assertEquals("gzip", choose("zstd;q=0.5, *"));
        assertNull(choose("gzip;q=0, *"));
        assertNull(choose("*;q=0"));
        assertEquals("zstd", choose("zstd, *;q=0"));
    }

    @Test
    public void testManyHeadersAndCase() {
        assertEquals("zstd", choose("gzip, deflate", "ZSTD"));
        assertEquals("gzip", choose("GZip"));
        assertEquals("gzip", choose("x-gzip"));
        assertNull(choose("zstdx, gzipped"));
    }

    @Test
    public void testUnreadableWeightRefuses() {
        assertNull(choose("zstd;q=high"));
        assertNull(choose("zstd;q=-1"));
        assertNull(choose("zstd;q=NaN"));
        assertNull(choose("zstd;q="));
        assertEquals("gzip", choose("zstd;q=2, gzip"));
        assertEquals("zstd", choose("zstd;level=3"));
        assertNull(choose(",;,;q=1,"));
    }

    private static String choose(String... acceptEncoding) {
        return EncodingFilter.choose(List.of(acceptEncoding), true);
    }

}
