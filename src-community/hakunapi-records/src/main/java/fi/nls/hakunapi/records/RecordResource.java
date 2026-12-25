package fi.nls.hakunapi.records;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.CollectionItemsProvider;

/** For a service without the Features API */
@Path("/collections/{catalogId}/items/{recordId}")
public class RecordResource extends RecordPath {

    @Inject
    private FeatureServiceConfig service;

    @GET
    public Response handle(
            @PathParam("catalogId") String catalogId,
            @PathParam("recordId") String recordId,
            @Context UriInfo uriInfo,
            @Context Request request,
            @Context HttpHeaders headers,
            @Context SecurityContext security) {
        return CollectionItemsProvider.find(service, catalogId, recordId, uriInfo, request, headers, security);
    }

}
