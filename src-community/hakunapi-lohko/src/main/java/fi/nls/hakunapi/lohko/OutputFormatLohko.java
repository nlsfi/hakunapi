package fi.nls.hakunapi.lohko;

import java.util.List;
import java.util.Map;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FloatingPointFormatter;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.SingleFeatureWriter;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.schemas.Link;

public class OutputFormatLohko implements OutputFormat {

    public static final String ID = "lohko";

    private static final Map<String, String> PARAMETERS = Map.of("version", Integer.toString(LohkoWriter.VERSION));

    private final FloatingPointFormatter degrees;
    private final FloatingPointFormatter meters;

    OutputFormatLohko(FloatingPointFormatter degrees, FloatingPointFormatter meters) {
        this.degrees = degrees;
        this.meters = meters;
    }

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getMediaMainType() {
        return "application";
    }

    @Override
    public String getMediaSubType() {
        return "vnd.hakunapi.lohko";
    }

    @Override
    public Map<String, String> getMimeParameters() {
        return PARAMETERS;
    }

    @Override
    public String getMimeType() {
        return "application/vnd.hakunapi.lohko; version=" + LohkoWriter.VERSION;
    }

    @Override
    public FeatureCollectionWriter getFeatureCollectionWriter() {
        return new LohkoFeatureCollectionWriter(degrees, meters);
    }

    @Override
    public SingleFeatureWriter getSingleFeatureWriter() {
        return new LohkoSingleFeatureWriter(degrees, meters);
    }

    /**
     * The number of features and the next page are in the last frame, so the query is not run for the headers.
     *
     * @throws IllegalArgumentException for more than one collection: the columns are told once
     */
    @Override
    public Map<String, String> getResponseHeaders(GetFeatureRequest request, List<Link> links) {
        if (request.getCollections().size() != 1) {
            throw new IllegalArgumentException("The format " + ID + " has one collection per request");
        }
        return OutputFormat.super.getResponseHeaders(request, links);
    }

}
