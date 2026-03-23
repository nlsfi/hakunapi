package fi.nls.hakunapi.flatgeobuf;

import java.util.ArrayList;
import java.util.List;

import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;

public class FlatgeobufMosaicFeatureProducer implements FeatureProducer {

    private final FlatgeobufFeatureProducer singleFileProducer = new FlatgeobufFeatureProducer();

    @Override
    public FeatureStream getFeatures(GetFeatureRequest request, GetFeatureCollection col) throws Exception {
        FlatgeobufMosaicFeatureType ft = (FlatgeobufMosaicFeatureType) col.getFt();
        List<FeatureStream> streams = new ArrayList<>();

        for (FlatgeobufFeatureType tile : ft.tiles) {
            GetFeatureCollection singleCol = new GetFeatureCollection(tile);
            singleCol.setProperties(col.getProperties());
            // Copy all filters from the mosaic collection to each tile
            for (Filter filter : col.getFilters()) {
                singleCol.addFilter(filter);
            }
            streams.add(singleFileProducer.getFeatures(request, singleCol));
        }

        return new ConcatenatedFeatureStream(streams, request.getOffset());
    }

    @Override
    public int getNumberMatched(GetFeatureRequest request, GetFeatureCollection col) throws Exception {
        FlatgeobufMosaicFeatureType ft = (FlatgeobufMosaicFeatureType) col.getFt();
        int count = 0;

        for (FlatgeobufFeatureType tile : ft.tiles) {
            GetFeatureCollection singleCol = new GetFeatureCollection(tile);
            singleCol.setProperties(col.getProperties());
            // Copy all filters from the mosaic collection to each tile
            for (Filter filter : col.getFilters()) {
                singleCol.addFilter(filter);
            }
            count += singleFileProducer.getNumberMatched(request, singleCol);
        }

        return count;
    }

}
