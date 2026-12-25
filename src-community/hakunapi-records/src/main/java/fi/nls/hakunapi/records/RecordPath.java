package fi.nls.hakunapi.records;

import java.util.List;
import java.util.Map;

import jakarta.ws.rs.Path;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.operation.DynamicPathOperation;
import fi.nls.hakunapi.core.operation.DynamicResponseOperation;
import fi.nls.hakunapi.core.param.APIParam;

/**
 * A record in the OpenAPI document only: it has no method, the Features operations pass the requests on. See
 * {@link RecordResource}.
 */
@Path("/collections/{catalogId}/items/{recordId}")
public class RecordPath implements DynamicPathOperation, DynamicResponseOperation {

    @Override
    public List<String> getValidPaths(FeatureServiceConfig service) {
        return List.of("/collections/{catalogId}/items/{recordId}");
    }

    @Override
    public List<APIParam> getParameters(String path, FeatureServiceConfig service) {
        return RecordsParams.withPath(RecordsParams.ITEM, "catalogId", "recordId");
    }

    @Override
    public Map<String, Class<?>> getResponsesByContentType(FeatureServiceConfig service) {
        return Map.of(RecordsResponder.GEOJSON, RecordSchema.class, "text/html", String.class);
    }

}
