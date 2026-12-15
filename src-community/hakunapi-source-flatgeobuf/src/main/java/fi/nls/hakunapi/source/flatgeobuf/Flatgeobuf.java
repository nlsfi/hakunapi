package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;
import java.lang.foreign.Arena;

import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.bytes.ByteReader;
import fi.nls.hakunapi.bytes.ByteSource;
import fi.nls.hakunapi.bytes.ByteWindow;

public class Flatgeobuf implements AutoCloseable {

    public final FlatgeobufHeader header;
    public final ByteSource source;
    public final long fileSize;
    // The packed R-tree follows the header, the features follow the index
    public final long indexStart;
    public final long indexSize;
    public final long featuresStart;
    // null unless the index is held in memory
    public final FlatgeobufMemoryIndex index;

    public Flatgeobuf(ByteSource source) throws IOException {
        this(source, null);
    }

    /**
     * @param indexSource the index is copied into memory from it, or null to read it
     *        from source on every search
     */
    public Flatgeobuf(ByteSource source, ByteSource indexSource) throws IOException {
        this.source = source;
        this.fileSize = source.size();
        this.header = FlatgeobufHeader.read(source);
        this.indexSize = FlatgeobufGeometryIndex.calcSize((int) header.featuresCount(), header.indexNodeSize());
        this.indexStart = header.offset();
        this.featuresStart = indexStart + indexSize;
        this.index = indexSource != null ? new FlatgeobufMemoryIndex(indexSource, indexStart, indexSize) : null;
    }

    /**
     * @param reader the stream's, read unless the index is in memory
     * @param arena the search's buffers are allocated from it
     */
    public FlatgeobufIndexSearch search(ByteReader reader, Arena arena, Envelope e) throws IOException {
        // The copy in memory has item 0 at 0
        ByteReader nodes = index != null ? index.reader : reader;
        long nodesStart = index != null ? 0L : indexStart;
        return new FlatgeobufIndexSearch(nodes, arena, nodesStart, (int) header.featuresCount(), header.indexNodeSize(), featuresStart, fileSize, e);
    }

    /**
     * Makes the feature whose size prefix is at off readable in w.segment().
     * @param end where the feature ends, from the index, or 0 when not known: then
     *        its size prefix is read first
     * @return the position of its Feature buffer (after the prefix) in w.segment()
     */
    public long feature(ByteWindow w, long off, long end) throws IOException {
        // end is the next leaf's feature, which is this one's end only when the
        // features are in leaf order. The spec does not require that, so end is
        // trusted up to what the window reads anyway, and the size prefix decides
        long len = Math.min(end - off, w.maxRead());
        if (len < 4) {
            len = 4;
        }
        long p = w.get(off, (int) len);
        int size = w.segment().get(FlatBuffers.INT, p);
        if (size < 0 || size > Integer.MAX_VALUE - 4 || off + 4 + size > fileSize) {
            throw new IOException("Invalid feature size " + size + " at " + off);
        }
        if (4 + size > len) {
            p = w.get(off, 4 + size);
        }
        return p + 4;
    }

    /**
     * Frees the index copy, the source is closed by its owner
     */
    @Override
    public void close() {
        if (index != null) {
            index.close();
        }
    }

}
