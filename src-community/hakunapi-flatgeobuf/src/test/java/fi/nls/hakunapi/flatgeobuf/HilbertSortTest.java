package fi.nls.hakunapi.flatgeobuf;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import org.junit.Test;

public class HilbertSortTest {

    @Test
    public void testSort() throws Exception {
        // One chunk
        testSort(1000, 1000, 128, false);
        testSort(1, 1000, 128, false);
        // One merge
        testSort(1000, 300, 128, true);
        // Many merge passes, ending in either file
        testSort(1000, 7, 3, true);
        testSort(1000, 7, 4, true);
        testSort(1000, 10, 2, true);
        testSort(1001, 10, 10, true);
    }

    private static void testSort(int n, int chunk, int fanIn, boolean merges) throws Exception {
        Random r = new Random(n * 31 + chunk * 7 + fanIn);
        double[][] boxes = new double[n][];
        for (int i = 0; i < n; i++) {
            if (i % 50 == 3) {
                double inf = Double.POSITIVE_INFINITY;
                boxes[i] = new double[] { inf, inf, -inf, -inf };
            } else if (i % 5 == 0) {
                // The same few centres, for ties in the Hilbert value
                double x = 10 * r.nextInt(3);
                boxes[i] = new double[] { x, x, x, x };
            } else {
                double x = r.nextDouble() * 1000;
                double y = r.nextDouble() * 500;
                boxes[i] = new double[] { x, y, x + r.nextDouble() * 10, y + r.nextDouble() * 10 };
            }
        }
        double[] extent = { 0, 0, 1010, 510 };

        Path itemsPath = Files.createTempFile("items", ".tmp");
        Path scratchPath = Files.createTempFile("scratch", ".tmp");
        try (FileChannel items = FileChannel.open(itemsPath, StandardOpenOption.READ, StandardOpenOption.WRITE);
                FileChannel scratch = FileChannel.open(scratchPath, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            RecordWriter w = new RecordWriter(FlatgeobufItem.LEN, 16);
            w.reset(items, 0);
            for (int i = 0; i < n; i++) {
                double[] b = boxes[i];
                FlatgeobufItem.set(w.buf, w.next(), b[0], b[1], b[2], b[3], 100L * i, i + 1);
            }
            w.flush();

            HilbertSort sort = new HilbertSort(chunk, fanIn);
            assertEquals(merges, sort.needsScratch(n));
            FileChannel sorted = sort.sort(items, merges ? scratch : null, n, extent);
            if (!merges) {
                assertSame(items, sorted);
            }

            List<long[]> expected = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                double[] b = boxes[i];
                int h = PackedRTree.hilbert(b[0], b[1], b[2], b[3], 0, 0, 1010, 510);
                expected.add(new long[] { Integer.toUnsignedLong(h), 100L * i, i + 1 });
            }
            expected.sort(Comparator.<long[]> comparingLong(e -> -e[0]).thenComparingLong(e -> e[1]));

            RecordReader reader = new RecordReader(FlatgeobufItem.LEN, 5);
            reader.reset(sorted, 0, n);
            for (long[] e : expected) {
                assertTrue(reader.next());
                long[] actual = {
                        Integer.toUnsignedLong(FlatgeobufItem.getHilbert(reader.buf, reader.p)),
                        FlatgeobufItem.getOffset(reader.buf, reader.p),
                        FlatgeobufItem.getLength(reader.buf, reader.p) };
                assertArrayEquals(e, actual);
                double[] b = boxes[(int) (e[1] / 100)];
                assertEquals(b[0], FlatgeobufItem.getMinX(reader.buf, reader.p), 0.0);
                assertEquals(b[3], FlatgeobufItem.getMaxY(reader.buf, reader.p), 0.0);
            }
            assertFalse(reader.next());
        } finally {
            Files.delete(itemsPath);
            Files.delete(scratchPath);
        }
    }

}
