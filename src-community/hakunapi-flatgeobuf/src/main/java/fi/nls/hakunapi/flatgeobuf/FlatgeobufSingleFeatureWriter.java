package fi.nls.hakunapi.flatgeobuf;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.SingleFeatureWriter;

public class FlatgeobufSingleFeatureWriter extends FlatgeobufFeatureWriterBase implements SingleFeatureWriter {

    @Override
    public void startFeature(FeatureType ft, String layername, String fid) throws Exception {
        writeHeader(ft, layername, 1L);
        fgb.startFeature();
        writeId(fid);
    }

    @Override
    public void startFeature(FeatureType ft, String layername, long fid) throws Exception {
        writeHeader(ft, layername, 1L);
        fgb.startFeature();
        writeId(fid);
    }

    @Override
    public void endFeature() throws Exception {
        fgb.endFeature();
    }

}
