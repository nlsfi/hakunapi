package fi.nls.hakunapi.lohko;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.FloatingPointFormatter;
import fi.nls.hakunapi.core.SingleFeatureWriter;

/**
 * One feature is a block of one. A class of its own: the id property looks which of the interfaces a writer has.
 */
final class LohkoSingleFeatureWriter extends LohkoWriter implements SingleFeatureWriter {

    LohkoSingleFeatureWriter(FloatingPointFormatter degrees, FloatingPointFormatter meters) {
        super(degrees, meters);
    }

    @Override
    public void startFeature(FeatureType ft, String layername, String fid) {
        start(ft);
        id(fid);
    }

    @Override
    public void startFeature(FeatureType ft, String layername, long fid) {
        start(ft);
        id(fid);
    }

}
