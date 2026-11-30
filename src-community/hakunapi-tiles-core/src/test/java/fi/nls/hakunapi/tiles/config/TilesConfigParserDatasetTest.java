package fi.nls.hakunapi.tiles.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;

import java.util.List;
import java.util.Properties;

import org.junit.Test;

import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.tiles.DefaultTileMatrixSetRegistry;
import fi.nls.hakunapi.tiles.TileMatrixSetRegistry;
import fi.nls.hakunapi.tiles.dataset.TileDataset;
import fi.nls.hakunapi.tiles.dataset.TileDatasetEntry;

public class TilesConfigParserDatasetTest {

    private static final String TMS = "WMQ";
    private static final String DS = "roads";

    private static Properties base() {
        Properties p = new Properties();
        String pre = "tileMatrixSets." + TMS + ".";
        p.setProperty("tileMatrixSets", TMS);
        p.setProperty(pre + "srid", "3857");
        p.setProperty(pre + "bbox",
                "-20037508.342789244,-20037508.342789244,20037508.342789244,20037508.342789244");
        StringBuilder res = new StringBuilder();
        StringBuilder ids = new StringBuilder();
        for (int z = 0; z < 25; z++) {
            res.append(z == 0 ? "" : ",").append(156543.03392804097 / Math.pow(2, z));
            ids.append(z == 0 ? "" : ",").append(z);
        }
        p.setProperty(pre + "resolutions", res.toString());
        p.setProperty(pre + "matrixIds", ids.toString());
        p.setProperty("tiles.datasets", DS);
        p.setProperty("tiles.datasets." + DS + ".entries", "wmq1,wmq2");
        p.setProperty(entry("wmq1") + "tileMatrixSet", TMS);
        p.setProperty(entry("wmq1") + "tileMatrix", "0,1,2,3,4,5,6,7,8,9,10,11,12,13");
        p.setProperty(entry("wmq1") + "collection", "roads");
        p.setProperty(entry("wmq1") + "layerName", "road_link");
        p.setProperty(entry("wmq2") + "tileMatrixSet", TMS);
        p.setProperty(entry("wmq2") + "tileMatrix", "14,15,16,17,18,19,20,21,22,23,24");
        p.setProperty(entry("wmq2") + "collection", "roads");
        p.setProperty(entry("wmq2") + "layerName", "road_link");
        return p;
    }

    private static String entry(String e) {
        return "tiles.datasets." + DS + "." + e + ".";
    }

    private static TilesConfigParser parser(Properties p) {
        return new TilesConfigParser(new HakunaConfigParser(p));
    }

    private static TileDataset read(Properties p) {
        TilesConfigParser parser = parser(p);
        TileMatrixSetRegistry registry = parser.readTileMatrixSets();
        return parser.readTileDataset(DS, registry);
    }

    private static IllegalArgumentException fail(Properties p) {
        return assertThrows(IllegalArgumentException.class, () -> read(p));
    }

    @Test
    public void parsesEntriesWithMatricesAndLayerName() {
        TileDataset ds = read(base());
        assertEquals(DS, ds.id());
        assertEquals(2, ds.entries().size());
        TileDatasetEntry first = ds.entries().get(0);
        assertEquals(new TileDatasetEntry("wmq1", TMS, List.of("0", "1", "2", "3", "4", "5", "6", "7", "8", "9",
                "10", "11", "12", "13"), "roads", "road_link"), first);
        assertEquals(List.of("14", "15", "16", "17", "18", "19", "20", "21", "22", "23", "24"),
                ds.entries().get(1).tileMatrixIds());
    }

    @Test
    public void layerNameDefaultsToCollection() {
        Properties p = base();
        p.remove(entry("wmq1") + "layerName");
        assertEquals("roads", read(p).entries().get(0).layerName());
    }

    @Test
    public void twoCollectionsInOneEntryFail() {
        Properties p = base();
        p.setProperty(entry("wmq1") + "collection", "roads,rails");
        IllegalArgumentException e = fail(p);
        assertTrue(e.getMessage().contains("wmq1"));
        assertTrue(e.getMessage().contains("roads,rails"));
    }

    @Test
    public void unknownTileMatrixSetFails() {
        Properties p = base();
        p.setProperty(entry("wmq2") + "tileMatrixSet", "Nope");
        IllegalArgumentException e = fail(p);
        assertTrue(e.getMessage().contains("Nope"));
        assertTrue(e.getMessage().contains("wmq2"));
    }

    @Test
    public void unknownMatrixIdFails() {
        Properties p = base();
        p.setProperty(entry("wmq2") + "tileMatrix", "14,99");
        IllegalArgumentException e = fail(p);
        assertTrue(e.getMessage().contains("99"));
        assertTrue(e.getMessage().contains("wmq2"));
    }

    @Test
    public void overlappingMatrixWithSameLayerNameFails() {
        Properties p = base();
        p.setProperty(entry("wmq2") + "tileMatrix", "13,14,15,16,17,18,19,20,21,22,23,24");
        IllegalArgumentException e = fail(p);
        assertTrue(e.getMessage().contains("wmq1"));
        assertTrue(e.getMessage().contains("wmq2"));
        assertTrue(e.getMessage().contains("13"));
    }

    @Test
    public void overlappingMatrixWithDifferentLayerNameIsAllowed() {
        Properties p = base();
        p.setProperty(entry("wmq2") + "tileMatrix", "13,14,15,16,17,18,19,20,21,22,23,24");
        p.setProperty(entry("wmq2") + "layerName", "road_other");
        assertEquals(2, read(p).entries().size());
    }

    @Test
    public void unknownDatasetFails() {
        Properties p = base();
        TilesConfigParser parser = parser(p);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> parser.readTileDataset("missing", new DefaultTileMatrixSetRegistry(List.of())));
        assertTrue(e.getMessage().contains("missing"));
    }
}
