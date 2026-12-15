package fi.nls.hakunapi.flatgeobuf;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Random;

import org.junit.Test;

public class PackedRTreeWriterTest {

    @Test
    public void testIndex() throws Exception {
        int[] sizes = { 1, 2, 15, 16, 17, 255, 256, 257, 1000, 4097 };
        for (int n : sizes) {
            testIndex(n, 16);
            testIndex(n, 2);
            testIndex(n, 5);
        }
    }

    @Test
    public void testFeatures() throws Exception {
        int n = 300;
        Random r = new Random(1);
        int[] lens = new int[n];
        long[] offsets = new long[n];
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        for (int i = 0; i < n; i++) {
            // Some larger than a batch
            lens[i] = i % 97 == 0 ? 300 : 1 + r.nextInt(40);
            offsets[i] = file.size();
            for (int j = 0; j < lens[i]; j++) {
                file.write(i * 31 + j);
            }
        }
        byte[] bytes = file.toByteArray();
        // Any permutation, the writer does not sort
        int[] order = new int[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        for (int i = n - 1; i > 0; i--) {
            int j = r.nextInt(i + 1);
            int t = order[i];
            order[i] = order[j];
            order[j] = t;
        }
        ByteArrayOutputStream expected = new ByteArrayOutputStream();
        for (int i : order) {
            expected.write(bytes, (int) offsets[i], lens[i]);
        }

        Path itemsPath = Files.createTempFile("items", ".tmp");
        Path featuresPath = Files.createTempFile("features", ".tmp");
        try (FileChannel items = FileChannel.open(itemsPath, StandardOpenOption.READ, StandardOpenOption.WRITE);
                FileChannel features = FileChannel.open(featuresPath, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            features.write(ByteBuffer.wrap(bytes));
            RecordWriter w = new RecordWriter(FlatgeobufItem.LEN, 7);
            w.reset(items, 0);
            for (int i : order) {
                FlatgeobufItem.set(w.buf, w.next(), 0, 0, 1, 1, offsets[i], lens[i]);
            }
            w.flush();

            for (int batch : new int[] { 1, 50, 256, 1 << 20 }) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                new PackedRTreeWriter(n, 16, batch).writeFeatures(items, features, out);
                assertArrayEquals(expected.toByteArray(), out.toByteArray());
            }
        } finally {
            Files.delete(itemsPath);
            Files.delete(featuresPath);
        }
    }

    private static void testIndex(int n, int nodeSize) throws Exception {
        Random r = new Random(n * 13 + nodeSize);
        double[][] boxes = new double[n][];
        int[] lens = new int[n];
        for (int i = 0; i < n; i++) {
            if (i % 37 == 5) {
                double inf = Double.POSITIVE_INFINITY;
                boxes[i] = new double[] { inf, inf, -inf, -inf };
            } else {
                double x = r.nextDouble() * 1000;
                double y = r.nextDouble() * 1000;
                boxes[i] = new double[] { x, y, x + r.nextDouble(), y + r.nextDouble() };
            }
            lens[i] = 8 + r.nextInt(100);
        }

        Path itemsPath = Files.createTempFile("items", ".tmp");
        Path nodesPath = Files.createTempFile("nodes", ".tmp");
        try (FileChannel items = FileChannel.open(itemsPath, StandardOpenOption.READ, StandardOpenOption.WRITE);
                FileChannel nodes = FileChannel.open(nodesPath, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            RecordWriter w = new RecordWriter(FlatgeobufItem.LEN, 3);
            w.reset(items, 0);
            for (int i = 0; i < n; i++) {
                double[] b = boxes[i];
                // The temp file offset does not go into the index
                FlatgeobufItem.set(w.buf, w.next(), b[0], b[1], b[2], b[3], 12345L * i, lens[i]);
            }
            w.flush();

            PackedRTreeWriter tree = new PackedRTreeWriter(n, nodeSize);
            tree.writeUpperLevels(items, nodes);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            tree.writeIndex(items, nodes, out);
            byte[] expected = referenceIndex(boxes, lens, nodeSize);
            assertEquals(expected.length, tree.getIndexSize());
            assertArrayEquals(expected, out.toByteArray());
        } finally {
            Files.delete(itemsPath);
            Files.delete(nodesPath);
        }
    }

    /**
     * The tree as PackedRTree::generateNodes in the reference builds it, all in memory
     */
    private static byte[] referenceIndex(double[][] boxes, int[] lens, int nodeSize) {
        int n = boxes.length;
        // Level bounds, bottom up
        java.util.List<Integer> levelNumNodes = new java.util.ArrayList<>();
        int k = n;
        int numNodes = n;
        levelNumNodes.add(k);
        do {
            k = (k + nodeSize - 1) / nodeSize;
            numNodes += k;
            levelNumNodes.add(k);
        } while (k != 1);
        int[][] bounds = new int[levelNumNodes.size()][];
        int end = numNodes;
        for (int i = 0; i < bounds.length; i++) {
            bounds[i] = new int[] { end - levelNumNodes.get(i), end };
            end -= levelNumNodes.get(i);
        }

        double[][] nodes = new double[numNodes][];
        long[] offsets = new long[numNodes];
        long offset = 0;
        for (int i = 0; i < n; i++) {
            nodes[bounds[0][0] + i] = boxes[i].clone();
            offsets[bounds[0][0] + i] = offset;
            offset += lens[i];
        }
        for (int i = 0; i < bounds.length - 1; i++) {
            int pos = bounds[i][0];
            int newpos = bounds[i + 1][0];
            while (pos < bounds[i][1]) {
                double inf = Double.POSITIVE_INFINITY;
                double[] node = { inf, inf, -inf, -inf };
                offsets[newpos] = pos;
                for (int j = 0; j < nodeSize && pos < bounds[i][1]; j++) {
                    double[] c = nodes[pos++];
                    node[0] = Math.min(node[0], c[0]);
                    node[1] = Math.min(node[1], c[1]);
                    node[2] = Math.max(node[2], c[2]);
                    node[3] = Math.max(node[3], c[3]);
                }
                nodes[newpos++] = node;
            }
        }

        ByteBuffer bb = ByteBuffer.allocate(40 * numNodes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < numNodes; i++) {
            for (double d : nodes[i]) {
                bb.putDouble(d);
            }
            bb.putLong(offsets[i]);
        }
        return bb.array();
    }

}
