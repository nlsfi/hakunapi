package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HEAD;
import jakarta.ws.rs.NotAcceptableException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.EntityTag;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.ResponseBuilder;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.StreamingOutput;
import jakarta.ws.rs.core.UriInfo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;

import fi.nls.hakunapi.core.CacheSettings;
import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.PaginationStrategyOffset;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.operation.DynamicPathOperation;
import fi.nls.hakunapi.core.operation.DynamicResponseOperation;
import fi.nls.hakunapi.core.param.FParam;
import fi.nls.hakunapi.core.param.GetFeatureParam;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.param.OffsetParam;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.request.WriteReport;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.telemetry.ServiceTelemetry;
import fi.nls.hakunapi.core.telemetry.RequestTelemetry;
import fi.nls.hakunapi.core.telemetry.TelemetrySpan;
import fi.nls.hakunapi.core.util.GetCollectionItemsUtil;
import fi.nls.hakunapi.core.util.Links;
import fi.nls.hakunapi.geojson.FeatureCollectionGeoJSON;
import fi.nls.hakunapi.simple.servlet.jakarta.AbandonableOutputStream;
import fi.nls.hakunapi.simple.servlet.jakarta.CacheManager;
import fi.nls.hakunapi.simple.servlet.jakarta.ResponseUtil;
import fi.nls.hakunapi.simple.servlet.jakarta.SimpleFeatureWriter;

@Path("/collections/{collectionId}/items")
public class GetCollectionItemsOperation implements DynamicPathOperation, DynamicResponseOperation {

    protected static final Logger LOG = LoggerFactory.getLogger(GetCollectionItemsOperation.class);


    @Inject
    protected FeatureServiceConfig service;

    @Inject
    protected CacheManager cacheManager;

    @Override
    public List<String> getValidPaths(FeatureServiceConfig service) {
        Collection<FeatureType> collections = service.getCollections();
        List<String> paths = new ArrayList<>(collections.size());
        for (FeatureType collection : collections) {
            paths.add("/collections/" + collection.getName() + "/items");
        }
        return paths;
    }

    @Override
    public List<GetFeatureParam> getParameters(String path, FeatureServiceConfig service) {
        String id = path.split("/")[2];
        FeatureType collection = service.getCollection(id);
        return ParamUtil.getParameters(collection, service);
    }

    
    @Override
    public Map<String, Class<?>> getResponsesByContentType(FeatureServiceConfig service) {
        Map<String, Class<?>> map = new HashMap<>();
        for (OutputFormat f : service.getOutputFormats()) {
            map.put(f.getMimeType(), FeatureCollectionGeoJSON.class);
        }
        return map;
    }

    @HEAD
    public Response handleHEAD(@PathParam("collectionId") String collectionId,
            @Context UriInfo uriInfo,
            @Context Request wsRequest,
            @Context HttpHeaders headers,
            @Context SecurityContext security) {
        try {
            GetFeatureRequest request = parseRequest(service, collectionId, uriInfo, wsRequest, headers);
            if (request == null) {
                return CollectionItemsProvider.find(service, collectionId, null, uriInfo, wsRequest, headers, security);
            }
            GetFeatureCollection c = request.getCollections().get(0);
            FeatureType ft = c.getFt();
            int numberMatched = ft.getFeatureProducer().getNumberMatched(request, c);
            ResponseBuilder builder = Response.ok();
            request.getResponseHeaders().forEach((k, v) -> builder.header(k, v));
            builder.header("OGC-NumberMatched", numberMatched);
            return builder.build();
        } catch (IllegalArgumentException e) {
            return ResponseUtil.exception(Status.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            LOG.warn(e.getMessage(), e);
            return ResponseUtil.failure(e);
        }
    }

    @GET
    public Response handleGET(@PathParam("collectionId") String collectionId,
            @Context UriInfo uriInfo,
            @Context Request wsRequest,
            @Context HttpHeaders headers,
            @Context SecurityContext security) {
        GetFeatureRequest request;
        try {
            request = parseRequest(service, collectionId, uriInfo, wsRequest, headers);
            if (request == null) {
                return CollectionItemsProvider.find(service, collectionId, null, uriInfo, wsRequest, headers, security);
            }
        } catch (IllegalArgumentException e) {
            return ResponseUtil.exception(Status.BAD_REQUEST, e.getMessage());
        } catch (NotAcceptableException e) {
            return ResponseUtil.exception(Status.NOT_ACCEPTABLE, e.getMessage());
        }

        GetFeatureCollection c = request.getCollections().get(0);
        FeatureType ft = c.getFt();

        EntityTag etag = getETag(service, ft, request, uriInfo);
        ResponseBuilder notModified = etag == null ? null : wsRequest.evaluatePreconditions(etag);
        if (notModified != null) {
            request.getResponseHeaders().forEach((k, v) -> notModified.header(k, v));
            return notModified.build();
        }

        List<Link> links = getLinks(service, request);
        
        final ServiceTelemetry fst = service.getTelemetry();
        final RequestTelemetry ftt = fst.forRequest(request);

        Object output;
        if (ft.getCacheSettings() != null) {
            LoadingCache<CacheKey, byte[]> cache = cacheManager.getCache(ft.getName(), () -> getFeatureCache(ft, links, ftt));
            CacheKey key = new CacheKey(request);
            try {
                output = cache.get(key);
            } catch (RuntimeException e) {
                // The checked ones are wrapped into a CompletionException
                LOG.warn(e.getMessage(), e);
                return ResponseUtil.failure(e);
            }
        } else {
            output = new StreamingOutput() {
                @Override
                public void write(OutputStream out) throws WebApplicationException {
                    try {
                        writeResponseBody(request, service, links, out, ftt);
                    } catch (Exception e) {
                        LOG.warn(e.getMessage(), e);
                        throw new WebApplicationException("Unexpected error occured", e);
                    }
                }
            };
        }

        ResponseBuilder builder = Response.ok();
        request.getResponseHeaders().forEach((k, v) -> builder.header(k, v));
        request.getFormat().getResponseHeaders(request, new ArrayList<>(links)).forEach((k, v) -> builder.header(k, v));
        builder.tag(etag);
        if (etag != null && !service.getLanguages().isEmpty()) {
            builder.header(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE);
        }
        builder.entity(output);
        return builder.build();
    }

    /**
     * Weak: the same features, but timeStamp differs, and Content-Encoding may.
     *
     * @return null if the version of the collection is not known, or the response may come from a cache that is older
     */
    protected static EntityTag getETag(FeatureServiceConfig service, FeatureType ft, GetFeatureRequest request, UriInfo uriInfo) {
        String version = ft.getVersion();
        if (version == null || ft.getCacheSettings() != null) {
            return null;
        }
        // Links have the address of the service, and the language and the format may have been negotiated
        String key = String.join("\n",
                version,
                service.getCurrentServerURL(request.getQueryHeaders()::get),
                uriInfo.getPath(),
                String.valueOf(uriInfo.getRequestUri().getRawQuery()),
                request.getFormat().getId(),
                String.valueOf(request.getQueryParam(LangParam.PARAM_NAME)));
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return new EntityTag(Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(hash, 16)), true);
        } catch (NoSuchAlgorithmException e) {
            // Every JVM has SHA-256
            throw new IllegalStateException(e);
        }
    }
    
    protected LoadingCache<CacheKey, byte[]> getFeatureCache(FeatureType ft, List<Link> links, RequestTelemetry ftt) {
        CacheSettings settings = ft.getCacheSettings();
        return Caffeine.newBuilder()
                .maximumSize(settings.getMaximumSize())
                .refreshAfterWrite(settings.getRefreshAfterMs(), TimeUnit.MILLISECONDS)
                .expireAfterWrite(settings.getExpireAfterMs(), TimeUnit.MILLISECONDS)
                .build(cacheKey -> {
                    try( TelemetrySpan span = ftt.span()) {
                        ByteArrayOutputStream baos = new ByteArrayOutputStream();
                        writeResponseBody(cacheKey.request, service, links, baos, ftt);
                        return baos.toByteArray();
                    }
                });
    }
    
    public static GetFeatureRequest parseRequest(FeatureServiceConfig service, String collectionId, UriInfo uriInfo, Request wsRequest, HttpHeaders headers) {
        FeatureType ft = service.getCollection(collectionId);
        if (ft == null) {
            return null;
        }

        GetFeatureCollection c = new GetFeatureCollection(ft);

        GetFeatureRequest request = new GetFeatureRequest();
        request.setFormat(OperationUtil.determineOutputFormat(wsRequest, service.getOutputFormats()));
        request.addPathParam("collectionId", collectionId);
        request.addCollection(c);
        request.setQueryHeaders(OperationUtil.toSimpleMap(headers.getRequestHeaders()));

        OperationUtil.getQueryParams(service, uriInfo).forEach((k, v) -> request.addQueryParam(k, v));

        // HTML renders chrome that needs the negotiated language. Resolved here,
        // where both the lang parameter and Accept-Language are in hand, and put
        // on the request so writeResponseBody can hand it to the HTML writer.
        String lang = OperationUtil.resolveLang(service,
                uriInfo.getQueryParameters().getFirst(LangParam.PARAM_NAME), headers);
        if (lang != null) {
            request.addQueryParam(LangParam.PARAM_NAME, lang);
        }

        // Resolved once for both: the list is rebuilt on every call
        List<GetFeatureParam> params = ParamUtil.getParameters(ft, service);
        GetFeaturesUtil.modify(service, request, params, uriInfo.getQueryParameters());

        checkUnknownParameters(service, params, uriInfo.getQueryParameters());

        checkUnknownOutputFormat(request);

        return request;
    }
    
    public static void writeResponseBody(GetFeatureRequest request, FeatureServiceConfig service, List<Link> links, OutputStream out, RequestTelemetry ftt) throws Exception {
        GetFeatureCollection c = request.getCollections().get(0);
        FeatureType ft = c.getFt();
        FeatureProducer producer = c.getFt().getFeatureProducer();

        SRIDCode srid = service.getSridCode(request.getSRID()).orElseThrow();

        AbandonableOutputStream body = new AbandonableOutputStream(out);
        try (FeatureStream features = producer.getFeatures(request, c);
                FeatureCollectionWriter writer = request.getFormat().getFeatureCollectionWriter();
                TelemetrySpan span = ftt.span();
                AutoCloseable cut = body::abandonUnlessWritten) {
            // Buffer some features here so there's higher chance of not being committed to 200 OK response if something goes wrong
            features.hasNext();

            writer.init(body, srid);

            GetFeaturesUtil.setPageContext(writer, service, request);

            writer.startFeatureCollection(ft, c.getName());
            WriteReport report = SimpleFeatureWriter.writeFeatureCollection(writer, ft, c.getProperties(), features, request, c);
            writer.endFeatureCollection();
            if (report.next != null) {
                links.add(GetCollectionItemsUtil.getNextLink(c, report.next, links));
            }
            writer.end(true, links, report.numberReturned);
            body.setWritten();

            span.counts(report);
        }
    }

    // A scan rather than a Set of the names: a dozen parameters, a few query keys, per request
    private static boolean isKnown(List<GetFeatureParam> parameters, String key) {
        for (int i = 0; i < parameters.size(); i++) {
            if (key.equals(parameters.get(i).getParamName())) {
                return true;
            }
        }
        return false;
    }

    public static void checkUnknownParameters(FeatureServiceConfig service, List<GetFeatureParam> parameters,
            MultivaluedMap<String, String> queryParameters) {
        for (String key : queryParameters.keySet()) {
            if (key.equals(service.getApiKeyQueryParam())) {
                continue;
            }
            // The metadata resources take lang whether or not the service declares
            // languages, so the items do too. Feature data is not localized.
            if (LangParam.PARAM_NAME.equals(key)) {
                continue;
            }
            if (isKnown(parameters, key)) {
                continue;
            }
            String value = queryParameters.getFirst(key);
            if (value == null || value.isEmpty()) {
                continue;
            }
            String err = String.format("Unknown parameter '%s'", key);
            throw new IllegalArgumentException(err);
        }
    }

    public static void checkUnknownOutputFormat(GetFeatureRequest request) {
        if (request.getFormat() == null) {
            throw new NotAcceptableException();
        }
    }

    public static List<Link> getLinks(FeatureServiceConfig service, GetFeatureRequest request) {
        Map<String, String> queryParams = request.getQueryParams();
        Map<String, String> queryHeaders = request.getQueryHeaders();

        GetFeatureCollection c = request.getCollections().get(0);
        String path = Links.getItemsPath(service.getCurrentServerURL(queryHeaders::get), c.getFt().getName());
        String mimeType = request.getFormat().getMimeType();

        List<Link> links = new ArrayList<>();

        Link self = Links.getSelfLink(path, queryParams, mimeType);
        links.add(self);

        String fParamOriginalValue = queryParams.get(FParam.QUERY_PARAM_NAME);
        for (OutputFormat f : service.getOutputFormats()) {
            if (!f.getId().equals(request.getFormat().getId())) {
                queryParams.remove(FParam.QUERY_PARAM_NAME);
                links.add(Links.getAlternateLink(path, queryParams, f.getMimeType(), f.getId()));
                queryParams.put(FParam.QUERY_PARAM_NAME, f.getId());
                links.add(Links.getAlternateLink(path, queryParams, f.getMimeType(), f.getId()));
            }
        }
        queryParams.put(FParam.QUERY_PARAM_NAME, fParamOriginalValue);

        // Only offset pages can be walked backwards, a cursor knows just where the next page starts
        if (request.getOffset() > 0 && request.getLimit() != LimitParam.UNLIMITED
                && c.getPaginationStrategy() == PaginationStrategyOffset.INSTANCE) {
            Map<String, String> prevParams = new LinkedHashMap<>(queryParams);
            prevParams.put(OffsetParam.PARAM_NAME, Integer.toString(Math.max(0, request.getOffset() - request.getLimit())));
            links.add(Links.getPrevLink(path, prevParams, mimeType));
        }

        return links;
    }

    protected class CacheKey {
        
        private GetFeatureRequest request;
        private OutputFormat format;
        private Map<String, String> queryParams;
        
        public CacheKey(GetFeatureRequest request) {
            this.request = request;
            this.format = request.getFormat();
            this.queryParams = new HashMap<>(request.getQueryParams());
        }

        @Override
        public int hashCode() {
            final int prime = 31;
            int result = 1;
            result = prime * result + format.hashCode();
            result = prime * result + queryParams.hashCode();
            return result;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (obj == null) {
                return false;
            }
            if (getClass() != obj.getClass()) {
                return false;
            }
            CacheKey other = (CacheKey) obj;
            if (!format.equals(other.format)) {
                return false;
            }
            if (!queryParams.equals(other.queryParams)) {
                return false;
            }
            return true;
        }

    }

}
