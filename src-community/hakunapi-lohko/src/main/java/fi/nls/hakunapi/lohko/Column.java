package fi.nls.hakunapi.lohko;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import fi.nls.hakunapi.core.property.HakunaPropertyType;

/**
 * The values of one property, or the ids, of the features of a block.
 */
final class Column {

    enum Type {
        BOOL, I32, I64, F64, TEXT, JSON;

        final String name = name().toLowerCase(java.util.Locale.ROOT);

        static Type of(HakunaPropertyType type) {
            return switch (type) {
            case BOOLEAN -> BOOL;
            case INT -> I32;
            case LONG -> I64;
            case FLOAT, DOUBLE -> F64;
            case STRING, UUID, DATE, TIMESTAMP, TIMESTAMPTZ -> TEXT;
            case JSON, ARRAY, GEOMETRY -> JSON;
            };
        }
    }

    static final int VALUES = 0;
    static final int WORDS = 1;
    static final int DIFFERENCES = 2;

    /** Differences of numbers up to this, zigzagged, are exact also as 64-bit floats, which is what JavaScript has. */
    private static final long EXACT = 1L << 51;
    private static final int SLOTS = 2048; // more than twice the words there can be

    final String name;
    final Type type;
    /** Has the property been written at all? Those that were not asked for are not. */
    boolean present;

    private final Bytes data = new Bytes(256);
    private final long[] nulls = new long[(LohkoWriter.BLOCK + 63) / 64];
    private boolean anyNull;
    private int count;

    // The lengths of texts, and the different ones: which one each value is, where its first one is in data
    private int[] lengths;
    private short[] index;
    private short[] slots;
    private int[] wordHash;
    private int[] wordStart;
    private int[] wordLength;
    private int words;
    private boolean repeats;

    Column(String name, Type type) {
        this.name = name;
        this.type = type;
        if (type == Type.TEXT || type == Type.JSON) {
            lengths = new int[16];
            repeats = type == Type.TEXT;
        }
    }

    /** Nulls for the features before {@code feature} that have no value. false = this feature has one already. */
    private boolean at(int feature) {
        present = true;
        while (count < feature) {
            setNull();
        }
        return count == feature;
    }

    void writeNull(int feature) {
        if (at(feature)) {
            setNull();
        }
    }

    private void setNull() {
        nulls[count >> 6] |= 1L << (count & 63);
        anyNull = true;
        switch (type) {
        case BOOL -> data.write(0);
        case I32 -> data.int32(0);
        case I64, F64 -> data.int64(0);
        case TEXT, JSON -> length(0, repeats ? word(0, data.n, 0) : 0);
        }
        count++;
    }

    void write(int feature, boolean v) {
        switch (type) {
        case BOOL -> {
            if (at(feature)) {
                data.write(v ? 1 : 0);
                count++;
            }
        }
        case TEXT, JSON -> write(feature, Boolean.toString(v));
        default -> throw wrong("a boolean");
        }
    }

    void write(int feature, long v) {
        if (type == Type.TEXT || type == Type.JSON) {
            write(feature, Long.toString(v));
            return;
        }
        if (type == Type.BOOL || type == Type.I32 && v != (int) v || type == Type.F64 && v != (long) (double) v) {
            throw wrong("the integer " + v);
        }
        if (at(feature)) {
            switch (type) {
            case I32 -> data.int32((int) v);
            case F64 -> data.int64(Double.doubleToRawLongBits(v));
            default -> data.int64(v);
            }
            count++;
        }
    }

    /** @param v finite */
    void write(int feature, double v) {
        switch (type) {
        case F64 -> {
            if (at(feature)) {
                data.int64(Double.doubleToRawLongBits(v));
                count++;
            }
        }
        case TEXT, JSON -> write(feature, v == (long) v ? Long.toString((long) v) : Double.toString(v));
        default -> throw wrong("the number " + v);
        }
    }

    void write(int feature, String v) {
        if (type != Type.TEXT && type != Type.JSON) {
            throw wrong("a text");
        }
        byte[] utf8 = v.getBytes(StandardCharsets.UTF_8);
        write(feature, utf8, 0, utf8.length, repeats ? v.hashCode() : 0);
    }

    void writeUTF8(int feature, byte[] utf8, int off, int len) {
        if (type != Type.TEXT && type != Type.JSON) {
            throw wrong("JSON");
        }
        // The same hash as of a String is not needed, only the same for the same bytes: such a column has either
        repeats = false;
        write(feature, utf8, off, len, 0);
    }

    private void write(int feature, byte[] utf8, int off, int len, int hash) {
        if (at(feature)) {
            int start = data.n;
            data.write(utf8, off, len);
            length(len, repeats ? word(hash, start, len) : 0);
            count++;
        }
    }

    private void length(int len, int word) {
        if (count == lengths.length) {
            lengths = Arrays.copyOf(lengths, Math.min(LohkoWriter.BLOCK, count * 4));
            if (index != null) {
                index = Arrays.copyOf(index, lengths.length);
            }
        }
        lengths[count] = len;
        if (repeats) {
            index[count] = (short) word;
        }
    }

    /** Which of the different texts the {@code len} bytes at {@code start} are. Stops counting when a list cannot pay. */
    private int word(int hash, int start, int len) {
        if (slots == null) {
            slots = new short[SLOTS];
            index = new short[lengths.length];
            wordHash = new int[LohkoWriter.BLOCK / 2];
            wordStart = new int[LohkoWriter.BLOCK / 2];
            wordLength = new int[LohkoWriter.BLOCK / 2];
        }
        for (int s = (hash ^ hash >>> 15) & SLOTS - 1;; s = s + 1 & SLOTS - 1) {
            int w = slots[s] - 1;
            if (w < 0) {
                if (words == wordHash.length) {
                    repeats = false;
                    return 0;
                }
                wordHash[words] = hash;
                wordStart[words] = start;
                wordLength[words] = len;
                slots[s] = (short) ++words;
                return words - 1;
            }
            if (wordHash[w] == hash && wordLength[w] == len
                    && Arrays.equals(data.b, wordStart[w], wordStart[w] + len, data.b, start, start + len)) {
                return w;
            }
        }
    }

    private IllegalStateException wrong(String value) {
        return new IllegalStateException("Property " + name + " is " + type.name + " in the schema but was given " + value);
    }

    /** Bytes of texts so far, for the size of the block. */
    int textBytes() {
        return lengths == null ? 0 : data.n;
    }

    /**
     * Writes the section of a block of {@code features} and empties this for the next one. {@code out.n} is at a multiple of 8.
     *
     * @param ids of features in some order, often growing
     */
    void section(Bytes out, int features, boolean ids) {
        if (count < features) {
            writeNull(features - 1);
        }
        int start = out.n;
        boolean list = repeats && lengths != null && words * 2 <= count;
        boolean differences = ids && type == Type.I64 && small();
        out.write(list ? WORDS : differences ? DIFFERENCES : VALUES);
        out.write(anyNull ? 1 : 0);
        out.int16(0);
        out.int32(lengths == null ? 0 : list ? words : count);
        if (anyNull) {
            for (int i = 0; i < count; i += 64) {
                out.int64(nulls[i >> 6]);
            }
        }
        if (differences) {
            long before = 0;
            for (int i = 0; i < data.n; i += 8) {
                long v = data.getInt64(i);
                out.difference(v - before);
                before = v;
            }
        } else if (list) {
            for (int i = 0; i < count; i++) {
                out.int16(index[i]);
            }
            out.pad(start);
            for (int i = 0; i < words; i++) {
                out.int32(wordLength[i]);
            }
            for (int i = 0; i < words; i++) {
                out.write(data.b, wordStart[i], wordLength[i]);
            }
        } else {
            for (int i = 0; lengths != null && i < count; i++) {
                out.int32(lengths[i]);
            }
            out.write(data.b, 0, data.n);
        }

        data.n = 0;
        count = 0;
        Arrays.fill(nulls, 0);
        anyNull = false;
        if (words > 0) {
            Arrays.fill(slots, (short) 0);
            words = 0;
        }
        repeats = type == Type.TEXT;
    }

    private boolean small() {
        for (int i = 0; i < data.n; i += 8) {
            long v = data.getInt64(i);
            if (v < -EXACT || v > EXACT) {
                return false;
            }
        }
        return true;
    }

}
