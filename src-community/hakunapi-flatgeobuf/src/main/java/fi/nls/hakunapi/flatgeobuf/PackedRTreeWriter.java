package fi.nls.hakunapi.flatgeobuf;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.Arrays;

/**
 * Writes the packed R-tree and the features of the {@link FlatgeobufItem}s
 * {@link HilbertSort} has sorted.
 *
 * <p>The levels above the leaves come first in the file but depend on all the
 * leaves, so they are built in one pass over the sorted items into a nodes file,
 * each level through a buffer of its own, with one node per level being
 * accumulated. The leaves are then made on the way out from a second pass, and
 * the features copied from a third. Nothing is held per item.
 */
public class PackedRTreeWriter {

    // Read buffer for the sorted items, write buffer of a level
    private static final int ITEM_BUF = 64 * 1024 / FlatgeobufItem.LEN;
    private static final int NODE_BUF = 64 * 1024 / PackedRTree.NODE_ITEM_LEN;
    private static final int OUT_BUF = 64 * 1024;
    // Features are read into a buffer of this size at a time, see writeFeatures
    private static final int BATCH = 8 * 1024 * 1024;

    private final long numItems;
    private final int nodeSize;
    private final int batch;
    private final long[] levelNumNodes;
    private final long[] levelStarts;

    // One node per level above the leaves being accumulated, bbox and number of children
    private double[] acc;
    private int[] children;
    private long[] written;
    private RecordWriter[] levels;

    public PackedRTreeWriter(long numItems, int nodeSize) {
        this(numItems, nodeSize, BATCH);
    }

    protected PackedRTreeWriter(long numItems, int nodeSize, int batch) {
        this.numItems = numItems;
        this.nodeSize = nodeSize;
        this.batch = batch;
        this.levelNumNodes = PackedRTree.levelNumNodes(numItems, nodeSize);
        this.levelStarts = PackedRTree.levelStarts(levelNumNodes);
    }

    /**
     * Writes the nodes above the leaves into nodes, at their index in the tree
     */
    public void writeUpperLevels(FileChannel sorted, FileChannel nodes) throws IOException {
        int n = levelNumNodes.length;
        acc = new double[4 * n];
        children = new int[n];
        written = new long[n];
        levels = new RecordWriter[n];
        for (int l = 1; l < n; l++) {
            levels[l] = new RecordWriter(PackedRTree.NODE_ITEM_LEN, (int) Math.min(levelNumNodes[l], NODE_BUF));
            levels[l].reset(nodes, levelStarts[l]);
        }

        RecordReader r = new RecordReader(FlatgeobufItem.LEN, (int) Math.min(numItems, ITEM_BUF));
        r.reset(sorted, 0, numItems);
        while (r.next()) {
            add(1, FlatgeobufItem.getMinX(r.buf, r.p), FlatgeobufItem.getMinY(r.buf, r.p),
                    FlatgeobufItem.getMaxX(r.buf, r.p), FlatgeobufItem.getMaxY(r.buf, r.p));
        }
        // The last node of each level, bottom up, as each may complete the one above
        for (int l = 1; l < n; l++) {
            if (children[l] > 0) {
                emit(l);
            }
        }
        for (int l = 1; l < n; l++) {
            levels[l].flush();
            if (written[l] != levelNumNodes[l]) {
                throw new IllegalStateException("Level " + l + " has " + written[l] + " nodes, expected " + levelNumNodes[l]);
            }
        }
    }

    /**
     * Writes the tree to out: the nodes above the leaves from nodes, then the
     * leaves, whose offsets are where the features will be in sorted order
     */
    public void writeIndex(FileChannel sorted, FileChannel nodes, OutputStream out) throws IOException {
        byte[] buf = new byte[OUT_BUF];
        ByteBuffer bb = ByteBuffer.wrap(buf);
        long upper = levelStarts[0] * PackedRTree.NODE_ITEM_LEN;
        for (long pos = 0; pos < upper;) {
            int n = (int) Math.min(buf.length, upper - pos);
            bb.clear().limit(n);
            RecordReader.readFully(nodes, bb, pos);
            out.write(buf, 0, n);
            pos += n;
        }

        RecordReader r = new RecordReader(FlatgeobufItem.LEN, (int) Math.min(numItems, ITEM_BUF));
        r.reset(sorted, 0, numItems);
        long offset = 0;
        int p = 0;
        while (r.next()) {
            if (p + PackedRTree.NODE_ITEM_LEN > buf.length) {
                out.write(buf, 0, p);
                p = 0;
            }
            PackedRTree.setNode(buf, p,
                    FlatgeobufItem.getMinX(r.buf, r.p), FlatgeobufItem.getMinY(r.buf, r.p),
                    FlatgeobufItem.getMaxX(r.buf, r.p), FlatgeobufItem.getMaxY(r.buf, r.p),
                    offset);
            p += PackedRTree.NODE_ITEM_LEN;
            offset += FlatgeobufItem.getLength(r.buf, r.p);
        }
        out.write(buf, 0, p);
    }

    /**
     * Copies the features from the features temp file to out in sorted order.
     * Consecutive features are gathered into a batch of up to BATCH bytes, which
     * is read in ascending temp file offset, as GDAL does: sorted order is all
     * over the temp file, and reads in file order within a batch are easier on
     * the disk when the file is no longer in the page cache.
     */
    public void writeFeatures(FileChannel sorted, FileChannel features, OutputStream out) throws IOException {
        byte[] buf = new byte[(int) Math.min(batch, features.size())];
        ByteBuffer bb = ByteBuffer.wrap(buf);
        int cap = 1024;
        long[] srcs = new long[cap];
        int[] lens = new int[cap];
        int[] dsts = new int[cap];
        long[] order = new long[cap];
        int[] byOffset = new int[cap];

        RecordReader r = new RecordReader(FlatgeobufItem.LEN, (int) Math.min(numItems, ITEM_BUF));
        r.reset(sorted, 0, numItems);
        int k = 0;
        int len = 0;
        while (true) {
            boolean more = r.next();
            int itemLen = more ? FlatgeobufItem.getLength(r.buf, r.p) : 0;
            if (k > 0 && (!more || len + itemLen > buf.length)) {
                // Rank of each feature by temp file offset, the offsets are unique
                System.arraycopy(srcs, 0, order, 0, k);
                Arrays.sort(order, 0, k);
                for (int i = 0; i < k; i++) {
                    byOffset[Arrays.binarySearch(order, 0, k, srcs[i])] = i;
                }
                for (int j = 0; j < k; j++) {
                    int i = byOffset[j];
                    bb.clear().position(dsts[i]).limit(dsts[i] + lens[i]);
                    RecordReader.readFully(features, bb, srcs[i]);
                }
                out.write(buf, 0, len);
                k = 0;
                len = 0;
            }
            if (!more) {
                break;
            }
            if (itemLen > buf.length) {
                buf = new byte[itemLen];
                bb = ByteBuffer.wrap(buf);
            }
            if (k == cap) {
                cap *= 2;
                srcs = Arrays.copyOf(srcs, cap);
                lens = Arrays.copyOf(lens, cap);
                dsts = Arrays.copyOf(dsts, cap);
                order = new long[cap];
                byOffset = new int[cap];
            }
            srcs[k] = FlatgeobufItem.getOffset(r.buf, r.p);
            lens[k] = itemLen;
            dsts[k] = len;
            len += itemLen;
            k++;
        }
    }

    public long getIndexSize() {
        return PackedRTree.numNodes(levelNumNodes) * PackedRTree.NODE_ITEM_LEN;
    }

    private void add(int l, double minX, double minY, double maxX, double maxY) throws IOException {
        int a = 4 * l;
        if (children[l] == 0) {
            acc[a] = minX;
            acc[a + 1] = minY;
            acc[a + 2] = maxX;
            acc[a + 3] = maxY;
        } else {
            if (minX < acc[a]) {
                acc[a] = minX;
            }
            if (minY < acc[a + 1]) {
                acc[a + 1] = minY;
            }
            if (maxX > acc[a + 2]) {
                acc[a + 2] = maxX;
            }
            if (maxY > acc[a + 3]) {
                acc[a + 3] = maxY;
            }
        }
        if (++children[l] == nodeSize) {
            emit(l);
        }
    }

    /**
     * Writes the node being accumulated at level l and adds it to the one above
     */
    private void emit(int l) throws IOException {
        int a = 4 * l;
        // The first child: this node's children are the next nodeSize nodes of the level below
        long offset = levelStarts[l - 1] + written[l] * nodeSize;
        RecordWriter w = levels[l];
        PackedRTree.setNode(w.buf, w.next(), acc[a], acc[a + 1], acc[a + 2], acc[a + 3], offset);
        written[l]++;
        children[l] = 0;
        if (l + 1 < levelNumNodes.length) {
            add(l + 1, acc[a], acc[a + 1], acc[a + 2], acc[a + 3]);
        }
    }

}
