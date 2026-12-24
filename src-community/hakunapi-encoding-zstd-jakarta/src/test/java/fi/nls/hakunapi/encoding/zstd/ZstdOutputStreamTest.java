package fi.nls.hakunapi.encoding.zstd;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.Before;
import org.junit.Test;

public class ZstdOutputStreamTest {

    private static class Sink extends ByteArrayOutputStream {
        int closed;
        int flushed;

        @Override
        public void close() {
            closed++;
        }

        @Override
        public void flush() {
            flushed++;
        }
    }

    private Zstd zstd;
    private boolean small;

    @Before
    public void load() {
        zstd = ZstdTestLibrary.loadOrSkip(new ZstdSettings(null, 1, 17, 1024, 2));
    }

    private ZstdOutputStream open(OutputStream sink) {
        return zstd.compress(sink, () -> small = true);
    }

    @Test
    public void testRoundTrip() throws IOException {
        Random r = new Random(1);
        for (int length : new int[] { 1024, 1025, 32767, 32768, 32769, 131072, 1_000_000 }) {
            for (int symbols : new int[] { 4, 256 }) { // 256: nothing to compress, longer than its input
                byte[] data = data(r, length, symbols);
                Sink sink = new Sink();
                ZstdOutputStream out = open(sink);
                for (int i = 0; i < length;) {
                    int n = Math.min(length - i, r.nextInt(1, 70_000));
                    out.write(data, i, n);
                    i += n;
                }
                out.finish();
                out.close();
                assertArrayEquals(data, ZstdTestLibrary.decode(sink.toByteArray()));
                assertEquals(1, sink.closed);
            }
        }
        assertFalse(small);
        assertEquals(0, zstd.inUse());
        assertEquals(1, zstd.idle());
    }

    @Test
    public void testByteAtATime() throws IOException {
        byte[] data = data(new Random(2), 40_000, 4);
        Sink sink = new Sink();
        ZstdOutputStream out = open(sink);
        for (byte b : data) {
            out.write(b);
        }
        out.finish();
        assertArrayEquals(data, ZstdTestLibrary.decode(sink.toByteArray()));
    }

    @Test
    public void testSmallIsSentAsItIs() throws IOException {
        for (int length : new int[] { 0, 1, 1023 }) {
            small = false;
            byte[] data = data(new Random(3), length, 4);
            Sink sink = new Sink();
            ZstdOutputStream out = open(sink);
            out.write(data);
            out.flush();
            assertEquals(0, sink.size());
            out.finish();
            out.close();
            assertTrue(small);
            assertArrayEquals(data, sink.toByteArray());
            assertEquals(1, sink.closed);
        }
    }

    @Test
    public void testFlushedCanBeDecoded() throws IOException {
        byte[] data = data(new Random(4), 3000, 4);
        Sink sink = new Sink();
        ZstdOutputStream out = open(sink);
        out.write(data);
        assertEquals(0, sink.size());
        out.flush();
        assertEquals(1, sink.flushed);
        ZstdTestLibrary.Decoded sofar = ZstdTestLibrary.decodeSoFar(sink.toByteArray());
        assertArrayEquals(data, sofar.bytes());
        assertFalse(sofar.whole());
        out.write(data);
        out.finish();
        assertEquals(6000, ZstdTestLibrary.decode(sink.toByteArray()).length);
    }

    @Test
    public void testNoEndWithoutFinish() throws IOException {
        for (int length : new int[] { 10, 5000, 1_000_000 }) {
            Sink sink = new Sink();
            ZstdOutputStream out = open(sink);
            out.write(data(new Random(5), length, 4));
            out.close();
            out.close();
            out.abort();
            assertEquals(0, sink.closed);
            assertThrows(IOException.class, () -> ZstdTestLibrary.decode(sink.toByteArray()));
            assertThrows(IOException.class, () -> out.write(1));
            assertThrows(IOException.class, out::finish);
            assertFalse(small);
        }
        assertEquals(0, zstd.inUse());
        assertEquals(1, zstd.idle());

        // The next response from the same context is its own
        testByteAtATime();
    }

    @Test
    public void testClientGone() throws IOException {
        ZstdOutputStream out = open(new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("Broken pipe");
            }
        });
        byte[] data = data(new Random(6), 1_000_000, 256);
        assertEquals("Broken pipe", assertThrows(IOException.class, () -> out.write(data)).getMessage());
        assertThrows(IOException.class, out::finish);
        out.abort();
        assertEquals(0, zstd.inUse());
        testByteAtATime();
    }

    @Test
    public void testClosedTwiceGivesContextBackOnce() throws IOException {
        ZstdOutputStream out = open(new Sink());
        out.write(new byte[5000]);
        out.finish();
        out.finish();
        out.flush();
        out.close();
        out.close();
        assertThrows(IOException.class, () -> out.write(1));
        assertEquals(0, zstd.inUse());
        assertEquals(1, zstd.idle());
    }

    @Test
    public void testAtOnce() throws Exception {
        List<Future<byte[]>> all = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(16)) {
            for (int i = 0; i < 200; i++) {
                int seed = i;
                all.add(pool.submit(() -> {
                    Sink sink = new Sink();
                    ZstdOutputStream out = open(sink);
                    out.write(data(new Random(seed), 200_000, 4));
                    if (seed % 3 == 0) {
                        out.abort();
                        return null;
                    }
                    out.finish();
                    return sink.toByteArray();
                }));
            }
        }
        for (int i = 0; i < all.size(); i++) {
            if (i % 3 == 0) {
                assertNull(all.get(i).get());
            } else {
                assertArrayEquals(data(new Random(i), 200_000, 4), ZstdTestLibrary.decode(all.get(i).get()));
            }
        }
        assertEquals(0, zstd.inUse());
        assertEquals(2, zstd.idle());
    }

    @Test
    public void testMissingLibrary() {
        assertNull(Zstd.load(new ZstdSettings("/no/such/libzstd.so", 1, 17, 0, 1)));
    }

    @Test
    public void testSettings() {
        assertEquals(ZstdSettings.DEFAULT, ZstdSettings.from(key -> null));
        Map<String, String> config = Map.of("zstd.library", "/lib/libzstd.so.1", "zstd.level", "-1", "zstd.window_log",
                "20", "zstd.min_size", "0", "zstd.idle_contexts", "0");
        assertEquals(new ZstdSettings("/lib/libzstd.so.1", -1, 20, 0, 0), ZstdSettings.from(config::get));
        for (String key : List.of("zstd.level", "zstd.window_log", "zstd.min_size", "zstd.idle_contexts")) {
            for (String value : List.of("x", "-1000", "100000")) {
                assertThrows(key, IllegalArgumentException.class,
                        () -> ZstdSettings.from(k -> k.equals(key) ? value : null));
            }
        }
    }

    private static byte[] data(Random r, int length, int symbols) {
        byte[] b = new byte[length];
        for (int i = 0; i < length; i++) {
            b[i] = (byte) r.nextInt(symbols);
        }
        return b;
    }

}
