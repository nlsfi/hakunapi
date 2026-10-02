package fi.nls.hakunapi.flatgeobuf;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;

/**
 * The spill record of one feature on its way into the index: its bbox, where it
 * is in the features temp file, and its Hilbert value once that is known.
 * Fixed length, so the records of a file are addressed by index.
 */
public final class FlatgeobufItem {

    public static final int LEN = 48;

    private static final int MIN_X = 0;
    private static final int MIN_Y = 8;
    private static final int MAX_X = 16;
    private static final int MAX_Y = 24;
    // Size prefix of the feature in the features temp file
    private static final int OFFSET = 32;
    // With the size prefix
    private static final int LENGTH = 40;
    private static final int HILBERT = 44;

    private static final VarHandle INT = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.nativeOrder());
    private static final VarHandle LONG = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.nativeOrder());
    private static final VarHandle DOUBLE = MethodHandles.byteArrayViewVarHandle(double[].class, ByteOrder.nativeOrder());

    private FlatgeobufItem() {
        // Block init
    }

    public static void set(byte[] b, int p, double minX, double minY, double maxX, double maxY, long offset, int length) {
        DOUBLE.set(b, p + MIN_X, minX);
        DOUBLE.set(b, p + MIN_Y, minY);
        DOUBLE.set(b, p + MAX_X, maxX);
        DOUBLE.set(b, p + MAX_Y, maxY);
        LONG.set(b, p + OFFSET, offset);
        INT.set(b, p + LENGTH, length);
        INT.set(b, p + HILBERT, 0);
    }

    public static double getMinX(byte[] b, int p) {
        return (double) DOUBLE.get(b, p + MIN_X);
    }

    public static double getMinY(byte[] b, int p) {
        return (double) DOUBLE.get(b, p + MIN_Y);
    }

    public static double getMaxX(byte[] b, int p) {
        return (double) DOUBLE.get(b, p + MAX_X);
    }

    public static double getMaxY(byte[] b, int p) {
        return (double) DOUBLE.get(b, p + MAX_Y);
    }

    public static long getOffset(byte[] b, int p) {
        return (long) LONG.get(b, p + OFFSET);
    }

    public static int getLength(byte[] b, int p) {
        return (int) INT.get(b, p + LENGTH);
    }

    /**
     * @return the Hilbert value, unsigned
     */
    public static int getHilbert(byte[] b, int p) {
        return (int) INT.get(b, p + HILBERT);
    }

    public static void setHilbert(byte[] b, int p, int h) {
        INT.set(b, p + HILBERT, h);
    }

}
