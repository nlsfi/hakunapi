package fi.nls.hakunapi.bytes;

import static fi.nls.hakunapi.bytes.Asserts.resource;
import static fi.nls.hakunapi.bytes.Asserts.slice;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import java.io.EOFException;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import fi.nls.hakunapi.bytes.ByteSources.Mode;

public class ByteWindowTest {

    // The size of the entries in sozip.zip
    private static final int SIZE = 100_000;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void testEverySource() throws Exception {
        byte[] data = RecordingSource.generate(SIZE);
        Path file = tmp.newFile().toPath();
        Files.write(file, data);
        String zip = "/vsizip/" + resource("sozip.zip") + "/dir/data.bin";
        try (RangeHttpServer server = new RangeHttpServer(data)) {
            String url = server.uri().toString();
            String[] locations = { file.toString(), file.toString(), file.toString(), url, url, zip, zip, zip };
            Mode[] modes = { Mode.PREAD, Mode.MMAP, Mode.MEMORY, Mode.PREAD, Mode.PREAD, Mode.PREAD, Mode.PREAD, Mode.MEMORY };
            long[] caches = { 0, 0, 0, 0, 1 << 20, 0, 1 << 20, 0 };
            for (int i = 0; i < locations.length; i++) {
                try (ByteSource s = ByteSources.open(locations[i], caches[i], modes[i])) {
                    assertWindows(data, s);
                }
            }
        }
    }

    @Test
    public void testReadAhead() throws Exception {
        RecordingSource src = new RecordingSource(SIZE);
        try (ByteReader h = src.open(); Arena arena = Arena.ofConfined()) {
            ByteWindow w = new ByteWindow(h, arena, 1000, 8000);
            assertEquals(0, w.get(0, 10));
            assertEquals(5, w.get(5, 10));
            // Across the end: forward, twice as far
            assertEquals(0, w.get(990, 20));
            // At the end, and in a gap the next read would have covered
            w.get(2990, 10);
            w.get(7000, 10);
            // Capped
            w.get(15_000, 10);
            // Backwards: from the start again
            w.get(0, 10);
            // A gap larger than the read ahead
            w.get(5000, 10);
            // A range longer than the read ahead is read whole
            w.get(6000, 3000);
            assertEquals(List.of("0+1000", "990+2000", "2990+4000", "7000+8000", "15000+8000",
                    "0+1000", "5000+1000", "6000+3000"), src.ranges);
        }
    }

    @Test
    public void testGrowsToMaxReadAtOnce() throws Exception {
        RecordingSource src = new RecordingSource(SIZE);
        try (ByteReader h = src.open(); CountingArena arena = new CountingArena()) {
            ByteWindow w = new ByteWindow(h, arena, 1000, 8000);
            w.get(0, 10);
            assertEquals(1000, arena.allocated);
            // The read ahead doubles, the buffer goes to maxRead and stays there
            w.get(1000, 10);
            w.get(3000, 10);
            w.get(7000, 10);
            w.get(15_000, 10);
            assertEquals(List.of("0+1000", "1000+2000", "3000+4000", "7000+8000", "15000+8000"), src.ranges);
            assertEquals(1000 + 8000, arena.allocated);
            // A longer range grows it by doubling
            w.get(30_000, 20_000);
            assertEquals(1000 + 8000 + 32_000, arena.allocated);
        }
    }

    @Test
    public void testInvalidRange() throws Exception {
        RecordingSource src = new RecordingSource(SIZE);
        Path file = tmp.newFile().toPath();
        Files.write(file, RecordingSource.generate(SIZE));
        try (MappedFile f = new MappedFile(file); ByteReader mapped = f.open(); ByteReader h = src.open(); Arena arena = Arena.ofConfined()) {
            for (ByteWindow w : List.of(new ByteWindow(h, arena, 1000, 8000), new ByteWindow(mapped, null, 1000, 8000))) {
                assertThrows(IOException.class, () -> w.get(-1, 10));
                assertThrows(IOException.class, () -> w.get(0, -1));
            }
            assertEquals(List.of(), src.ranges);
        }
    }

    @Test
    public void testPastTheEnd() throws Exception {
        RecordingSource src = new RecordingSource(SIZE);
        try (ByteReader h = src.open(); Arena arena = Arena.ofConfined()) {
            ByteWindow w = new ByteWindow(h, arena, 1000, 8000);
            // Read ahead stops at the end
            assertEquals(0, w.get(SIZE - 10, 10));
            assertEquals(List.of((SIZE - 10) + "+1000"), src.ranges);
            assertThrows(EOFException.class, () -> w.get(SIZE - 10, 11));
            assertThrows(EOFException.class, () -> w.get(SIZE, 1));
            // Nothing stale is served after a failed read
            assertEquals(0, w.get(SIZE - 10, 10));
        }
    }

    @Test
    public void testMappedIsReadInPlace() throws Exception {
        Path file = tmp.newFile().toPath();
        Files.write(file, RecordingSource.generate(SIZE));
        try (MappedFile f = new MappedFile(file); ByteReader h = f.open()) {
            // No arena: nothing is allocated
            ByteWindow w = new ByteWindow(h, null, 1000, 8000);
            assertEquals(12_345, w.get(12_345, 50_000));
            assertSame(h.fetch(0, 0), w.segment());
            assertThrows(EOFException.class, () -> w.get(SIZE - 10, 11));
        }
    }

    private static class CountingArena implements Arena {

        private final Arena arena = Arena.ofConfined();
        long allocated;

        @Override
        public MemorySegment allocate(long byteSize, long byteAlignment) {
            allocated += byteSize;
            return arena.allocate(byteSize, byteAlignment);
        }

        @Override
        public MemorySegment.Scope scope() {
            return arena.scope();
        }

        @Override
        public void close() {
            arena.close();
        }

    }

    /**
     * Windows over one reader in turns, as an index walk has one per level: each
     * keeps its own bytes.
     */
    private static void assertWindows(byte[] data, ByteSource s) throws Exception {
        Random r = new Random(42);
        try (ByteReader h = s.open(); Arena arena = Arena.ofConfined()) {
            ByteWindow[] windows = new ByteWindow[4];
            for (int i = 0; i < windows.length; i++) {
                windows[i] = new ByteWindow(h, arena, 512 << i, 8192 << i);
            }
            for (int i = 0; i < 400; i++) {
                ByteWindow w = windows[i % windows.length];
                int len = 1 + r.nextInt(i % 7 == 0 ? 20_000 : 300);
                int off = r.nextInt(data.length - len + 1);
                long p = w.get(off, len);
                assertArrayEquals(slice(data, off, len), w.segment().asSlice(p, len).toArray(ValueLayout.JAVA_BYTE));
            }
            long p = windows[0].get(data.length - 4, 4);
            assertArrayEquals(slice(data, data.length - 4, 4), windows[0].segment().asSlice(p, 4).toArray(ValueLayout.JAVA_BYTE));
            assertThrows(EOFException.class, () -> windows[1].get(data.length - 4, 5));
        }
    }

}
