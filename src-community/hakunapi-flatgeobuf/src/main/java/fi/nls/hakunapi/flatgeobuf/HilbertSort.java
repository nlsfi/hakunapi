package fi.nls.hakunapi.flatgeobuf;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.Arrays;

/**
 * External sort of a file of {@link FlatgeobufItem}s into packed R-tree order:
 * Hilbert value descending, as the reference sorts, then offset ascending so that
 * the order is deterministic.
 *
 * <p>Pass 0 sorts chunks of {@link #CHUNK} items in memory and writes each back in
 * place as a run. Merge passes then merge up to {@link #FAN_IN} adjacent runs at a
 * time into the scratch file, at the same positions, and swap the files, until
 * one run is left. Memory is bounded by the chunk and the merge buffers, whatever
 * the number of items.
 */
public class HilbertSort {

    public static final int CHUNK = 1 << 18;
    public static final int FAN_IN = 128;
    // Read buffer per run being merged
    private static final int MERGE_BUF = 32 * 1024;
    private static final int WRITE_BUF = 64 * 1024;

    private final int chunk;
    private final int fanIn;

    public HilbertSort() {
        this(CHUNK, FAN_IN);
    }

    protected HilbertSort(int chunk, int fanIn) {
        this.chunk = chunk;
        this.fanIn = fanIn;
    }

    /**
     * @return whether sorting n items needs the scratch file
     */
    public boolean needsScratch(long n) {
        return n > chunk;
    }

    /**
     * @param extent minX, minY, maxX, maxY of the items, infinite if none has a bbox
     * @param scratch for the merges, may be null unless {@link #needsScratch(long)}
     * @return the file the sorted items are in, items or scratch
     */
    public FileChannel sort(FileChannel items, FileChannel scratch, long n, double[] extent) throws IOException {
        sortChunks(items, n, extent);
        FileChannel src = items;
        FileChannel dst = scratch;
        RecordWriter w = null;
        RecordReader[] readers = null;
        for (long run = chunk; run < n; run *= fanIn) {
            if (readers == null) {
                w = new RecordWriter(FlatgeobufItem.LEN, WRITE_BUF / FlatgeobufItem.LEN);
                readers = new RecordReader[(int) Math.min(fanIn, (n + run - 1) / run)];
                for (int i = 0; i < readers.length; i++) {
                    readers[i] = new RecordReader(FlatgeobufItem.LEN, MERGE_BUF / FlatgeobufItem.LEN);
                }
            }
            long group = run * fanIn;
            for (long start = 0; start < n; start += group) {
                merge(src, dst, readers, w, start, Math.min(start + group, n), run);
            }
            FileChannel tmp = src;
            src = dst;
            dst = tmp;
        }
        return src;
    }

    private void sortChunks(FileChannel items, long n, double[] extent) throws IOException {
        final double extentMinX = extent[0];
        final double extentMinY = extent[1];
        final double width = extent[2] - extent[0];
        final double height = extent[3] - extent[1];

        int cap = (int) Math.min(n, chunk);
        byte[] buf = new byte[cap * FlatgeobufItem.LEN];
        ByteBuffer bb = ByteBuffer.wrap(buf);
        long[] keys = new long[cap];
        RecordWriter w = new RecordWriter(FlatgeobufItem.LEN, Math.min(cap, WRITE_BUF / FlatgeobufItem.LEN));
        for (long start = 0; start < n; start += chunk) {
            int k = (int) Math.min(chunk, n - start);
            bb.clear().limit(k * FlatgeobufItem.LEN);
            RecordReader.readFully(items, bb, start * FlatgeobufItem.LEN);
            for (int i = 0, p = 0; i < k; i++, p += FlatgeobufItem.LEN) {
                int h = PackedRTree.hilbert(
                        FlatgeobufItem.getMinX(buf, p), FlatgeobufItem.getMinY(buf, p),
                        FlatgeobufItem.getMaxX(buf, p), FlatgeobufItem.getMaxY(buf, p),
                        extentMinX, extentMinY, width, height);
                FlatgeobufItem.setHilbert(buf, p, h);
                // ~h unsigned ascending is h descending, flipping the sign bit makes it a
                // signed comparison. The index below keeps the chunk's (offset) order on ties
                keys[i] = ((long) (~h ^ Integer.MIN_VALUE) << 32) | i;
            }
            Arrays.sort(keys, 0, k);
            // The whole chunk is in buf, so it can be written back in place
            w.reset(items, start);
            for (int i = 0; i < k; i++) {
                int src = (int) keys[i] * FlatgeobufItem.LEN;
                System.arraycopy(buf, src, w.buf, w.next(), FlatgeobufItem.LEN);
            }
            w.flush();
        }
    }

    /**
     * Merges the runs of length run in [start, end) of src into the same range of dst
     */
    private void merge(FileChannel src, FileChannel dst, RecordReader[] readers, RecordWriter w,
            long start, long end, long run) throws IOException {
        int k = 0;
        for (long s = start; s < end; s += run) {
            RecordReader r = readers[k];
            r.reset(src, s, Math.min(s + run, end));
            if (r.next()) {
                k++;
            }
        }
        // readers[0, k) as a binary heap, the first in sort order on top
        for (int i = k / 2 - 1; i >= 0; i--) {
            siftDown(readers, i, k);
        }
        w.reset(dst, start);
        while (k > 0) {
            RecordReader top = readers[0];
            System.arraycopy(top.buf, top.p, w.buf, w.next(), FlatgeobufItem.LEN);
            if (!top.next()) {
                // Keep the exhausted reader for the next merge, past the heap
                readers[0] = readers[--k];
                readers[k] = top;
            }
            siftDown(readers, 0, k);
        }
        w.flush();
    }

    private static void siftDown(RecordReader[] heap, int i, int k) {
        RecordReader r = heap[i];
        while (true) {
            int c = 2 * i + 1;
            if (c >= k) {
                break;
            }
            if (c + 1 < k && before(heap[c + 1], heap[c])) {
                c++;
            }
            if (!before(heap[c], r)) {
                break;
            }
            heap[i] = heap[c];
            i = c;
        }
        heap[i] = r;
    }

    private static boolean before(RecordReader a, RecordReader b) {
        int ha = FlatgeobufItem.getHilbert(a.buf, a.p);
        int hb = FlatgeobufItem.getHilbert(b.buf, b.p);
        if (ha != hb) {
            return Integer.compareUnsigned(ha, hb) > 0;
        }
        return FlatgeobufItem.getOffset(a.buf, a.p) < FlatgeobufItem.getOffset(b.buf, b.p);
    }

}
