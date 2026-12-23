package fi.nls.hakunapi.tiles;

import java.util.List;

public class MapTileLayer {

    private final String id;
    private final String title;
    private final String description;
    private final MapTileSource source;
    private final List<String> tileMatrixSetIds;
    private final List<String> mediaTypes;
    /** Optional WGS84 bounding box [minLon, minLat, maxLon, maxLat]; may be null. */
    private final double[] bbox;
    /** Optional credit line the source requires (OGC API Tiles tileset attribution); may be null. */
    private final String attribution;

    public MapTileLayer(String id, String title, String description, MapTileSource source,
            List<String> tileMatrixSetIds, List<String> mediaTypes, double[] bbox) {
        this(id, title, description, source, tileMatrixSetIds, mediaTypes, bbox, null);
    }

    public MapTileLayer(String id, String title, String description, MapTileSource source,
            List<String> tileMatrixSetIds, List<String> mediaTypes, double[] bbox, String attribution) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.source = source;
        this.tileMatrixSetIds = List.copyOf(tileMatrixSetIds);
        this.mediaTypes = List.copyOf(mediaTypes);
        this.bbox = bbox;
        this.attribution = attribution;
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public MapTileSource getSource() {
        return source;
    }

    public List<String> getTileMatrixSetIds() {
        return tileMatrixSetIds;
    }

    public boolean supportsTileMatrixSet(String tileMatrixSetId) {
        return tileMatrixSetIds.contains(tileMatrixSetId);
    }

    public List<String> getMediaTypes() {
        return mediaTypes;
    }

    public double[] getBbox() {
        return bbox;
    }

    public String getAttribution() {
        return attribution;
    }

}
