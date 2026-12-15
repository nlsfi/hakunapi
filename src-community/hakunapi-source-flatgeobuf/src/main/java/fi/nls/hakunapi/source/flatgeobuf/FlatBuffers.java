package fi.nls.hakunapi.source.flatgeobuf;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Minimal flatbuffers table reader over a MemorySegment, positions are absolute
 * offsets into the segment. See https://flatbuffers.dev/internals/
 *
 * FlatGeobuf features start at arbitrary file offsets, so nothing is aligned and
 * every read uses the unaligned little-endian layouts.
 */
public final class FlatBuffers {

    public static final ValueLayout.OfShort SHORT = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    public static final ValueLayout.OfInt INT = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    public static final ValueLayout.OfLong LONG = ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    public static final ValueLayout.OfFloat FLOAT = ValueLayout.JAVA_FLOAT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    public static final ValueLayout.OfDouble DOUBLE = ValueLayout.JAVA_DOUBLE_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    private FlatBuffers() {}

    /**
     * @param pos position of a size-prefixed buffer's first byte after the size prefix
     * @return position of the root table
     */
    public static long root(MemorySegment seg, long pos) {
        return indirect(seg, pos);
    }

    /**
     * @param slot vtable slot of the field, 4 + 2 * field index
     * @return position of the field in the table, or 0 if the field is absent
     */
    public static long field(MemorySegment seg, long table, int slot) {
        long vtable = table - seg.get(INT, table);
        // Slots past the end of the vtable were added to the schema after the buffer was written
        if (slot >= Short.toUnsignedInt(seg.get(SHORT, vtable))) {
            return 0L;
        }
        int off = Short.toUnsignedInt(seg.get(SHORT, vtable + slot));
        return off == 0 ? 0L : table + off;
    }

    /**
     * Follows the uoffset stored at pos, to a table, vector or string
     */
    public static long indirect(MemorySegment seg, long pos) {
        return pos + Integer.toUnsignedLong(seg.get(INT, pos));
    }

    /**
     * @param vector position of a vector (its length), the elements start at vector + 4
     */
    public static int length(MemorySegment seg, long vector) {
        return seg.get(INT, vector);
    }

    public static String string(MemorySegment seg, long str) {
        int n = seg.get(INT, str);
        byte[] buf = new byte[n];
        MemorySegment.copy(seg, ValueLayout.JAVA_BYTE, str + 4, buf, 0, n);
        return new String(buf, StandardCharsets.UTF_8);
    }

    /**
     * @return the string field, or null if absent
     */
    public static String stringField(MemorySegment seg, long table, int slot) {
        long pos = field(seg, table, slot);
        return pos == 0 ? null : string(seg, indirect(seg, pos));
    }

    public static boolean boolField(MemorySegment seg, long table, int slot, boolean defaultValue) {
        long pos = field(seg, table, slot);
        return pos == 0 ? defaultValue : seg.get(ValueLayout.JAVA_BYTE, pos) != 0;
    }

    public static byte byteField(MemorySegment seg, long table, int slot, byte defaultValue) {
        long pos = field(seg, table, slot);
        return pos == 0 ? defaultValue : seg.get(ValueLayout.JAVA_BYTE, pos);
    }

}
