package fi.nls.hakunapi.flatgeobuf;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;

/**
 * Layout and sort order of the packed Hilbert R-tree, see PackedRTree in
 * https://github.com/flatgeobuf/flatgeobuf/blob/master/src/cpp/packedrtree.cpp
 *
 * <p>Nodes are minX, minY, maxX, maxY (double) and offset (uint64), stored
 * top-down: the root first, the leaves last. A leaf's offset is its feature's
 * offset from the start of the features, an inner node's the index of its first
 * child. A node has nodeSize consecutive children of the level below, the last
 * node of a level fewer.
 */
public final class PackedRTree {

    public static final int DEFAULT_NODE_SIZE = 16;

    public static final int NODE_ITEM_LEN = 8 * 4 + 8;
    public static final int NODE_MIN_X = 0;
    public static final int NODE_MIN_Y = 8;
    public static final int NODE_MAX_X = 16;
    public static final int NODE_MAX_Y = 24;
    public static final int NODE_OFFSET = 32;

    private static final int HILBERT_MAX = (1 << 16) - 1;

    private static final VarHandle LONG_LE = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle DOUBLE_LE = MethodHandles.byteArrayViewVarHandle(double[].class, ByteOrder.LITTLE_ENDIAN);

    private PackedRTree() {
        // Block init
    }

    /**
     * @return the number of nodes per level, leaves first; a single item has a root too
     */
    public static long[] levelNumNodes(long numItems, int nodeSize) {
        if (nodeSize < 2) {
            throw new IllegalArgumentException("Node size must be at least 2");
        }
        if (numItems < 1) {
            throw new IllegalArgumentException("Number of items must be greater than 0");
        }
        int levels = 1;
        long n = numItems;
        do {
            n = (n + nodeSize - 1) / nodeSize;
            levels++;
        } while (n != 1);

        long[] numNodes = new long[levels];
        n = numItems;
        numNodes[0] = n;
        for (int l = 1; l < levels; l++) {
            n = (n + nodeSize - 1) / nodeSize;
            numNodes[l] = n;
        }
        return numNodes;
    }

    /**
     * @return the index of the first node of each level, leaves first, in storage order
     */
    public static long[] levelStarts(long[] levelNumNodes) {
        long[] starts = new long[levelNumNodes.length];
        long start = 0;
        for (int l = levelNumNodes.length - 1; l >= 0; l--) {
            starts[l] = start;
            start += levelNumNodes[l];
        }
        return starts;
    }

    public static long numNodes(long[] levelNumNodes) {
        long n = 0;
        for (long k : levelNumNodes) {
            n += k;
        }
        return n;
    }

    public static void setNode(byte[] b, int p, double minX, double minY, double maxX, double maxY, long offset) {
        DOUBLE_LE.set(b, p + NODE_MIN_X, minX);
        DOUBLE_LE.set(b, p + NODE_MIN_Y, minY);
        DOUBLE_LE.set(b, p + NODE_MAX_X, maxX);
        DOUBLE_LE.set(b, p + NODE_MAX_Y, maxY);
        LONG_LE.set(b, p + NODE_OFFSET, offset);
    }

    /**
     * Hilbert value of the bbox centre on a 2^16 x 2^16 grid over the extent.
     * Unsigned, the reference sorts by it descending. The empty bbox (infinite)
     * has a NaN centre, which casts to 0.
     *
     * @param width of the extent, 0 or less puts every x at 0
     */
    public static int hilbert(double minX, double minY, double maxX, double maxY,
            double extentMinX, double extentMinY, double width, double height) {
        int x = width > 0.0 ? (int) Math.floor(HILBERT_MAX * ((minX + maxX) / 2 - extentMinX) / width) : 0;
        int y = height > 0.0 ? (int) Math.floor(HILBERT_MAX * ((minY + maxY) / 2 - extentMinY) / height) : 0;
        return hilbert(x, y);
    }

    /**
     * Hilbert curve index of x, y in [0, 2^16), based on the public domain code at
     * https://github.com/rawrunprotected/hilbert_curves as in the reference
     */
    public static int hilbert(int x, int y) {
        int a = x ^ y;
        int b = 0xFFFF ^ a;
        int c = 0xFFFF ^ (x | y);
        int d = x & (y ^ 0xFFFF);

        int A = a | (b >>> 1);
        int B = (a >>> 1) ^ a;
        int C = ((c >>> 1) ^ (b & (d >>> 1))) ^ c;
        int D = ((a & (c >>> 1)) ^ (d >>> 1)) ^ d;

        a = A;
        b = B;
        c = C;
        d = D;
        A = ((a & (a >>> 2)) ^ (b & (b >>> 2)));
        B = ((a & (b >>> 2)) ^ (b & ((a ^ b) >>> 2)));
        C ^= ((a & (c >>> 2)) ^ (b & (d >>> 2)));
        D ^= ((b & (c >>> 2)) ^ ((a ^ b) & (d >>> 2)));

        a = A;
        b = B;
        c = C;
        d = D;
        A = ((a & (a >>> 4)) ^ (b & (b >>> 4)));
        B = ((a & (b >>> 4)) ^ (b & ((a ^ b) >>> 4)));
        C ^= ((a & (c >>> 4)) ^ (b & (d >>> 4)));
        D ^= ((b & (c >>> 4)) ^ ((a ^ b) & (d >>> 4)));

        a = A;
        b = B;
        c = C;
        d = D;
        C ^= ((a & (c >>> 8)) ^ (b & (d >>> 8)));
        D ^= ((b & (c >>> 8)) ^ ((a ^ b) & (d >>> 8)));

        a = C ^ (C >>> 1);
        b = D ^ (D >>> 1);

        int i0 = x ^ y;
        int i1 = b | (0xFFFF ^ (i0 | a));

        i0 = (i0 | (i0 << 8)) & 0x00FF00FF;
        i0 = (i0 | (i0 << 4)) & 0x0F0F0F0F;
        i0 = (i0 | (i0 << 2)) & 0x33333333;
        i0 = (i0 | (i0 << 1)) & 0x55555555;

        i1 = (i1 | (i1 << 8)) & 0x00FF00FF;
        i1 = (i1 | (i1 << 4)) & 0x0F0F0F0F;
        i1 = (i1 | (i1 << 2)) & 0x33333333;
        i1 = (i1 | (i1 << 1)) & 0x55555555;

        return (i1 << 1) | i0;
    }

}
