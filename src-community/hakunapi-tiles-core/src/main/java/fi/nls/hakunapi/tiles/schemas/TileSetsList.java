package fi.nls.hakunapi.tiles.schemas;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;

import fi.nls.hakunapi.core.schemas.Link;

public class TileSetsList {

    private final List<Link> links;
    private final List<TileSetItem> tilesets;
    private final String attribution;

    public TileSetsList(List<Link> links, List<TileSetItem> tilesets) {
        this(links, tilesets, null);
    }

    public TileSetsList(List<Link> links, List<TileSetItem> tilesets, String attribution) {
        this.links = links;
        this.tilesets = tilesets;
        this.attribution = attribution;
    }

    public List<Link> getLinks() {
        return links;
    }

    public List<TileSetItem> getTilesets() {
        return tilesets;
    }

    @JsonInclude(Include.NON_NULL)
    public String getAttribution() {
        return attribution;
    }

}
