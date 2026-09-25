package fi.nls.hakunapi.bytes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;

import org.junit.Test;

public class SegmentViewsTest {

    @Test
    public void test() throws Exception {
        SegmentViews views = new SegmentViews();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment[] segs = new MemorySegment[17];
            ByteBuffer[] first = new ByteBuffer[segs.length];
            for (int i = 0; i < segs.length; i++) {
                segs[i] = arena.allocate(100 + i);
            }
            for (int i = 0; i < 16; i++) {
                first[i] = views.view(segs[i]);
                assertEquals(100 + i, first[i].capacity());
            }
            // Taking turns keeps every view
            for (int i = 0; i < 16; i++) {
                assertSame(first[i], views.view(segs[i]));
            }
            // A 17th replaces the oldest
            views.view(segs[16]);
            assertNotSame(first[0], views.view(segs[0]));
        }
    }

}
