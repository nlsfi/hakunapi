package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Arrays;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.bytes.ByteReader;
import fi.nls.hakunapi.bytes.MappedFile;
import fi.nls.hakunapi.bytes.PreadFile;

public class FlatgeobufIndexSearchTest {

    private static final Envelope[] QUERIES = {
            new Envelope(-10, 40, 35, 70),
            new Envelope(24, 26, 60, 62),
            new Envelope(-170, 170, -80, 80),
            new Envelope(-180, 180, -90, 90),
            new Envelope(0, 0, 0, 0),
            new Envelope(-40, -30, -10, 0),
            new Envelope(-25, -20, -50, -45),
    };

    private static MappedFile mapped;
    private static Flatgeobuf fgb;
    // Read in place, where fgb copies into node buffers
    private static Flatgeobuf fgbMapped;
    // Unmapped, but the index is in memory
    private static Flatgeobuf fgbMemory;

    @BeforeClass
    public static void setup() throws Exception {
        mapped = new MappedFile(FlatgeobufTestUtil.getTestFile("countries.fgb"));
        fgbMapped = new Flatgeobuf(mapped);
        fgb = new Flatgeobuf(new PreadFile(FlatgeobufTestUtil.getTestFile("countries.fgb")));
        PreadFile pread = new PreadFile(FlatgeobufTestUtil.getTestFile("countries.fgb"));
        fgbMemory = new Flatgeobuf(pread, pread);
    }

    @AfterClass
    public static void teardown() throws Exception {
        mapped.close();
        fgb.source.close();
        fgbMemory.close();
        fgbMemory.source.close();
    }

    @Test
    public void testHitsMatchLeafScan() throws Exception {
        for (Envelope query : QUERIES) {
            long[] expected = scanLeaves(query);
            for (int n : new int[] { 1, 2, 7, 16, 17, 1024 }) {
                assertArrayEquals(query + " n=" + n, expected, search(fgb, query, n));
                assertArrayEquals(query + " n=" + n, expected, search(fgbMapped, query, n));
                assertArrayEquals(query + " n=" + n, expected, search(fgbMemory, query, n));
            }
        }
    }

    @Test
    public void testIndexCopiedInChunks() throws Exception {
        MemorySegment file = mapped.open().fetch(0L, 0);
        byte[] expected = file.asSlice(fgb.meta.offset(), fgb.geometryIndexSize).toArray(ValueLayout.JAVA_BYTE);
        // Chunks that end inside a node, and a last one shorter than the others
        try (FlatgeobufMemoryIndex index = new FlatgeobufMemoryIndex(fgb.source, fgb.meta.offset(), fgb.geometryIndexSize, 1000)) {
            assertArrayEquals(expected, index.nodes.toArray(ValueLayout.JAVA_BYTE));
        }
    }

    @Test
    public void testContainedRangesAreUsed() throws Exception {
        // Most of the world: whole subtrees are inside the query
        Envelope query = new Envelope(-170, 170, -80, 80);
        long[] hits = search(fgb, query, 5);
        int contained = 0;
        for (long hit : hits) {
            if ((hit & FlatgeobufIndexSearch.CONTAINED) != 0) {
                contained++;
            }
        }
        assertTrue(contained > fgb.meta.indexNodeSize());
    }

    @Test
    public void testSkipContained() throws Exception {
        Envelope query = new Envelope(-170, 170, -80, 80);
        long[] all = search(fgb, query, 1024);
        for (long skip : new long[] { 1, 3, 16, 1000 }) {
            try (ByteReader reader = fgb.source.open(); Arena arena = Arena.ofConfined()) {
            FlatgeobufIndexSearch search = fgb.search(reader, arena, query);
            long[] buf = new long[4];
            long[] ends = new long[4];
            long[] rest = new long[all.length];
            int k = 0;
            long toSkip = skip;
            long skipped = 0;
            long ranges = 0;
            while (true) {
                long s = search.skipContained(toSkip);
                if (s > 0) {
                    ranges++;
                }
                toSkip -= s;
                skipped += s;
                int n = search.fill(buf, ends, buf.length, toSkip > 0);
                if (n == 0) {
                    if (search.isDone()) {
                        break;
                    }
                    continue;
                }
                System.arraycopy(buf, 0, rest, k, n);
                k += n;
            }
            assertTrue(ranges > 0);
            // Only leaves of contained ranges can be skipped, there are fewer of them than 1000
            assertEquals(skip < 1000 ? skip : skipped, skipped);
            assertTrue(skipped < all.length);
            // What is left is the full sequence minus skipped contained leaves, in the same order
            int j = 0;
            long removed = 0;
            for (long hit : all) {
                if (j < k && rest[j] == hit) {
                    j++;
                } else {
                    assertTrue((hit & FlatgeobufIndexSearch.CONTAINED) != 0);
                    removed++;
                }
            }
            assertEquals(k, j);
            assertEquals(skipped, removed);
            }
        }
    }

    @Test
    public void testDoneWhenEmpty() throws Exception {
        // South Atlantic, no country's bbox reaches it
        Envelope query = new Envelope(-25, -20, -50, -45);
        assertEquals(0, scanLeaves(query).length);
        try (ByteReader reader = fgb.source.open(); Arena arena = Arena.ofConfined()) {
            FlatgeobufIndexSearch search = fgb.search(reader, arena, query);
            long[] buf = new long[8];
            assertEquals(0, search.fill(buf, new long[8], buf.length, false));
            assertTrue(search.isDone());
        }
    }

    private static long[] search(Flatgeobuf fgb, Envelope query, int n) throws Exception {
        MemorySegment file = mapped.open().fetch(0L, 0);
        try (ByteReader reader = fgb.source.open(); Arena arena = Arena.ofConfined()) {
            FlatgeobufIndexSearch search = fgb.search(reader, arena, query);
            long[] buf = new long[n];
            long[] ends = new long[n];
            long[] hits = new long[(int) fgb.meta.featuresCount()];
            int k = 0;
            for (int m; (m = search.fill(buf, ends, n, false)) > 0;) {
                System.arraycopy(buf, 0, hits, k, m);
                k += m;
                // Each feature ends where its size prefix says
                for (int i = 0; i < m; i++) {
                    long start = buf[i] & ~FlatgeobufIndexSearch.CONTAINED;
                    assertEquals(start + 4 + file.get(FlatBuffers.INT, start), ends[i]);
                }
            }
            assertTrue(search.isDone());
            return Arrays.copyOf(hits, k);
        }
    }

    /**
     * Every leaf node in storage order, which is the order of the features
     */
    private static long[] scanLeaves(Envelope query) {
        int numItems = (int) fgb.meta.featuresCount();
        long numNodes = fgb.geometryIndexSize / FlatgeobufGeometryIndex.NODE_ITEM_LEN;
        MemorySegment seg = mapped.open().fetch(0L, 0);
        long[] hits = new long[numItems];
        int k = 0;
        for (long i = numNodes - numItems; i < numNodes; i++) {
            long offset = fgb.meta.offset() + i * FlatgeobufGeometryIndex.NODE_ITEM_LEN;
            double minX = seg.get(FlatBuffers.DOUBLE, offset);
            double minY = seg.get(FlatBuffers.DOUBLE, offset + 8);
            double maxX = seg.get(FlatBuffers.DOUBLE, offset + 16);
            double maxY = seg.get(FlatBuffers.DOUBLE, offset + 24);
            Envelope leaf = new Envelope(minX, maxX, minY, maxY);
            if (!query.intersects(leaf)) {
                continue;
            }
            long hit = fgb.featuresOffset + seg.get(FlatBuffers.LONG, offset + 32);
            hits[k++] = query.covers(leaf) ? hit | FlatgeobufIndexSearch.CONTAINED : hit;
        }
        return Arrays.copyOf(hits, k);
    }

}
