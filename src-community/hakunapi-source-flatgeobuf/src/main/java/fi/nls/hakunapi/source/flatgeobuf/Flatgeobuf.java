package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;

import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.bytes.ByteSource;

public class Flatgeobuf implements AutoCloseable {

    public final FlatgeobufHeader meta;
    public final ByteSource source;
    public final long fileSize;
    public final long geometryIndexSize;
    public final long featuresOffset;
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
        this.meta = FlatgeobufHeader.read(source);
        this.geometryIndexSize = FlatgeobufGeometryIndex.calcSize((int) meta.featuresCount(), meta.indexNodeSize());
        this.featuresOffset = meta.offset() + geometryIndexSize;
        this.index = indexSource != null ? new FlatgeobufMemoryIndex(indexSource, meta.offset(), geometryIndexSize) : null;
    }

    public FlatgeobufIndexSearch search(FlatgeobufReader reader, Envelope e) throws IOException {
        return new FlatgeobufIndexSearch(reader, index, meta.offset(), (int) meta.featuresCount(), meta.indexNodeSize(), featuresOffset, e);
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
