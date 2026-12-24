package fi.nls.hakunapi.lohko;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.FloatingPointFormatter;

final class LohkoFeatureCollectionWriter extends LohkoWriter implements FeatureCollectionWriter {

    LohkoFeatureCollectionWriter(FloatingPointFormatter degrees, FloatingPointFormatter meters) {
        super(degrees, meters);
    }

    @Override
    public void startFeatureCollection(FeatureType ft, String layername) {
        start(ft);
    }

    @Override
    public void endFeatureCollection() {
        // The rest is written by end
    }

    @Override
    public void startFeature(String fid) {
        id(fid);
    }

    @Override
    public void startFeature(long fid) {
        id(fid);
    }

}
