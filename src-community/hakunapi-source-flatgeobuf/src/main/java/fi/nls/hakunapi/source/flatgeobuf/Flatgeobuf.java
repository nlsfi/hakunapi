package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;
import java.util.stream.LongStream;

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

    public LongStream boundingBoxStream(Envelope e) {
        return FlatgeobufGeometryIndex.bboxStream(file, meta.offset(), (int) meta.featuresCount(), meta.indexNodeSize(), e).map(indexOffset -> featuresOffset + indexOffset);
    }

}
