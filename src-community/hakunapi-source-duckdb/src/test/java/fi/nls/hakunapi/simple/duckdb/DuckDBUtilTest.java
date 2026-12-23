package fi.nls.hakunapi.simple.duckdb;

import static org.junit.Assert.assertEquals;

import java.util.Map;

import org.junit.BeforeClass;
import org.junit.Test;

import fi.nls.hakunapi.simple.duckdb.capi.DuckDBConnection;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBDatabase;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBLibrary;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBTestLibrary;

public class DuckDBUtilTest {

    private static DuckDBLibrary lib;

    @BeforeClass
    public static void loadLibrary() {
        lib = DuckDBTestLibrary.loadOrSkip();
    }

    @Test
    public void testTransformKeepsXYOrder() throws Exception {
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of());
                DuckDBConnection c = db.connect()) {
            // Helsinki, EPSG:3067 -> EPSG:4326 must come out as lon, lat
            String toWgs84 = DuckDBUtil.transform("ST_Point(385000, 6672000)", 3067, 4326);
            String[] xy = c.queryStrings("SELECT ST_X(" + toWgs84 + ")::VARCHAR, ST_Y(" + toWgs84 + ")::VARCHAR").get(0);
            assertEquals(24.9275, Double.parseDouble(xy[0]), 1e-4);
            assertEquals(60.1687, Double.parseDouble(xy[1]), 1e-4);

            // and a lon, lat input must be read as such
            String fromWgs84 = DuckDBUtil.transform("ST_Point(24.927457713312172, 60.16866599984987)", 4326, 3067);
            xy = c.queryStrings("SELECT ST_X(" + fromWgs84 + ")::VARCHAR, ST_Y(" + fromWgs84 + ")::VARCHAR").get(0);
            assertEquals(385000, Double.parseDouble(xy[0]), 1e-4);
            assertEquals(6672000, Double.parseDouble(xy[1]), 1e-4);
        }
    }

}
