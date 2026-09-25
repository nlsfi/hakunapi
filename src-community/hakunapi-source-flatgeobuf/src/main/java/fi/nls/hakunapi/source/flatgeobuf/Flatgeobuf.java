package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;

import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.bytes.ByteSource;

public class Flatgeobuf {

    public final FlatgeobufHeader meta;
    public final ByteSource source;
    public final long fileSize;
    public final long geometryIndexSize;
    public final long featuresOffset;

    public Flatgeobuf(ByteSource source) throws IOException {
        this.source = source;
        this.fileSize = source.size();
        this.meta = FlatgeobufHeader.read(source);
        this.geometryIndexSize = FlatgeobufGeometryIndex.calcSize((int) meta.featuresCount(), meta.indexNodeSize());
        this.featuresOffset = meta.offset() + geometryIndexSize;
    }

    public FlatgeobufIndexSearch search(FlatgeobufReader reader, Envelope e) throws IOException {
        return new FlatgeobufIndexSearch(reader, meta.offset(), (int) meta.featuresCount(), meta.indexNodeSize(), featuresOffset, e);
    }

}
