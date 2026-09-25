package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

import fi.nls.hakunapi.bytes.ByteReader;
import fi.nls.hakunapi.bytes.ByteSource;

/**
 * The packed R-tree copied into native memory once, read by every request's index
 * search through reader, which maps it: item 0 at 0. The arena is shared, since
 * requests read it on their own threads; closing it fails a request still reading.
 */
public class FlatgeobufMemoryIndex implements AutoCloseable {

    /**
     * Bytes per read of the source; over HTTP each is a request
     */
    private static final int COPY_CHUNK = 8 << 20;

    private final Arena arena;
    // Item 0 at 0, in the file's layout
    public final MemorySegment nodes;
    // Stateless, so every search can share it
    public final ByteReader reader = new Reader();

    private boolean closed;

    /**
     * @param src read once, sequentially: give it one without a block cache, which the
     *        copy would only fill with nodes that are then never read from it
     */
    public FlatgeobufMemoryIndex(ByteSource src, long indexStart, long indexSize) throws IOException {
        this(src, indexStart, indexSize, COPY_CHUNK);
    }

    protected FlatgeobufMemoryIndex(ByteSource src, long indexStart, long indexSize, int chunk) throws IOException {
        this.arena = Arena.ofShared();
        try (ByteReader reader = src.open()) {
            this.nodes = arena.allocate(indexSize, 8);
            long off = 0;
            while (off < indexSize) {
                int len = (int) Math.min(chunk, indexSize - off);
                int n = reader.read(indexStart + off, nodes, off, len);
                if (n <= 0) {
                    throw new IOException("Unexpected end of file, read " + off + " of " + indexSize + " index bytes");
                }
                off += n;
            }
        } catch (IOException | RuntimeException e) {
            arena.close();
            throw e;
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        arena.close();
    }

    private class Reader implements ByteReader {

        @Override
        public int read(long off, MemorySegment dst, long dstOff, int len) {
            if (len <= 0 || off >= nodes.byteSize()) {
                return 0;
            }
            int n = (int) Math.min(len, nodes.byteSize() - off);
            MemorySegment.copy(nodes, off, dst, dstOff, n);
            return n;
        }

        @Override
        public int read(long off, byte[] dst, int dstOff, int len) {
            if (len <= 0 || off >= nodes.byteSize()) {
                return 0;
            }
            int n = (int) Math.min(len, nodes.byteSize() - off);
            MemorySegment.copy(nodes, ValueLayout.JAVA_BYTE, off, dst, dstOff, n);
            return n;
        }

        @Override
        public MemorySegment fetch(long off, int len) {
            return off >= 0 && len >= 0 && off + len <= nodes.byteSize() ? nodes : null;
        }

        @Override
        public void close() {
            // NOP, the nodes belong to the index
        }

    }

}
