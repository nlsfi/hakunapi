package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.Test;

import fi.nls.hakunapi.core.projection.NOPProjectionTransformer;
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

    @Test
    public void testJson() throws Exception {
        byte[] json = "{\"a\":[1,2],\"b\":\"ä\"}".getBytes(StandardCharsets.UTF_8);
        // A Feature of only properties: root uoffset, vtable, table, then the [ubyte] vector
        ByteBuffer bb = ByteBuffer.allocate(64 + json.length).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(0, 12);
        bb.putShort(4, (short) 8).putShort(6, (short) 8).putShort(8, (short) 0).putShort(10, (short) 4);
        bb.putInt(12, 8);
        bb.putInt(16, 4);
        bb.position(24);
        // Column 0 Json, column 1 Int after it: the Json value's length must be skipped right
        bb.putShort((short) 0).putInt(json.length).put(json);
        bb.putShort((short) 1).putInt(42);
        bb.putInt(20, bb.position() - 24);

        FlatgeobufFeatureValueProvider vp = new FlatgeobufFeatureValueProvider(GeometryType.Polygon, 3067,
                List.of(new FlatgeobufColumn("j", ColumnType.Json, true, false), new FlatgeobufColumn("i", ColumnType.Int, true, false)),
                3067, NOPProjectionTransformer.INSTANCE);
        vp.setFeature(MemorySegment.ofArray(bb.array()), 0);
        assertArrayEquals(json, vp.getJSON(1));
        assertEquals(42, (int) vp.getInt(2));
        assertNull(vp.getHakunaGeometry(0));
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
