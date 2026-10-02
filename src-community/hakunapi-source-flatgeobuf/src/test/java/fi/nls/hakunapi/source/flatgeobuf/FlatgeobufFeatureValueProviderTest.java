package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertEquals;

import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import org.junit.Test;

import fi.nls.hakunapi.core.util.PackedLocalTime;

public class FlatgeobufFeatureValueProviderTest {

    @Test
    public void testParseLocalDateTime() throws Exception {
        assertEquals(LocalDateTime.of(2024, 5, 6, 0, 0), parse("2024-05-06"));
        assertEquals(LocalDateTime.of(2024, 5, 6, 7, 8, 9), parse("2024-05-06T07:08:09"));
        assertEquals(LocalDateTime.of(2024, 5, 6, 7, 8, 9, 500_000_000), parse("2024-05-06T07:08:09.5"));
        assertEquals(LocalDateTime.of(2024, 5, 6, 7, 8, 9, 123_000_000), parse("2024-05-06T07:08:09.123"));
        assertEquals(LocalDateTime.of(2024, 5, 6, 7, 8, 9, 123_456_789), parse("2024-05-06T07:08:09.1234567891"));
        // The offset is not applied
        assertEquals(LocalDateTime.of(2024, 5, 6, 7, 8, 9), parse("2024-05-06T07:08:09Z"));
        assertEquals(LocalDateTime.of(2024, 5, 6, 7, 8, 9, 250_000_000), parse("2024-05-06T07:08:09.25+02:00"));

        // The packed time, as getPrimitiveLocalDateTimeTime reads it
        String s = "2024-05-06";
        assertEquals(PackedLocalTime.of(0, 0, 0, 0), FlatgeobufFeatureValueProvider.parseTime(segment(s), s.length(), 0));
    }

    /**
     * The value is followed by other bytes in a feature, so nothing past its length may be read
     */
    private static LocalDateTime parse(String s) {
        return FlatgeobufFeatureValueProvider.parseLocalDateTime(segment(s), s.length(), 0);
    }

    private static MemorySegment segment(String s) {
        byte[] b = (s + "9.99").getBytes(StandardCharsets.US_ASCII);
        return MemorySegment.ofArray(b);
    }

}
