package fi.nls.hakunapi.lohko;

import java.io.OutputStream;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * Bytes that grow, little-endian. The array is kept when emptied, so that the next block is written into the same one.
 */
final class Bytes extends OutputStream {

    private static final VarHandle SHORT = MethodHandles.byteArrayViewVarHandle(short[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle INT = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle LONG = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);

    byte[] b;
    int n;

    Bytes(int size) {
        b = new byte[size];
    }

    /** Makes room for {@code more} bytes after the ones there are. */
    byte[] room(int more) {
        if (b.length - n < more) {
            long need = (long) n + more;
            if (need > Integer.MAX_VALUE - 8) {
                throw new IllegalStateException("A block would be larger than 2 GB");
            }
            b = Arrays.copyOf(b, (int) Math.min(Integer.MAX_VALUE - 8, Math.max(need, b.length * 2L)));
        }
        return b;
    }

    @Override
    public void write(int v) {
        room(1)[n++] = (byte) v;
    }

    @Override
    public void write(byte[] from, int off, int len) {
        System.arraycopy(from, off, room(len), n, len);
        n += len;
    }

    void int16(int v) {
        SHORT.set(room(2), n, (short) v);
        n += 2;
    }

    void int32(int v) {
        INT.set(room(4), n, v);
        n += 4;
    }

    void int64(long v) {
        LONG.set(room(8), n, v);
        n += 8;
    }

    void setInt32(int at, int v) {
        INT.set(b, at, v);
    }

    int getInt32(int at) {
        return (int) INT.get(b, at);
    }

    long getInt64(int at) {
        return (long) LONG.get(b, at);
    }

    /** Unsigned LEB128. */
    void varint(long v) {
        byte[] a = room(10);
        int i = n;
        while ((v & ~0x7FL) != 0) {
            a[i++] = (byte) (v | 0x80);
            v >>>= 7;
        }
        a[i++] = (byte) v;
        n = i;
    }

    /** Zigzag, so that small negative numbers are short too. */
    void difference(long v) {
        varint((v << 1) ^ (v >> 63));
    }

    /** Zeros up to the next multiple of 8 counted from {@code start}. */
    void pad(int start) {
        int more = -(n - start) & 7;
        Arrays.fill(room(more), n, n + more, (byte) 0);
        n += more;
    }

}
