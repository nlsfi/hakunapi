package fi.nls.hakunapi.flatgeobuf;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.NextCursor;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.SingleFeatureWriter;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.util.GetCollectionItemsUtil;
import fi.nls.hakunapi.core.util.Links;
import fi.nls.hakunapi.core.util.StringPair;

public class OutputFormatFlatgeobuf implements OutputFormat {

    public static final OutputFormat INSTANCE = new OutputFormatFlatgeobuf();

    public static final String ID = "fgb";
    public static final String MEDIA_TYPE = "application/flatgeobuf";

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
        return "flatgeobuf";
    }

    @Override
    public String getMimeType() {
        return MEDIA_TYPE;
    }

    @Override
    public FeatureCollectionWriter getFeatureCollectionWriter() {
        return new FlatgeobufFeatureCollectionWriter();
    }

    @Override
    public SingleFeatureWriter getSingleFeatureWriter() {
        return new FlatgeobufSingleFeatureWriter();
    }

    /**
     * The file has no room for links or counts, so they go to headers as with
     * GeoPackage. Unlike there, the page is walked once, without a count query:
     * a count ignores offset, and with limit=-1 it would cost about as much as
     * the response itself, so limit=-1 gets no count headers.
     *
     * @throws IllegalArgumentException for more than one collection, a
     *         FlatGeobuf file holds one layer
     */
    @Override
    public Map<String, String> getResponseHeaders(GetFeatureRequest request, List<Link> links) throws IllegalArgumentException {
        if (request.getCollections().size() != 1) {
            throw new IllegalArgumentException("FlatGeobuf output supports one collection per request!");
        }
        String filename = request.getCollections().get(0).getName() + ".fgb";

        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", getMimeType());
        headers.put("Content-Disposition", "attachment; filename=\"" + filename + "\"");
        // LimitParam sets at least 1 or UNLIMITED, an item by id request has no limit (0) and no pages
        if (request.getLimit() > 0) {
            int numberReturned = addNextLink(request, links, headers);
            headers.put("OGC-NumberReturned", Integer.toString(numberReturned));
        }
        return headers;
    }

    /**
     * @return the number of features on the page
     */
    private int addNextLink(GetFeatureRequest request, List<Link> links, Map<String, String> headers) {
        GetFeatureCollection c = request.getCollections().get(0);
        int limit = request.getLimit();
        int numberReturned = 0;
        NextCursor next = null;
        // TODO: Optimization available: offset pagination already knows the next cursor
        // TODO: Optimization available: don't fetch all properties, only the ones required by pagination
        try (FeatureStream features = c.getFt().getFeatureProducer().getFeatures(request, c)) {
            for (; numberReturned < limit && features.hasNext(); numberReturned++) {
                // Behave nicely, "read" by calling .next(), but ignore the result
                features.next();
            }
            if (numberReturned == limit && features.hasNext()) {
                // The first feature of next page
                next = c.getPaginationStrategy().getNextCursor(request, c, features.next());
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

        // A full page gets the links, as with GeoPackage
        if (numberReturned == limit) {
            if (next != null) {
                links.add(GetCollectionItemsUtil.getNextLink(c, next, links));
            }
            StringPair link = Links.toLinkHeader(links);
            headers.put(link.getLeft(), link.getRight());
        }
        return numberReturned;
    }

}
