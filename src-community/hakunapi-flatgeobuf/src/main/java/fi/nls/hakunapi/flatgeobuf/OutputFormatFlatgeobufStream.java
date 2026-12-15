package fi.nls.hakunapi.flatgeobuf;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.SingleFeatureWriter;

/**
 * FlatGeobuf without an index, streamed as the features are read
 */
public class OutputFormatFlatgeobufStream extends OutputFormatFlatgeobufBase {

    public static final OutputFormat INSTANCE = new OutputFormatFlatgeobufStream();

    public static final String ID = "fgb-stream";

    private OutputFormatFlatgeobufStream() {
        // Use INSTANCE
    }

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public FeatureCollectionWriter getFeatureCollectionWriter() {
        return new FlatgeobufFeatureCollectionWriter();
    }

    @Override
    public SingleFeatureWriter getSingleFeatureWriter() {
        return new FlatgeobufSingleFeatureWriter();
    }

}
