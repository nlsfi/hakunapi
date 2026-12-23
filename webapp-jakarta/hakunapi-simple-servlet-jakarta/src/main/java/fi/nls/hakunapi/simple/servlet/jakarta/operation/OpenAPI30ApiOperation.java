package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import java.util.List;

import jakarta.inject.Singleton;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.operation.OperationImpl;
import fi.nls.hakunapi.html.model.HTMLContext;
import fi.nls.hakunapi.simple.servlet.jakarta.MediaTypes;
import io.swagger.v3.oas.models.OpenAPI;

@Singleton
@Path("/")
public class OpenAPI30ApiOperation {

    
    private final FeatureServiceConfig service;
    private final List<OperationImpl> opToImpl;

    public OpenAPI30ApiOperation(FeatureServiceConfig service, List<OperationImpl> opToImpl) {
        this.service = service;
        this.opToImpl = opToImpl;
    }

    // The generator collects parameters and schemas into the document it builds, so each request gets its own
    @GET
    @Path("/api")
    @Produces(MediaTypes.APPLICATION_OPENAPI_V3)
    public OpenAPI json(@Context HttpHeaders headers) {
        return new OpenAPI30Generator(service, opToImpl).create(headers);
    }

    @GET
    @Path("/api.json")
    @Produces(MediaTypes.APPLICATION_OPENAPI_V3)
    public OpenAPI jsonExt(@Context HttpHeaders headers) {
        return new OpenAPI30Generator(service, opToImpl).create(headers);
    }
    
    @GET
    @Path("/api")
    @Produces(MediaType.TEXT_HTML)
    public HTMLContext<OpenAPI> html(@Context HttpHeaders headers) {
        String basePath = service.getCurrentServerURL(headers::getHeaderString);
        return new HTMLContext<>(service, basePath, new OpenAPI());
    }
    
    @GET
    @Path("/api.html")
    @Produces(MediaType.TEXT_HTML)
    public HTMLContext<OpenAPI> htmlExt(@Context HttpHeaders headers) {
        String basePath = service.getCurrentServerURL(headers::getHeaderString);
        return new HTMLContext<>(service, basePath, new OpenAPI());
    }

}
