package fi.nls.hakunapi.tiles.servlet.jakarta;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.List;

import org.junit.Test;

import tools.jackson.databind.ObjectMapper;

import fi.nls.hakunapi.tiles.schemas.TileSet;
import fi.nls.hakunapi.tiles.schemas.TileSetItem;
import fi.nls.hakunapi.tiles.schemas.TileSetsList;

public class TileSetAttributionTest {

    private static final ObjectMapper OM = new ObjectMapper();

    @Test
    public void attributionIsInTheListAndEachTilesetWhenSet() throws Exception {
        TileSetItem item = new TileSetItem("t", "map", "crs", "WebMercatorQuad", "uri", List.of(), "© MML");
        String json = OM.writeValueAsString(new TileSetsList(List.of(), List.of(item), "© MML"));
        assertEquals(json, 2, json.split("\"attribution\":\"© MML\"", -1).length - 1);
        json = OM.writeValueAsString(new TileSet("t", "map", "crs", "uri", List.of(), null, "© MML"));
        assertEquals(json, 1, json.split("\"attribution\":\"© MML\"", -1).length - 1);
    }

    @Test
    public void noAttributionIsLeftOut() throws Exception {
        TileSetItem item = new TileSetItem("t", "map", "crs", "WebMercatorQuad", "uri", List.of());
        String json = OM.writeValueAsString(new TileSetsList(List.of(), List.of(item)))
                + OM.writeValueAsString(new TileSet("t", "map", "crs", "uri", List.of()));
        assertFalse(json, json.contains("attribution"));
    }
}
