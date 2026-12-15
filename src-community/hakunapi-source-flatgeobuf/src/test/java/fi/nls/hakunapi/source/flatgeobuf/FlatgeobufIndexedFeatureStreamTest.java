package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.bytes.ByteSource;
import fi.nls.hakunapi.bytes.PreadFile;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.projection.NOPProjectionTransformer;

public class FlatgeobufIndexedFeatureStreamTest {

    // Most of the world: every country is a hit, many through contained subtrees
    private static final Envelope LARGE = new Envelope(-170, 170, -80, 80);

    private static ByteSource file;
    private static Flatgeobuf fgb;
    private static int[] indexMap;
    private static List<String> all;

    @BeforeClass
    public static void setup() throws Exception {
        file = new PreadFile(FlatgeobufTestUtil.getTestFile("countries.fgb"));
        fgb = new Flatgeobuf(file);
        List<FlatgeobufColumn> columns = fgb.header.columns();
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).name().equals("id")) {
                indexMap = new int[] { 1 + i };
            }
        }
        all = read(new Recording(0, LimitParam.UNLIMITED, null, null, FlatgeobufIndexedFeatureStream.MAX_BATCH_SIZE), LimitParam.UNLIMITED);
        assertEquals(179, all.size());
    }

    @AfterClass
    public static void teardown() throws Exception {
        file.close();
    }

    @Test
    public void testFirstBatchIsDemand() throws Exception {
        int cap = 64;
        assertFirstBatch(10, 0, 9, cap);
        assertFirstBatch(15, 5, 9, cap);
        assertFirstBatch(cap - 1, 0, cap - 2, cap);
        assertFirstBatch(cap, 0, cap - 1, cap);
        assertFirstBatch(cap, 0, cap, cap);
        assertFirstBatch(cap, 100, 10, cap);
        assertFirstBatch(cap, 0, LimitParam.UNLIMITED, cap);
    }

    @Test
    public void testLaterBatchesFollowRatio() throws Exception {
        // Every other hit is a result: ratio 1/2, so the remaining 5 results need 10 hits
        int[] tested = { 0 };
        Predicate<FlatgeobufFeatureValueProvider> everyOther = __ -> tested[0]++ % 2 == 0;
        Recording s = new Recording(0, 9, everyOther, everyOther, 64);
        List<String> ids = read(s, 9);
        assertEquals(List.of(10, 10), s.sizes);
        assertEquals(9, ids.size());

        // Every third: 10 hits give 4 results, 6 more need ceil(6 * 10 / 4) = 15 hits,
        // 25 hits give 9, the last one needs ceil(1 * 25 / 9) = 3
        tested[0] = 0;
        Predicate<FlatgeobufFeatureValueProvider> everyThird = __ -> tested[0]++ % 3 == 0;
        s = new Recording(0, 9, everyThird, everyThird, 64);
        read(s, 9);
        assertEquals(List.of(10, 15, 3), s.sizes);
    }

    @Test
    public void testNoResultsGrowByDoubling() throws Exception {
        int[] tested = { 0 };
        Predicate<FlatgeobufFeatureValueProvider> late = __ -> ++tested[0] > 40;
        Recording s = new Recording(0, 1, late, late, 64);
        List<String> ids = read(s, 1);
        // 2 + 4 + 8 + 16 hits pass nothing, the 41st hit is in the fifth batch
        assertEquals(List.of(2, 4, 8, 16, 32), s.sizes);
        assertEquals(all.subList(40, 41), ids);
    }

    @Test
    public void testBatchBoundaryAtCap() throws Exception {
        int n = all.size();
        for (int cap : new int[] { n - 1, n, n + 1, 16, 1 }) {
            Recording s = new Recording(0, LimitParam.UNLIMITED, null, null, cap);
            assertEquals("cap=" + cap, all, read(s, LimitParam.UNLIMITED));
            assertEquals("cap=" + cap, n, s.hits);
            for (int size : s.sizes) {
                assertEquals(cap, size);
            }
        }
    }

    @Test
    public void testContainedRangesOverSeveralBatches() throws Exception {
        Recording s = new Recording(0, LimitParam.UNLIMITED, __ -> true, __ -> true, 16);
        assertEquals(all, read(s, LimitParam.UNLIMITED));
        assertTrue(s.sizes.size() > 5);
        assertTrue(s.contained > 16);
    }

    @Test
    public void testOffsetSkipsSureHitsWithoutTesting() throws Exception {
        for (int offset : new int[] { 1, 10, 100, 178, 179, 200 }) {
            int[] tested = { 0 };
            // Contained hits are sure results, the rest are tested
            Recording s = new Recording(offset, 10, __ -> ++tested[0] > 0, null, 16);
            List<String> ids = read(s, 10);
            assertEquals(all.subList(Math.min(offset, all.size()), Math.min(offset + 10, all.size())), ids);
            assertTrue(tested[0] < s.hits);
        }
    }

    @Test
    public void testBatchAfterSkippingIsSizedToWhatIsLeft() throws Exception {
        // Contained ranges skipped first: the batch that follows only needs the rest of offset + limit + 1
        Recording s = new Recording(100, 10, null, null, FlatgeobufIndexedFeatureStream.MAX_BATCH_SIZE);
        assertEquals(all.subList(100, 110), read(s, 10));
        // Every hit is a result here, so each batch is exactly what is left of the demand
        int calls = 0;
        for (int i = 0; i < s.sizes.size(); i++) {
            long left = 111 - s.resultsAtCall.get(i);
            if (left > 0) {
                assertEquals(left, (long) s.sizes.get(i));
                calls++;
            }
        }
        assertTrue(calls > 1);
        // The contained ranges were skipped, not filled
        assertTrue(s.resultsAtCall.get(s.resultsAtCall.size() - 1) > s.filled);
    }

    @Test
    public void testCountRemainingAfterHasNext() throws Exception {
        Recording s = new Recording(0, LimitParam.UNLIMITED, null, null, 16);
        assertTrue(s.hasNext());
        assertEquals(all.size(), s.countRemaining());
    }

    @Test
    public void testCountRemaining() throws Exception {
        assertEquals(all.size(), new Recording(0, LimitParam.UNLIMITED, null, null, 16).countRemaining());
        int[] tested = { 0 };
        Predicate<FlatgeobufFeatureValueProvider> everyOther = __ -> tested[0]++ % 2 == 0;
        assertEquals((all.size() + 1) / 2, new Recording(0, LimitParam.UNLIMITED, everyOther, everyOther, 16).countRemaining());
    }

    @Test
    public void testEmpty() throws Exception {
        Recording s = new Recording(new Envelope(-25, -20, -50, -45), 0, 10, null, null, 16);
        assertEquals(List.of(), read(s, 10));
        assertEquals(0, s.hits);
    }

    private static void assertFirstBatch(int expected, int offset, int limit, int cap) throws Exception {
        Recording s = new Recording(offset, limit, null, null, cap);
        List<String> ids = read(s, limit);
        assertEquals(expected, (int) s.sizes.get(0));
        int from = Math.min(offset, all.size());
        int to = limit == LimitParam.UNLIMITED ? all.size() : Math.min(offset + limit, all.size());
        assertEquals(all.subList(from, to), ids);
    }

    /**
     * Reads like SimpleFeatureWriter: limit + 1 features, the last one only
     * decides whether there is a next page
     */
    private static List<String> read(FlatgeobufIndexedFeatureStream stream, int limit) throws Exception {
        List<String> ids = new ArrayList<>();
        try (stream) {
            int n = 0;
            while ((limit == LimitParam.UNLIMITED || n <= limit) && stream.hasNext()) {
                String id = stream.next().getString(0);
                if (limit == LimitParam.UNLIMITED || n < limit) {
                    ids.add(id);
                }
                n++;
            }
        }
        return ids;
    }

    private static class Recording extends FlatgeobufIndexedFeatureStream {

        private final List<Integer> sizes = new ArrayList<>();
        private final List<Long> resultsAtCall = new ArrayList<>();
        private long filled;
        private int contained;

        Recording(int offset, int limit, Predicate<FlatgeobufFeatureValueProvider> filter, Predicate<FlatgeobufFeatureValueProvider> containedFilter, int cap) throws IOException {
            this(LARGE, offset, limit, filter, containedFilter, cap);
        }

        Recording(Envelope query, int offset, int limit, Predicate<FlatgeobufFeatureValueProvider> filter, Predicate<FlatgeobufFeatureValueProvider> containedFilter, int cap) throws IOException {
            super(fgb, query, offset, limit, filter, containedFilter, indexMap, 4326, NOPProjectionTransformer.INSTANCE, cap);
        }

        @Override
        protected int nextBatchSize() {
            resultsAtCall.add(results);
            int n = super.nextBatchSize();
            // The previous batch is consumed by now
            filled += batchLen;
            for (int i = 0; i < batchLen; i++) {
                if ((featureStarts[i] & FlatgeobufIndexSearch.CONTAINED) != 0) {
                    contained++;
                }
            }
            sizes.add(n);
            return n;
        }

    }

}
