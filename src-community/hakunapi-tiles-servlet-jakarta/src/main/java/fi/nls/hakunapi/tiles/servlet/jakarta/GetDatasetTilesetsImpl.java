package fi.nls.hakunapi.tiles.servlet.jakarta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.UriInfo;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.simple.servlet.jakarta.ResponseUtil;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.ResponseClass;
import fi.nls.hakunapi.tiles.TileMatrixSet;
import fi.nls.hakunapi.tiles.TilesLinkRel;
import fi.nls.hakunapi.tiles.TilesServiceConfig;
import fi.nls.hakunapi.tiles.VectorTileLayer;
import fi.nls.hakunapi.tiles.schemas.GeospatialData;
import fi.nls.hakunapi.tiles.schemas.TileJSON;
import fi.nls.hakunapi.tiles.schemas.TileSet;
import fi.nls.hakunapi.tiles.schemas.TileSetItem;
import fi.nls.hakunapi.tiles.schemas.TileSetsList;

@Path("/tiles")
public class GetDatasetTilesetsImpl {
    static final String TMS_URI_PREFIX = "http://www.opengis.net/def/tilematrixset/OGC/1.0/";

    @Inject
    private FeatureServiceConfig service;

    @Inject
    private TilesServiceConfig tiles;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @ResponseClass(TileSetsList.class)
    public Response list(@Context HttpHeaders headers,
            @Context UriInfo uriInfo) {
        String base = service.getCurrentServerURL(headers::getHeaderString);
        String tilesPath = base + "/tiles";

        List<Link> links = new ArrayList<>();
        links.add(new Link(tilesPath, TilesLinkRel.SELF, MediaType.APPLICATION_JSON, "This document"));

        String attribution = TilesLocalization.localized(service, uriInfo, headers).getAttribution();
        List<TileSetItem> tilesets = new ArrayList<>();
        for (String tmsId : datasetTileMatrixSetIds()) {
            TileMatrixSet tms = tiles.getTileMatrixSets().get(tmsId).orElse(null);
            if (tms == null) {
                continue;
            }
            String tilesetPath = tilesPath + "/" + tmsId;
            List<Link> tsLinks = new ArrayList<>();
            tsLinks.add(new Link(tilesetPath, TilesLinkRel.SELF, MediaType.APPLICATION_JSON,
                    "Tileset " + tmsId));
            tsLinks.add(new Link(base + "/tileMatrixSets/" + tmsId, TilesLinkRel.TILING_SCHEME,
                    MediaType.APPLICATION_JSON, "Definition of " + tmsId));
            tilesets.add(new TileSetItem(service.getTitle(), "vector", tms.getCrs(), tmsId,
                    TMS_URI_PREFIX + tmsId, tsLinks, attribution));
        }
        return Response.ok(new TileSetsList(links, tilesets, attribution)).build();
    }

    @GET
    @Path("/{tileMatrixSetId}")
    @Produces(MediaType.APPLICATION_JSON)
    @ResponseClass(TileSet.class)
    public Response tileset(@PathParam("tileMatrixSetId") String tileMatrixSetId,
            @Context HttpHeaders headers,
            @Context UriInfo uriInfo) {
        TileMatrixSet tms = datasetTileMatrixSetIds().contains(tileMatrixSetId)
                ? tiles.getTileMatrixSets().get(tileMatrixSetId).orElse(null) : null;
        if (tms == null) {
            return ResponseUtil.exception(Status.NOT_FOUND, "No such tileset");
        }
        String base = service.getCurrentServerURL(headers::getHeaderString);
        String tilesetPath = base + "/tiles/" + tileMatrixSetId;

        List<Link> links = new ArrayList<>();
        links.add(new Link(tilesetPath, TilesLinkRel.SELF, MediaType.APPLICATION_JSON, "This document"));
        links.add(new Link(base + "/tileMatrixSets/" + tileMatrixSetId, TilesLinkRel.TILING_SCHEME,
                MediaType.APPLICATION_JSON, "Definition of " + tileMatrixSetId));
        String tileTemplate = tilesetPath + "/{tileMatrix}/{tileRow}/{tileCol}";
        links.add(new Link(tileTemplate, TilesLinkRel.ITEM,
                GetCollectionTileOperation.VECTOR_TILE, "Tiles"));
        links.add(new Link(tilesetPath + "/tilejson.json", TilesLinkRel.ALTERNATE,
                MediaType.APPLICATION_JSON, "TileJSON description of this tileset"));

        TileSet tileSet = new TileSet(service.getTitle(), "vector", tms.getCrs(),
                TMS_URI_PREFIX + tileMatrixSetId, links, layers(tms),
                TilesLocalization.localized(service, uriInfo, headers).getAttribution());
        return Response.ok(tileSet).build();
    }

    @GET
    @Path("/{tileMatrixSetId}/tilejson.json")
    @Produces(MediaType.APPLICATION_JSON)
    @ResponseClass(TileJSON.class)
    public Response tilejson(@PathParam("tileMatrixSetId") String tileMatrixSetId,
            @Context HttpHeaders headers,
            @Context UriInfo uriInfo) {
        TileMatrixSet tms = datasetTileMatrixSetIds().contains(tileMatrixSetId)
                ? tiles.getTileMatrixSets().get(tileMatrixSetId).orElse(null) : null;
        if (tms == null) {
            return ResponseUtil.exception(Status.NOT_FOUND, "No such tileset");
        }
        String base = service.getCurrentServerURL(headers::getHeaderString);
        String tilesetPath = base + "/tiles/" + tileMatrixSetId;
        return Response.ok(TileJSONBuilder.build(service.getTitle(), service.getDescription(),
                tilesetPath, tms, publicLayers(tms),
                datasetCollections(tileMatrixSetId),
                TilesLocalization.localized(service, uriInfo, headers).getAttribution())).build();
    }

    private Set<String> datasetTileMatrixSetIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (VectorTileLayer layer : tiles.getVectorLayers()) {
            ids.addAll(layer.getTileMatrixSetIds());
        }
        return ids;
    }

    private List<String> datasetCollectionIds(String tileMatrixSetId) {
        Set<String> ids = new LinkedHashSet<>();
        for (VectorTileLayer layer : tiles.getVectorLayers()) {
            if (!layer.supportsTileMatrixSet(tileMatrixSetId)) {
                continue;
            }
            ids.addAll(layer.getCollectionIds());
        }
        return new ArrayList<>(ids);
    }

    private List<FeatureType> datasetCollections(String tileMatrixSetId) {
        List<String> ids = datasetCollectionIds(tileMatrixSetId);
        List<FeatureType> collections = new ArrayList<>(ids.size());
        for (int i = 0; i < ids.size(); i++) {
            FeatureType ft = collection(ids.get(i));
            if (ft != null) {
                collections.add(ft);
            }
        }
        return collections;
    }

    private List<GeospatialData> layers(TileMatrixSet tms) {
        List<PublicLayer> layers = publicLayers(tms);
        List<GeospatialData> data = new ArrayList<>(layers.size());
        for (PublicLayer layer : layers) {
            FeatureType ft = layer.featureType();
            data.add(new GeospatialData(layer.name(), ft == null ? null : ft.getTitle(), "vector"));
        }
        return data;
    }

    /** The first collection of a name represents it; its tile matrices are those of every tile layer carrying the name. */
    private List<PublicLayer> publicLayers(TileMatrixSet tms) {
        Map<String, List<String>> collectionIds = new LinkedHashMap<>();
        Map<String, Set<String>> tileMatrixIds = new HashMap<>();
        for (VectorTileLayer layer : tiles.getVectorLayers()) {
            if (!layer.supportsTileMatrixSet(tms.getId())) {
                continue;
            }
            for (Map.Entry<String, List<String>> e : layer.getPublicLayers(tms.getId()).entrySet()) {
                collectionIds.putIfAbsent(e.getKey(), e.getValue());
                tileMatrixIds.computeIfAbsent(e.getKey(), __ -> new HashSet<>())
                        .addAll(layer.getTileMatrixIds(tms, e.getKey()));
            }
        }
        List<PublicLayer> layers = new ArrayList<>(collectionIds.size());
        for (Map.Entry<String, List<String>> e : collectionIds.entrySet()) {
            List<String> ids = e.getValue();
            FeatureType ft = ids.isEmpty() ? null : collection(ids.get(0));
            layers.add(new PublicLayer(e.getKey(), ft, tileMatrixIds.get(e.getKey())));
        }
        return layers;
    }

    /** The collections are not published with hakuna.features=false but still back the tiles. */
    private FeatureType collection(String id) {
        FeatureType ft = service.getCollection(id);
        return ft != null ? ft : tiles.getDataCollection(id);
    }
}
