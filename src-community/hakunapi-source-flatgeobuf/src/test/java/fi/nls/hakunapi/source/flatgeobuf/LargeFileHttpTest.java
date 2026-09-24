package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.Test;

public class LargeFileHttpTest {

    private static final int PAGE_SIZE = 1024 * 1024;

    // Each case gets its own server and URL, so pages cached by
    // HttpPageCache for one case never serve another and the GET counts hold
    // whether the cache is enabled or not

    @Test
    public void testGetBytesEndingOnPageBoundary() throws Exception {
        byte[] content = createContent(2 * PAGE_SIZE);
        try (RangeHttpServer server = new RangeHttpServer(content)) {
            LargeFileHttp file = new LargeFileHttp(server.toURL());
            assertBytes(content, PAGE_SIZE - 100, 100, file);
            assertEquals(1, server.gets.get());
        }
    }

    @Test
    public void testGetBytesSinglePageEndingAtEOF() throws Exception {
        byte[] content = createContent(2 * PAGE_SIZE);
        try (RangeHttpServer server = new RangeHttpServer(content)) {
            LargeFileHttp file = new LargeFileHttp(server.toURL());
            assertBytes(content, 2 * PAGE_SIZE - 8, 8, file);
            assertEquals(1, server.gets.get());
        }
    }

    @Test
    public void testGetBytesCrossPageEndingAtEOF() throws Exception {
        byte[] content = createContent(2 * PAGE_SIZE);
        try (RangeHttpServer server = new RangeHttpServer(content)) {
            LargeFileHttp file = new LargeFileHttp(server.toURL());
            assertBytes(content, PAGE_SIZE - 100, PAGE_SIZE + 100, file);
            assertEquals(2, server.gets.get());
        }
    }

    @Test
    public void testScalarsStraddlingPages() throws Exception {
        byte[] content = createContent(2 * PAGE_SIZE);
        try (RangeHttpServer server = new RangeHttpServer(content)) {
            LargeFileHttp file = new LargeFileHttp(server.toURL());
            ByteBuffer expected = ByteBuffer.wrap(content).order(ByteOrder.LITTLE_ENDIAN);
            assertEquals(expected.getInt(PAGE_SIZE - 2), file.getInt(PAGE_SIZE - 2));
            assertEquals(expected.getLong(PAGE_SIZE - 3), file.getLong(PAGE_SIZE - 3));
            assertEquals(expected.getDouble(PAGE_SIZE - 7), file.getDouble(PAGE_SIZE - 7), 0.0);
            // Ending exactly at the boundary stays on the first page
            assertEquals(expected.getLong(PAGE_SIZE - 8), file.getLong(PAGE_SIZE - 8));
        }
    }

    private static void assertBytes(byte[] expected, int offset, int len, LargeFile file) {
        MutableLong pos = new MutableLong();
        MemorySegment seg = file.getBytes(offset, len, pos);
        byte[] actual = new byte[len];
        MemorySegment.copy(seg, ValueLayout.JAVA_BYTE, pos.v, actual, 0, len);
        byte[] expectedRange = new byte[len];
        System.arraycopy(expected, offset, expectedRange, 0, len);
        assertArrayEquals(expectedRange, actual);
    }

    private static byte[] createContent(int len) {
        byte[] content = new byte[len];
        for (int i = 0; i < len; i++) {
            // Period 251 does not divide the page size, so a page read at the wrong offset shows
            content[i] = (byte) (i % 251);
        }
        return content;
    }

}
