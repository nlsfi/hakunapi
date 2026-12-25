package fi.nls.hakunapi.records;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.ResponseBuilder;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.core.Variant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.MetadataFormat;
import fi.nls.hakunapi.core.extension.RequestContext;
import fi.nls.hakunapi.core.i18n.LangNegotiation;
import fi.nls.hakunapi.core.param.APIParam;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.util.Links;
import fi.nls.hakunapi.html.model.HTMLContext;
import fi.nls.hakunapi.simple.servlet.jakarta.MediaTypes;
import fi.nls.hakunapi.simple.servlet.jakarta.ResponseUtil;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.OperationUtil;

/** Answers /collections/{catalogId}/items and /collections/{catalogId}/items/{recordId} */
public class RecordsResponder {

    private static final Logger LOG = LoggerFactory.getLogger(RecordsResponder.class);

    public static final String GEOJSON = MediaTypes.APPLICATION_GEOJSON;
    /** Req 55 D of the standard has ogc-catalog here, but its tests A.11 and A.29 look for this */
    public static final String RECORD_PROFILE = "http://www.opengis.net/def/profile/OGC/0/ogc-record";

    private static final String F = "f";
    private static final String F_JSON = "json";
    private static final String F_GEOJSON = "geojson";
    private static final String F_HTML = "html";

    private static final MediaType GEOJSON_TYPE = MediaType.valueOf(GEOJSON);

    private final RecordSource source;
    private final RecordsHtml html = new RecordsHtml();

    public RecordsResponder(RecordSource source) {
        this.source = source;
    }

    /** Values of the f parameter */
    public static List<String> getFormats(FeatureServiceConfig service) {
        return service.getMetadataFormats().contains(MetadataFormat.HTML) ? List.of(F_JSON, F_HTML) : List.of(F_JSON);
    }

    /** @return null if there is no such catalog for the one asking */
    public Response getItems(FeatureServiceConfig service, String catalogId, UriInfo uriInfo, Request request,
            HttpHeaders headers, SecurityContext security) {
        return answer(service, catalogId, null, uriInfo, request, headers, security);
    }

    /** @return null if there is no such catalog for the one asking */
    public Response getItem(FeatureServiceConfig service, String catalogId, String recordId, UriInfo uriInfo,
            Request request, HttpHeaders headers, SecurityContext security) {
        return answer(service, catalogId, recordId, uriInfo, request, headers, security);
    }

    private Response answer(FeatureServiceConfig service, String catalogId, String recordId, UriInfo uriInfo,
            Request request, HttpHeaders headers, SecurityContext security) {
        ResponseBuilder response;
        try {
            RequestContext context = OperationUtil.getRequestContext(service, uriInfo, headers, security);
            Catalog catalog = getCatalog(context, catalogId);
            if (catalog == null) {
                return null;
            }
            Map<String, String> params = getParams(service, recordId == null ? RecordsParams.ITEMS : RecordsParams.ITEM,
                    uriInfo.getQueryParameters());
            String format = getFormat(service, params.get(F), request);
            if (format == null) {
                response = error(Status.NOT_ACCEPTABLE, "HTTP 406 Not Acceptable");
            } else if (recordId == null) {
                response = getRecords(service, context, catalog, params, format);
            } else {
                response = getRecord(service, context, catalog, recordId, params, format);
            }
        } catch (BadRequestException e) {
            response = error(Status.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            LOG.warn(e.getMessage(), e);
            response = error(Status.INTERNAL_SERVER_ERROR, "Unexpected error occured");
        }
        if (!source.isPublic()) {
            response.header(HttpHeaders.CACHE_CONTROL, "private");
        }
        return response.header(HttpHeaders.VARY, "Accept, Accept-Language").build();
    }

    private static ResponseBuilder error(Status status, String message) {
        return Response.fromResponse(ResponseUtil.exception(status, message));
    }

    private Catalog getCatalog(RequestContext context, String catalogId) throws Exception {
        for (Catalog catalog : source.getCatalogs(context)) {
            if (catalog.id().equals(catalogId)) {
                return catalog;
            }
        }
        return null;
    }

    private static Map<String, String> getParams(FeatureServiceConfig service, List<APIParam> known,
            MultivaluedMap<String, String> query) throws BadRequestException {
        Map<String, String> params = new LinkedHashMap<>();
        for (String name : query.keySet()) {
            String value = query.getFirst(name);
            if (query.get(name).size() > 1) {
                throw new BadRequestException(String.format("Parameter '%s' is given more than once", name));
            }
            if (value == null || value.isEmpty()) {
                continue;
            }
            if (!name.equals(service.getApiKeyQueryParam())
                    && known.stream().noneMatch(param -> param.getParamName().equals(name))) {
                throw new BadRequestException(String.format("Unknown parameter '%s'", name));
            }
            params.put(name, value);
        }
        return params;
    }

    /** @return F_JSON or F_HTML, null if the client accepts neither */
    private static String getFormat(FeatureServiceConfig service, String f, Request request) {
        List<String> formats = getFormats(service);
        if (f != null) {
            String format = F_GEOJSON.equals(f) ? F_JSON : f;
            if (!formats.contains(format)) {
                throw new BadRequestException("Invalid value for param 'f', expected one of " + formats);
            }
            return format;
        }
        List<Variant> variants = new ArrayList<>();
        variants.add(new Variant(GEOJSON_TYPE, (String) null, null));
        // For a client that asks for plain JSON. It gets GeoJSON, which is that too
        variants.add(new Variant(MediaType.APPLICATION_JSON_TYPE, (String) null, null));
        if (formats.contains(F_HTML)) {
            variants.add(new Variant(MediaType.TEXT_HTML_TYPE, (String) null, null));
        }
        Variant best = request.selectVariant(variants);
        if (best == null) {
            return null;
        }
        return MediaType.TEXT_HTML_TYPE.equals(best.getMediaType()) ? F_HTML : F_JSON;
    }

    private ResponseBuilder getRecords(FeatureServiceConfig service, RequestContext context, Catalog catalog,
            Map<String, String> params, String format) throws Exception {
        RecordQuery query;
        try {
            query = new RecordQuery(params, service.getLimitDefault(), service.getLimitMaximum());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage());
        }
        RecordPage page;
        try {
            page = source.find(context, catalog.id(), query);
        } catch (IllegalArgumentException e) {
            if (query.getNext() == null) {
                throw e;
            }
            LOG.debug("The source does not take the cursor", e);
            throw new BadRequestException("Invalid value for 'next'");
        }

        String path = Links.getItemsPath(context.baseUrl(), catalog.id());
        List<Link> links = getOwnLinks(service, context, catalog, path, params, format);
        if (page.next() != null) {
            Map<String, String> nextParams = new LinkedHashMap<>(params);
            nextParams.put("next", page.next());
            links.add(Links.getNextLink(path, nextParams, getMediaType(format)));
        }

        Map<String, String> recordParams = getCommonParams(service, params);
        List<Map<String, Object>> features = new ArrayList<>();
        for (CatalogRecord record : page.records()) {
            String href = getRecordPath(path, record.getId());
            features.add(RecordsJson.toFeature(record, List.of(
                    Links.getSelfLink(href, recordParams, getMediaType(format)),
                    getCatalogLink(service, context, catalog, params))));
        }
        Map<String, Object> json = RecordsJson.toFeatureCollection(features, page.numberMatched(), links);
        return toResponse(service, context, catalog, params, format, "records.ftl", json, page.language());
    }

    private ResponseBuilder getRecord(FeatureServiceConfig service, RequestContext context, Catalog catalog,
            String recordId, Map<String, String> params, String format) throws Exception {
        CatalogRecord record;
        try {
            record = source.get(context, catalog.id(), recordId);
        } catch (IllegalArgumentException e) {
            LOG.debug("No record can have the id", e);
            record = null;
        }
        if (record == null) {
            return error(Status.NOT_FOUND, "Record not found");
        }
        String path = getRecordPath(Links.getItemsPath(context.baseUrl(), catalog.id()), recordId);
        Map<String, Object> json = RecordsJson.toFeature(record,
                getOwnLinks(service, context, catalog, path, params, format));
        String lang = record.getLanguage() == null ? null : record.getLanguage().code();
        return toResponse(service, context, catalog, params, format, "record.ftl", json, lang);
    }

    private ResponseBuilder toResponse(FeatureServiceConfig service, RequestContext context, Catalog catalog,
            Map<String, String> params, String format, String template, Map<String, Object> json, String lang)
            throws Exception {
        ResponseBuilder response;
        if (F_HTML.equals(format)) {
            Map<String, Object> model = new LinkedHashMap<>();
            model.put("catalogId", catalog.id());
            model.put("catalogTitle", catalog.title() == null ? catalog.id() : catalog.title());
            model.put("catalogHref", getCatalogLink(service, context, catalog, params).getHref());
            model.put("params", params);
            model.put("json", RecordsJson.toTree(json));
            String serviceLang = LangNegotiation.resolve(service.getLanguages(), null, context.languages());
            HTMLContext<Map<String, Object>> page = new HTMLContext<>(service.localized(serviceLang), context.baseUrl(),
                    model, lang == null ? serviceLang : lang, List.of());
            response = Response.ok(html.render(service, template, page), MediaType.TEXT_HTML_TYPE.withCharset("UTF-8"));
        } else {
            response = Response.ok(RecordsJson.toBytes(json), GEOJSON_TYPE);
        }
        if (lang != null) {
            response.header(HttpHeaders.CONTENT_LANGUAGE, lang);
        }
        return response;
    }

    private static List<Link> getOwnLinks(FeatureServiceConfig service, RequestContext context, Catalog catalog,
            String path, Map<String, String> params, String format) {
        List<Link> links = new ArrayList<>();
        links.add(Links.getSelfLink(path, params, getMediaType(format)));
        for (String other : getFormats(service)) {
            if (!other.equals(format)) {
                Map<String, String> otherParams = new LinkedHashMap<>(params);
                otherParams.put(F, other);
                links.add(Links.getAlternateLink(path, otherParams, getMediaType(other), other));
            }
        }
        links.add(getCatalogLink(service, context, catalog, params));
        links.add(new Link(RECORD_PROFILE, "profile", MediaType.TEXT_HTML, "Profile of the records"));
        return links;
    }

    /** What a link to another resource keeps of the request */
    private static Map<String, String> getCommonParams(FeatureServiceConfig service, Map<String, String> params) {
        Map<String, String> common = new LinkedHashMap<>(params);
        common.keySet().removeIf(name -> !name.equals(LangParam.PARAM_NAME) && !name.equals(service.getApiKeyQueryParam()));
        return common;
    }

    private static Link getCatalogLink(FeatureServiceConfig service, RequestContext context, Catalog catalog,
            Map<String, String> params) {
        return Links.getCollectionLink(context.baseUrl() + "/collections/" + catalog.id(), getCommonParams(service, params),
                MediaType.APPLICATION_JSON);
    }

    private static String getMediaType(String format) {
        return F_HTML.equals(format) ? MediaType.TEXT_HTML : GEOJSON;
    }

    private static String getRecordPath(String itemsPath, String recordId) {
        return itemsPath + "/" + URLEncoder.encode(recordId, StandardCharsets.UTF_8).replace("+", "%20");
    }

}
