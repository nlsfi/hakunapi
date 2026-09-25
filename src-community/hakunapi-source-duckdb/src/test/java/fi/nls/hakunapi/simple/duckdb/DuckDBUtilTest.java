package fi.nls.hakunapi.simple.duckdb;

import static org.junit.Assert.assertEquals;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Properties;

import org.junit.Test;

public class DuckDBUtilTest {

    @Test
    public void testTransformKeepsXYOrder() throws Exception {
        try (DuckDBDataSource ds = new DuckDBDataSource(new Properties());
                Connection c = ds.getConnection();
                Statement st = c.createStatement()) {
            // Helsinki, EPSG:3067 -> EPSG:4326 must come out as lon, lat
            String toWgs84 = DuckDBUtil.transform("ST_Point(385000, 6672000)", 3067, 4326);
            try (ResultSet rs = st.executeQuery("SELECT ST_X(" + toWgs84 + "), ST_Y(" + toWgs84 + ")")) {
                rs.next();
                assertEquals(24.9275, rs.getDouble(1), 1e-4);
                assertEquals(60.1687, rs.getDouble(2), 1e-4);
            }

            // and a lon, lat input must be read as such
            String fromWgs84 = DuckDBUtil.transform("ST_Point(24.927457713312172, 60.16866599984987)", 4326, 3067);
            try (ResultSet rs = st.executeQuery("SELECT ST_X(" + fromWgs84 + "), ST_Y(" + fromWgs84 + ")")) {
                rs.next();
                assertEquals(385000, rs.getDouble(1), 1e-4);
                assertEquals(6672000, rs.getDouble(2), 1e-4);
            }
        }
    }

}
