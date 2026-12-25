package fi.nls.hakunapi.records;

import java.util.List;
import java.util.Map;

import jakarta.ws.rs.Path;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.operation.DynamicPathOperation;
import fi.nls.hakunapi.core.operation.DynamicResponseOperation;
import fi.nls.hakunapi.core.param.APIParam;

/**
 * The records of a catalog in the OpenAPI document only: it has no method, the Features operations pass the requests on. See
 * {@link RecordsResource}.
 */
@Path("/collections/{catalogId}/items")
public class RecordsPath implements DynamicPathOperation, DynamicResponseOperation {

    @Override
    public List<String> getValidPaths(FeatureServiceConfig service) {
        return List.of("/collections/{catalogId}/items");
    }

    @Override
    public List<APIParam> getParameters(String path, FeatureServiceConfig service) {
        return RecordsParams.withPath(RecordsParams.ITEMS, "catalogId");
    }

    @Override
    public Map<String, Class<?>> getResponsesByContentType(FeatureServiceConfig service) {
        return Map.of(RecordsResponder.GEOJSON, RecordCollectionSchema.class, "text/html", String.class);
    }

}
