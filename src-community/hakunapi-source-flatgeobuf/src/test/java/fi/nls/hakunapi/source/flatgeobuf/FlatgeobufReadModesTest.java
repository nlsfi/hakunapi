package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import org.junit.Test;
import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.bytes.ByteReader;
import fi.nls.hakunapi.bytes.ByteSource;
import fi.nls.hakunapi.bytes.ByteSources;
import fi.nls.hakunapi.bytes.ByteSources.Mode;
import fi.nls.hakunapi.bytes.ByteWindow;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.projection.NOPProjectionTransformer;

/**
 * Every way of reading the file gives the same features: in place (mmap, memory)
 * and copied (pread, HTTP with and without the block cache, SOZip with 4 KiB
 * chunks, locally and over HTTP, with and without the cache, and inflated into
 * memory). countries.fgb has features larger than the index stream's window, so
 * the window also grows.
 */
public class FlatgeobufReadModesTest {

    private static final Envelope[] QUERIES = {
            new Envelope(-10, 40, 35, 70),
            new Envelope(24, 26, 60, 62),
            new Envelope(-170, 170, -80, 80),
            new Envelope(-25, -20, -50, -45),
    };

    // geometry, id, name
    private static final int[] INDEX_MAP = { 0, 1, 2 };

    @Test
    public void testSameFeaturesFromEverySource() throws Exception {
        String fgb = FlatgeobufTestUtil.getTestFile("countries.fgb").toString();
        String zip = FlatgeobufTestUtil.getTestFile("countries.fgb.zip").toString();
        List<List<String>> expected;
        try (ByteSource mapped = ByteSources.open(fgb, 0, Mode.MMAP)) {
            expected = readAll(mapped, false);
        }
        assertEquals(179, expected.get(0).size());

        try (RangeHttpServer fgbServer = new RangeHttpServer(Files.readAllBytes(FlatgeobufTestUtil.getTestFile("countries.fgb")));
                RangeHttpServer zipServer = new RangeHttpServer(Files.readAllBytes(FlatgeobufTestUtil.getTestFile("countries.fgb.zip")))) {
            String[] locations = {
                    fgb,
                    fgb,
                    fgbServer.getURL(),
                    fgbServer.getURL(),
                    "/vsizip/" + zip + "/countries.fgb",
                    "/vsizip/" + zip,
                    "/vsizip/{/vsicurl/" + zipServer.getURL() + "}/countries.fgb",
                    "/vsizip/{/vsicurl/" + zipServer.getURL() + "}/countries.fgb",
                    "/vsizip/" + zip,
            };
            long[] cacheBytes = { 0, 0, 0, 1 << 20, 1 << 20, 0, 1 << 20, 0, 0 };
            Mode[] modes = { Mode.PREAD, Mode.MEMORY, Mode.PREAD, Mode.PREAD, Mode.PREAD, Mode.PREAD, Mode.PREAD, Mode.PREAD, Mode.MEMORY };
            for (int i = 0; i < locations.length; i++) {
                try (ByteSource src = ByteSources.open(locations[i], cacheBytes[i], modes[i])) {
                    assertEquals(locations[i] + " " + modes[i], expected, readAll(src, false));
                    assertEquals(locations[i] + " " + modes[i] + " index in memory", expected, readAll(src, true));
                }
            }
        }
    }

    @Test
    public void testFeatureWindow() throws Exception {
        try (ByteSource mapped = ByteSources.open(FlatgeobufTestUtil.getTestFile("countries.fgb").toString(), 0, Mode.MMAP);
                ByteSource pread = ByteSources.open(FlatgeobufTestUtil.getTestFile("countries.fgb").toString(), 0, Mode.PREAD)) {
            Flatgeobuf fgb = new Flatgeobuf(pread);
            List<byte[]> expected = features(mapped, fgb, 1, 1, false);
            // One feature per read, a window that ends inside a size prefix, many features
            // per read, and read-ahead that grows; with the size prefix read first, and
            // with the end known
            for (int[] window : new int[][] { { 1, 1 }, { 6, 6 }, { 4096, 4096 }, { 1 << 20, 1 << 20 }, { 100, 1 << 16 } }) {
                for (boolean endKnown : new boolean[] { false, true }) {
                    List<byte[]> actual = features(pread, fgb, window[0], window[1], endKnown);
                    assertEquals(expected.size(), actual.size());
                    for (int i = 0; i < expected.size(); i++) {
                        assertArrayEquals(expected.get(i), actual.get(i));
                    }
                }
            }
        }
    }

    @Test
    public void testEndNotInLeafOrder() throws Exception {
        try (ByteSource mapped = ByteSources.open(FlatgeobufTestUtil.getTestFile("countries.fgb").toString(), 0, Mode.MMAP);
                ByteSource pread = ByteSources.open(FlatgeobufTestUtil.getTestFile("countries.fgb").toString(), 0, Mode.PREAD);
                ByteReader reader = pread.open();
                Arena arena = Arena.ofConfined()) {
            Flatgeobuf fgb = new Flatgeobuf(pread);
            List<byte[]> expected = features(mapped, fgb, 1, 1, false);
            int largest = 0;
            for (byte[] f : expected) {
                largest = Math.max(largest, f.length);
            }
            int[] longestRead = new int[1];
            ByteReader recording = new ByteReader() {
                @Override
                public int read(long off, MemorySegment dst, long dstOff, int len) throws IOException {
                    longestRead[0] = Math.max(longestRead[0], len);
                    return reader.read(off, dst, dstOff, len);
                }

                @Override
                public int read(long off, byte[] dst, int dstOff, int len) throws IOException {
                    longestRead[0] = Math.max(longestRead[0], len);
                    return reader.read(off, dst, dstOff, len);
                }

                @Override
                public MemorySegment fetch(long off, int len) {
                    return null;
                }

                @Override
                public void close() {
                    // NOP, closed by the test
                }
            };
            ByteWindow w = new ByteWindow(recording, arena, 4096, 4096);
            int i = 0;
            for (long off = fgb.featuresOffset; off < fgb.fileSize; i++) {
                // Every hit's end as if the next leaf were the last feature: read right,
                // and never more than the window or the feature
                long pos = fgb.feature(w, off, fgb.fileSize);
                MemorySegment seg = w.segment();
                int len = seg.get(FlatBuffers.INT, pos - 4);
                assertArrayEquals(expected.get(i), seg.asSlice(pos - 4, 4 + len).toArray(ValueLayout.JAVA_BYTE));
                off += 4 + len;
            }
            assertEquals(expected.size(), i);
            assertEquals(Math.max(4096, largest), longestRead[0]);
        }
    }

    @Test
    public void testInvalidFeatureSize() throws Exception {
        try (ByteSource pread = ByteSources.open(FlatgeobufTestUtil.getTestFile("countries.fgb").toString(), 0, Mode.PREAD);
                ByteReader reader = pread.open();
                Arena arena = Arena.ofConfined()) {
            Flatgeobuf fgb = new Flatgeobuf(pread);
            ByteWindow w = new ByteWindow(reader, arena, 4096, 4096);
            // The first magic bytes read as a size far past the end of the file
            assertThrows(IOException.class, () -> fgb.feature(w, 0L, 0L));
        }
    }

    @Test
    public void testMappedIsReadInPlace() throws Exception {
        try (ByteSource mapped = ByteSources.open(FlatgeobufTestUtil.getTestFile("countries.fgb").toString(), 0, Mode.MMAP);
                ByteReader reader = mapped.open()) {
            Flatgeobuf fgb = new Flatgeobuf(mapped);
            // No arena, nothing is allocated
            ByteWindow w = new ByteWindow(reader, null, 4096, 4096);
            assertEquals(fgb.featuresOffset + 4, fgb.feature(w, fgb.featuresOffset, 0L));
            assertEquals(reader.fetch(0L, 0), w.segment());
        }
    }

    @Test
    public void testReadFailure() throws Exception {
        try (ByteSource pread = ByteSources.open(FlatgeobufTestUtil.getTestFile("countries.fgb").toString(), 0, Mode.PREAD)) {
            Flatgeobuf ok = new Flatgeobuf(pread);
            // Reads of the features fail, the header and the index read fine
            Flatgeobuf fgb = new Flatgeobuf(new FailingSource(pread, ok.featuresOffset));
            Envelope all = new Envelope(-180, 180, -90, 90);

            // Before the first feature nothing is committed: thrown, so the request fails
            try (FeatureStream stream = new FlatgeobufSequentialFeatureStream(fgb, 0, __ -> true, INDEX_MAP, 4326, NOPProjectionTransformer.INSTANCE)) {
                assertThrows(UncheckedIOException.class, () -> stream.hasNext());
            }
            try (FeatureStream stream = new FlatgeobufIndexedFeatureStream(fgb, all, 0, LimitParam.UNLIMITED, null, null, INDEX_MAP, 4326, NOPProjectionTransformer.INSTANCE)) {
                assertThrows(UncheckedIOException.class, () -> stream.hasNext());
            }

            // A count is not streamed: thrown, never an undercount
            try (FlatgeobufSequentialFeatureStream stream = new FlatgeobufSequentialFeatureStream(fgb, 0, __ -> true, INDEX_MAP, 4326, NOPProjectionTransformer.INSTANCE)) {
                assertThrows(IOException.class, () -> stream.countRemaining());
            }
            try (FlatgeobufIndexedFeatureStream stream = new FlatgeobufIndexedFeatureStream(fgb, all, 0, LimitParam.UNLIMITED, vp -> true, vp -> true, INDEX_MAP, 4326, NOPProjectionTransformer.INSTANCE)) {
                assertThrows(IOException.class, () -> stream.countRemaining());
            }
        }
    }

    /**
     * Every feature, sequentially, then the hits of each query
     */
    private static List<List<String>> readAll(ByteSource src, boolean indexInMemory) throws Exception {
        try (Flatgeobuf fgb = new Flatgeobuf(src, indexInMemory ? src : null)) {
            List<List<String>> all = new ArrayList<>();
            all.add(read(new FlatgeobufSequentialFeatureStream(fgb, 0, __ -> true, INDEX_MAP, 4326, NOPProjectionTransformer.INSTANCE)));
            for (Envelope query : QUERIES) {
                all.add(read(new FlatgeobufIndexedFeatureStream(fgb, query, 0, LimitParam.UNLIMITED, null, null, INDEX_MAP, 4326, NOPProjectionTransformer.INSTANCE)));
            }
            return all;
        }
    }

    private static List<String> read(FeatureStream stream) throws Exception {
        List<String> features = new ArrayList<>();
        try (stream) {
            while (stream.hasNext()) {
                ValueProvider vp = stream.next();
                features.add(vp.getString(1) + " " + vp.getString(2) + " " + HexFormat.of().formatHex(vp.getHakunaGeometry(0).toEWKB()));
            }
        }
        return features;
    }

    /**
     * Each feature's bytes, size prefix included
     */
    private static List<byte[]> features(ByteSource src, Flatgeobuf fgb, int minRead, int maxRead, boolean endKnown) throws IOException {
        List<byte[]> features = new ArrayList<>();
        try (ByteReader reader = src.open(); Arena arena = Arena.ofConfined()) {
            ByteWindow w = new ByteWindow(reader, arena, minRead, maxRead);
            for (long off = fgb.featuresOffset; off < fgb.fileSize;) {
                long end = 0L;
                if (endKnown) {
                    // As the index gives it, found without the window
                    byte[] prefix = new byte[4];
                    reader.read(off, prefix, 0, 4);
                    end = off + 4 + MemorySegment.ofArray(prefix).get(FlatBuffers.INT, 0);
                }
                long pos = fgb.feature(w, off, end);
                MemorySegment seg = w.segment();
                int len = seg.get(FlatBuffers.INT, pos - 4);
                features.add(seg.asSlice(pos - 4, 4 + len).toArray(ValueLayout.JAVA_BYTE));
                off += 4 + len;
            }
        }
        return features;
    }

    /**
     * Fails every read that starts at or past failFrom; the header and index reads
     * read ahead past it
     */
    private static class FailingSource implements ByteSource {

        private final ByteSource src;
        private final long failFrom;

        FailingSource(ByteSource src, long failFrom) {
            this.src = src;
            this.failFrom = failFrom;
        }

        @Override
        public long size() {
            return src.size();
        }

        @Override
        public ByteReader open() throws IOException {
            ByteReader r = src.open();
            return new ByteReader() {
                @Override
                public int read(long off, MemorySegment dst, long dstOff, int len) throws IOException {
                    if (off >= failFrom) {
                        throw new IOException("Failing at " + off);
                    }
                    return r.read(off, dst, dstOff, len);
                }

                @Override
                public int read(long off, byte[] dst, int dstOff, int len) throws IOException {
                    throw new IOException("Failing at " + off);
                }

                @Override
                public MemorySegment fetch(long off, int len) {
                    return null;
                }

                @Override
                public void close() {
                    r.close();
                }
            };
        }

        @Override
        public void close() {
            // NOP, src belongs to the test
        }

    }

}
