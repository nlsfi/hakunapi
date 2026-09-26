package fi.nls.hakunapi.simple.duckdb.capi;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;

/**
 * Reads values out of a data chunk's vectors by address. The addresses come from
 * duckdb_vector_get_data / duckdb_vector_get_validity and are valid until the chunk is destroyed.
 */
public final class DuckDBVectors {

    /**
     * All of memory, so a vector is read by absolute address without a segment per vector.
     * Bounds are DuckDB's: a chunk's vectors hold exactly duckdb_data_chunk_get_size rows.
     */
    public static final MemorySegment ALL = MemorySegment.NULL.reinterpret(Long.MAX_VALUE);

    private DuckDBVectors() {
        // Block init
    }

    /**
     * A validity mask is a uint64_t per 64 rows, bit set = valid. A NULL mask means all valid.
     */
    public static boolean isValid(long validity, int row) {
        if (validity == 0) {
            return true;
        }
        long entry = ALL.get(ValueLayout.JAVA_LONG, validity + ((row >>> 6) << 3));
        return ((entry >>> (row & 63)) & 1) != 0;
    }

    /**
     * duckdb_string_t: uint32_t length, then either the bytes inline (length <= 12) or a four
     * byte prefix and a pointer to the bytes.
     */
    public static int getStringLength(long data, int row) {
        return ALL.get(ValueLayout.JAVA_INT, data + (long) row * DuckDBLibrary.STRING_T_SIZE);
    }

    public static long getStringAddress(long data, int row, int length) {
        long s = data + (long) row * DuckDBLibrary.STRING_T_SIZE;
        if (length <= DuckDBLibrary.STRING_T_INLINE_LENGTH) {
            return s + 4;
        }
        return ALL.get(ValueLayout.JAVA_LONG, s + 8);
    }

    public static void copy(long address, byte[] dst, int off, int len) {
        MemorySegment.copy(ALL, ValueLayout.JAVA_BYTE, address, dst, off, len);
    }

    public static byte[] getBytes(long data, int row) {
        int length = getStringLength(data, row);
        byte[] b = new byte[length];
        copy(getStringAddress(data, row, length), b, 0, length);
        return b;
    }

    public static String getString(long data, int row) {
        return new String(getBytes(data, row), StandardCharsets.UTF_8);
    }

}
