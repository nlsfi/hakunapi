package fi.nls.hakunapi.flatgeobuf;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.SingleFeatureWriter;

/**
 * One feature with an index, the root and the one leaf. The feature is
 * encoded into memory first, its bbox goes into the header and the tree.
 */
public class FlatgeobufIndexedSingleFeatureWriter extends FlatgeobufFeatureWriterBase implements SingleFeatureWriter {

    private OutputStream out;
    private ByteArrayOutputStream feature;
    private FlatgeobufHeader header;

    @Override
    public void init(OutputStream out, SRIDCode srid) throws Exception {
        this.out = out;
        this.srid = srid;
        this.feature = new ByteArrayOutputStream();
        this.fgb = new FlatgeobufEncoder(feature, true);
    }

    @Override
    public void startFeature(FeatureType ft, String layername, String fid) throws Exception {
        header = getHeader(ft, layername, 1L);
        fgb.start(header);
        fgb.startFeature();
        writeId(fid);
    }

    @Override
    public void startFeature(FeatureType ft, String layername, long fid) throws Exception {
        header = getHeader(ft, layername, 1L);
        fgb.start(header);
        fgb.startFeature();
        writeId(fid);
    }

    @Override
    public void endFeature() throws Exception {
        fgb.endFeature();
        fgb.flush();

        double minX = fgb.getMinX();
        double minY = fgb.getMinY();
        double maxX = fgb.getMaxX();
        double maxY = fgb.getMaxY();
        // Without a geometry there is no envelope
        double[] envelope = minX <= maxX ? new double[] { minX, minY, maxX, maxY } : null;
        FlatgeobufEncoder headerEncoder = new FlatgeobufEncoder(out);
        headerEncoder.writeHeader(header.withIndex(1L, PackedRTree.DEFAULT_NODE_SIZE, envelope));
        headerEncoder.flush();

        // The root (node 0) has the leaf (node 1) as its child, the leaf the feature at 0
        byte[] nodes = new byte[2 * PackedRTree.NODE_ITEM_LEN];
        PackedRTree.setNode(nodes, 0, minX, minY, maxX, maxY, 1L);
        PackedRTree.setNode(nodes, PackedRTree.NODE_ITEM_LEN, minX, minY, maxX, maxY, 0L);
        out.write(nodes);
        feature.writeTo(out);
    }

    @Override
    public void close() throws Exception {
        // NOP
        // Everything is written by endFeature
    }

}
