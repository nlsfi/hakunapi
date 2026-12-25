package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.extension.ApiExtension;

/**
 * An {@link ApiExtension} some of whose collections have items that are not features. JAX-RS cannot have two
 * resources at /collections/{collectionId}/items, so the Features operations pass on the ids that are not theirs.
 */
public interface CollectionItemsProvider {

    /** @return null if the collection is not of this extension, or not for the one asking */
    public Response getItems(FeatureServiceConfig service, String collectionId, UriInfo uriInfo, Request request,
            HttpHeaders headers, SecurityContext security);

    /** As {@link #getItems}, a 404 when it is the item that does not exist */
    public Response getItem(FeatureServiceConfig service, String collectionId, String itemId, UriInfo uriInfo,
            Request request, HttpHeaders headers, SecurityContext security);

    /** @param itemId null for all items */
    static Response find(FeatureServiceConfig service, String collectionId, String itemId, UriInfo uriInfo,
            Request request, HttpHeaders headers, SecurityContext security) {
        for (ApiExtension extension : service.getApiExtensions()) {
            if (extension instanceof CollectionItemsProvider provider) {
                Response response = itemId == null
                        ? provider.getItems(service, collectionId, uriInfo, request, headers, security)
                        : provider.getItem(service, collectionId, itemId, uriInfo, request, headers, security);
                if (response != null) {
                    return response;
                }
            }
        }
        return OperationUtil.unknownCollection(service);
    }

}
