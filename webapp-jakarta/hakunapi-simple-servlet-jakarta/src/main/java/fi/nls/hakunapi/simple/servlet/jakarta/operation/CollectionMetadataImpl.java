package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotAcceptableException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.GenericEntity;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.extension.RequestContext;
import fi.nls.hakunapi.core.i18n.LangNegotiation;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.schemas.CollectionInfo;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.util.Links;
import fi.nls.hakunapi.html.model.HTMLContext;
import fi.nls.hakunapi.simple.servlet.jakarta.MediaTypes;

@Path("/collections")
public class CollectionMetadataImpl {

    @Inject
    private FeatureServiceConfig service;

    @GET
    @Path("/{collectionId}")
    @Produces({ MediaType.APPLICATION_JSON, MediaTypes.APPLICATION_OGC_CATALOG })
    @ResponseClass(CollectionInfo.class)
    public Response handle(
            @PathParam("collectionId") String collectionId,
            @QueryParam("lang") @ParamClass(LangParam.class) String langParam,
            @Context UriInfo uriInfo,
            @Context HttpHeaders headers,
            @Context SecurityContext security) {
        Localized localized = localize(collectionId, langParam, uriInfo, headers, security,
                MediaType.APPLICATION_JSON);
        if (localized == null) {
            return OperationUtil.unknownCollection(service);
        }

        MediaType json = getJsonType(localized.info, headers);
        if (json == null) {
            return handleHTML(collectionId, langParam, uriInfo, headers, security);
        }

        Response.ResponseBuilder rb = Response.ok(localized.info, json);
        if (localized.lang != null) {
            rb.header("Content-Language", localized.lang);
        }
        if (OperationUtil.isPerRequester(service)) {
            rb.header("Cache-Control", "private");
        }
        return rb.build();
    }

    @GET
    @Path("/{collectionId}")
    @Produces(MediaType.TEXT_HTML)
    // Response rather than HTMLContext so that Content-Language can be set;
    // OpenAPI30Generator reads the schema off ResponseClass when it sees Response
    @ResponseClass(CollectionInfo.class)
    public Response handleHTML(
            @PathParam("collectionId") String collectionId,
            @QueryParam("lang") @ParamClass(LangParam.class) String langParam,
            @Context UriInfo uriInfo,
            @Context HttpHeaders headers,
            @Context SecurityContext security) {
        Localized localized = localize(collectionId, langParam, uriInfo, headers, security, MediaType.TEXT_HTML);
        if (localized == null) {
            return OperationUtil.unknownCollection(service);
        }

        String basePath = service.getCurrentServerURL(headers::getHeaderString);
        HTMLContext<CollectionInfo> html = new HTMLContext<>(service.localized(localized.serviceLang), basePath, localized.info,
                localized.lang, localized.available);

        // GenericEntity preserves HTMLContext<CollectionInfo> as a ParameterizedType.
        // HTMLMessageBodyWriter picks the template off that type argument, so a bare
        // Response.ok(html) erases it and no writer matches.
        Response.ResponseBuilder rb = Response.ok(
                new GenericEntity<HTMLContext<CollectionInfo>>(html) {
                }, MediaType.TEXT_HTML_TYPE);
        if (localized.lang != null) {
            rb.header("Content-Language", localized.lang);
        }
        if (OperationUtil.isPerRequester(service)) {
            rb.header("Cache-Control", "private");
        }
        return rb.build();
    }

    /**
     * OGC API - Records has a media type of its own, only for a collection of records. JAX-RS negotiates before the
     * collection is known, so a request for another collection may get here with it.
     *
     * @return null if the client would rather have HTML
     */
    private static MediaType getJsonType(CollectionInfo info, HttpHeaders headers) throws NotAcceptableException {
        MediaType catalog = MediaType.valueOf(MediaTypes.APPLICATION_OGC_CATALOG);
        for (MediaType acceptable : headers.getAcceptableMediaTypes()) {
            if (acceptable.isCompatible(MediaType.APPLICATION_JSON_TYPE)) {
                return MediaType.APPLICATION_JSON_TYPE;
            }
            if (acceptable.isCompatible(catalog) && "record".equals(info.getItemType())) {
                return catalog;
            }
            if (acceptable.isCompatible(MediaType.TEXT_HTML_TYPE)) {
                return null;
            }
        }
        throw new NotAcceptableException();
    }

    /**
     * Negotiates the language and builds the CollectionInfo.
     *
     * Kept internal so that each public method can build its own Response and
     * set Content-Language, null if there is no such collection; handleHTML used to delegate to handle(), which
     * returned a bare CollectionInfo with nowhere to hang a header.
     */
    private Localized localize(String collectionId, String langParam, UriInfo uriInfo, HttpHeaders headers,
            SecurityContext security, String contentType) {
        List<String> available = service.getLanguages();
        String lang = LangNegotiation.resolve(available, langParam, OperationUtil.getAcceptableLanguages(headers));

        FeatureServiceConfig localizedService = service.localized(lang);
        FeatureType localizedFt = localizedService.getCollection(collectionId);

        Map<String, String> queryParams = OperationUtil.getQueryParams(localizedService, uriInfo);

        RequestContext request = OperationUtil.getRequestContext(service, uriInfo, headers, security);

        CollectionInfo info;
        if (localizedFt != null) {
            String path = service.getCurrentServerURL(headers::getHeaderString) + "/collections/" + collectionId;
            List<Link> alternates = Links.getAlternateLangLinks(path, queryParams, contentType, available, lang);
            info = CollectionMetadataUtil.toCollectionInfo(headers, localizedService, localizedFt,
                    queryParams, lang, alternates);
            CollectionMetadataUtil.addExtensionProperties(info, service, localizedFt, request);
        } else {
            info = findExtraCollection(request, collectionId, OperationUtil.getExtensionQueryParams(service, uriInfo));
            if (info == null) {
                return null;
            }
        }

        return new Localized(info, info.getLang() == null ? lang : info.getLang(), lang, available);
    }


    private static class Localized {
        private final CollectionInfo info;
        private final String lang;
        private final String serviceLang;
        private final List<String> available;

        Localized(CollectionInfo info, String lang, String serviceLang, List<String> available) {
            this.info = info;
            this.lang = lang;
            this.serviceLang = serviceLang;
            this.available = available;
        }
    }

    private CollectionInfo findExtraCollection(RequestContext request, String collectionId,
            Map<String, String> queryParams) {
        for (ApiExtension extension : service.getApiExtensions()) {
            for (CollectionInfo info : extension.getCollections(request, queryParams)) {
                if (collectionId.equals(info.getId())) {
                    return info;
                }
            }
        }
        return null;
    }

}
