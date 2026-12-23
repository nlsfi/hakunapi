package fi.nls.hakunapi.tiles.schemas;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;

import fi.nls.hakunapi.core.schemas.Link;

public class TileSetItem {

    private final String title;
    private final String dataType;
    private final String crs;
    private final String tileMatrixSetId;
    private final String tileMatrixSetURI;
    private final List<Link> links;
    private final String attribution;

    public TileSetItem(String title, String dataType, String crs, String tileMatrixSetId,
            String tileMatrixSetURI, List<Link> links) {
        this(title, dataType, crs, tileMatrixSetId, tileMatrixSetURI, links, null);
    }

    public TileSetItem(String title, String dataType, String crs, String tileMatrixSetId,
            String tileMatrixSetURI, List<Link> links, String attribution) {
        this.title = title;
        this.dataType = dataType;
        this.crs = crs;
        this.tileMatrixSetId = tileMatrixSetId;
        this.tileMatrixSetURI = tileMatrixSetURI;
        this.links = links;
        this.attribution = attribution;
    }

    public String getTitle() {
        return title;
    }

    public String getDataType() {
        return dataType;
    }

    public String getCrs() {
        return crs;
    }

    public String getTileMatrixSetId() {
        return tileMatrixSetId;
    }

    public String getTileMatrixSetURI() {
        return tileMatrixSetURI;
    }

    public List<Link> getLinks() {
        return links;
    }

    @JsonInclude(Include.NON_NULL)
    public String getAttribution() {
        return attribution;
    }

}
