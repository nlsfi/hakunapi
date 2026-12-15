package fi.nls.hakunapi.flatgeobuf;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FeatureType;

public class FlatgeobufFeatureCollectionWriter extends FlatgeobufFeatureWriterBase implements FeatureCollectionWriter {

    @Override
    public void startFeatureCollection(FeatureType ft, String layername) throws Exception {
        // features_count 0, the number of features is not known while streaming
        fgb.writeHeader(getHeader(ft, layername, 0L));
    }

    @Override
    public void endFeatureCollection() throws Exception {
        // NOP
    }

    @Override
    public void startFeature(String fid) throws Exception {
        fgb.startFeature();
        writeId(fid);
    }

    @Override
    public void startFeature(long fid) throws Exception {
        fgb.startFeature();
        writeId(fid);
    }

    @Override
    public void startFeature(int fid) throws Exception {
        fgb.startFeature();
        writeId(fid);
    }

    @Override
    public void endFeature() throws Exception {
        fgb.endFeature();
    }

}
