package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import fi.nls.hakunapi.bytes.ByteReader;
import fi.nls.hakunapi.bytes.ByteSource;

/**
 * One stream's access to the file: its ByteReader and the buffers it reads into.
 * The buffers live in a confined arena, so the stream must be read on the thread
 * that created it, and close() frees them. Not thread-safe.
 *
 * A source that maps the file (mmap, in memory) is read in place and no buffer is
 * allocated.
 */
public class FlatgeobufReader implements AutoCloseable {

    private final ByteReader reader;
    private final long size;
    private final MemorySegment file;
    private final Arena arena;
    private final int window;

    // Feature window: bufLen bytes of the file from bufStart
    private MemorySegment buf;
    private long bufStart;
    private int bufLen;

    private boolean closed;

    /**
     * @param window bytes read ahead at a feature that is not in the window yet, so
     *        that the features after it are read with it
     */
    public FlatgeobufReader(ByteSource src, int window) throws IOException {
        this.reader = src.open();
        this.size = src.size();
        // fetch returns the whole file or nothing
        this.file = reader.fetch(0L, 0);
        this.arena = file == null ? Arena.ofConfined() : null;
        this.window = window;
    }

    /**
     * The whole file when the source maps it, else null
     */
    public MemorySegment file() {
        return file;
    }

    public long size() {
        return size;
    }

    /**
     * Buffer for the copy path, freed by close()
     */
    public MemorySegment allocate(long bytes) {
        return arena.allocate(bytes);
    }

    /**
     * Copies exactly len bytes at off into dst at dstOff
     */
    public void read(long off, MemorySegment dst, long dstOff, int len) throws IOException {
        int n = reader.read(off, dst, dstOff, len);
        if (n != len) {
            throw new IOException("Unexpected end of file, read " + n + " of " + len + " bytes at " + off);
        }
    }

    /**
     * The feature whose size prefix is at off. Returns the segment holding it, with
     * posOut.v the position of its Feature buffer (after the prefix). The segment is
     * the whole file, or the window, valid until the next call.
     */
    public MemorySegment feature(long off, MutableLong posOut) throws IOException {
        if (file != null) {
            posOut.v = off + 4;
            return file;
        }
        long rel = off - bufStart;
        if (rel < 0 || rel + 4 > bufLen) {
            fill(off, 4);
            rel = 0;
        }
        int len = buf.get(FlatBuffers.INT, rel);
        if (len < 0 || len > Integer.MAX_VALUE - 4 || off + 4 + len > size) {
            throw new IOException("Invalid feature size " + len + " at " + off);
        }
        if (rel + 4 + len > bufLen) {
            fill(off, 4 + len);
            rel = 0;
        }
        posOut.v = rel + 4;
        return buf;
    }

    /**
     * Reads the window, at least need bytes, from off
     */
    private void fill(long off, int need) throws IOException {
        int len = (int) Math.min(Math.max(window, need), size - off);
        if (buf == null || buf.byteSize() < len) {
            // A larger feature grows the buffer; the old one is freed with the arena
            long cap = Math.max(1, buf == null ? window : buf.byteSize());
            while (cap < len) {
                cap *= 2;
            }
            buf = arena.allocate(cap);
        }
        // Invalidated first, so that a failed read cannot leave a stale window
        bufLen = 0;
        int n = reader.read(off, buf, 0L, len);
        if (n < need) {
            throw new IOException("Unexpected end of file, read " + n + " of " + need + " bytes at " + off);
        }
        bufStart = off;
        bufLen = n;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        reader.close();
        if (arena != null) {
            arena.close();
        }
    }

}
