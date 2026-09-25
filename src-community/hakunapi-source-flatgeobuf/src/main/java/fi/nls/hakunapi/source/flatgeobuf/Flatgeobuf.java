package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;

import org.locationtech.jts.geom.Envelope;

public class Flatgeobuf {

    public final FlatgeobufHeader meta;
    public final LargeFile file;
    public final long fileSize;
    public final long geometryIndexSize;
    public final long featuresOffset;

    public Flatgeobuf(LargeFile file) throws IOException {
        this.file = file;
        this.fileSize = file.getSize();
        this.meta = FlatgeobufHeader.read(file);
        this.geometryIndexSize = FlatgeobufGeometryIndex.calcSize((int) meta.featuresCount(), meta.indexNodeSize());
        this.featuresOffset = meta.offset() + geometryIndexSize;
    }

    public FlatgeobufIndexSearch search(Envelope e) {
        return new FlatgeobufIndexSearch(file, meta.offset(), (int) meta.featuresCount(), meta.indexNodeSize(), featuresOffset, e);
    }

}
