package fi.nls.hakunapi.flatgeobuf;

import java.io.File;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.SingleFeatureWriter;

/**
 * Indexed FlatGeobuf, built in temp files in dir before it is sent
 */
public class OutputFormatFlatgeobuf extends OutputFormatFlatgeobufBase {

    public static final String ID = "fgb";

    private final File dir;

    public OutputFormatFlatgeobuf(File dir) {
        this.dir = dir;
    }

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public FeatureCollectionWriter getFeatureCollectionWriter() {
        return new FlatgeobufIndexedFeatureCollectionWriter(dir.toPath());
    }

    @Override
    public SingleFeatureWriter getSingleFeatureWriter() {
        return new FlatgeobufIndexedSingleFeatureWriter();
    }

}
