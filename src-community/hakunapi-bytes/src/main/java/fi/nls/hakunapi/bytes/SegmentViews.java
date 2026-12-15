package fi.nls.hakunapi.bytes;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;

/**
 * ByteBuffer views of the last segments a reader was given, for the channel and
 * Inflater APIs that take no MemorySegment. Several windows share one reader and
 * take turns, so one view of the last segment would be replaced on every read.
 * Not thread-safe.
 */
public class SegmentViews {

    /**
     * An index walk has a window per level, and a stream one more for its features
     */
    private static final int SLOTS = 16;

    private final MemorySegment[] segments = new MemorySegment[SLOTS];
    private final ByteBuffer[] views = new ByteBuffer[SLOTS];
    private int nextSlot;

    /**
     * The view of the whole of seg, at most 2 GB, positioned and limited by the caller
     */
    public ByteBuffer view(MemorySegment seg) {
        for (int i = 0; i < SLOTS; i++) {
            if (segments[i] == seg) {
                return views[i];
            }
        }
        int i = nextSlot;
        nextSlot = (i + 1) % SLOTS;
        segments[i] = seg;
        views[i] = seg.asByteBuffer();
        return views[i];
    }

}
