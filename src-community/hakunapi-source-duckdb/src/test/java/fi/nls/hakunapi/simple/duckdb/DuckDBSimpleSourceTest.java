package fi.nls.hakunapi.simple.duckdb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Test;

import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBConnection;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBDatabase;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBLibrary;

public class DuckDBSimpleSourceTest {

    private static final int[] SRIDS = { 4326 };

    private static DuckDBLibrary lib;

    @BeforeClass
    public static void loadLibrary() {
        try {
            lib = new DuckDBLibrary(null);
        } catch (IllegalArgumentException e) {
            Assume.assumeNoException("libduckdb is not installed", e);
        }
    }

    /**
     * Writes a GeoParquet-ish file (geometry stored as WKB blob + a covering bbox struct) using
     * DuckDB itself, then parses and inspects the resulting feature type.
     */
    @Test
    public void parsesGeoParquetWithBboxCovering() throws Exception {
        Path parquet = writeParquet(true);
        try (DuckDBSimpleSource source = new DuckDBSimpleSource()) {
            Properties props = new Properties();
            props.put("collections", "roads");
            props.put("collections.roads.table", parquet.toString().replace('\\', '/'));
            props.put("collections.roads.id.mapping", "id");
            props.put("collections.roads.geometry.mapping", "geom");
            props.put("collections.roads.geometry.type", "POINT");
            props.put("collections.roads.srid.storage", "4326");
            props.put("collections.roads.properties", "name");

            HakunaConfigParser cfg = new HakunaConfigParser(props);
            SQLFeatureType ft = (SQLFeatureType) source.parse(cfg, parquet, "roads", SRIDS);

            assertEquals(HakunaPropertyType.LONG, ft.getId().getType());

            HakunaPropertyGeometry geom = ft.getGeom();
            assertNotNull(geom);
            assertEquals(HakunaGeometryType.POINT, geom.getGeometryType());
            assertEquals(4326, geom.getStorageSRID());

            assertEquals(1, ft.getProperties().size());
            HakunaProperty name = ft.getProperties().get(0);
            assertEquals("name", name.getName());
            assertEquals(HakunaPropertyType.STRING, name.getType());

            assertEquals("bbox", ft.getBboxColumn());
        }
    }

    @Test
    public void noBboxColumnDetectedWhenAbsent() throws Exception {
        Path parquet = writeParquet(false);
        try (DuckDBSimpleSource source = new DuckDBSimpleSource()) {
            Properties props = new Properties();
            props.put("collections", "roads");
            props.put("collections.roads.table", parquet.toString().replace('\\', '/'));
            props.put("collections.roads.id.mapping", "id");
            props.put("collections.roads.geometry.mapping", "geom");
            props.put("collections.roads.geometry.type", "POINT");
            props.put("collections.roads.srid.storage", "4326");
            props.put("collections.roads.properties", "name");

            HakunaConfigParser cfg = new HakunaConfigParser(props);
            SQLFeatureType ft = (SQLFeatureType) source.parse(cfg, parquet, "roads", SRIDS);

            assertNull(ft.getBboxColumn());
        }
    }

    @Test
    public void discoversPropertiesWithWildcard() throws Exception {
        Path parquet = writeParquet(true);
        try (DuckDBSimpleSource source = new DuckDBSimpleSource()) {
            Properties props = new Properties();
            props.put("collections", "roads");
            props.put("collections.roads.table", parquet.toString().replace('\\', '/'));
            props.put("collections.roads.id.mapping", "id");
            props.put("collections.roads.geometry.mapping", "geom");
            props.put("collections.roads.geometry.type", "POINT");
            props.put("collections.roads.srid.storage", "4326");
            props.put("collections.roads.properties", "*");

            HakunaConfigParser cfg = new HakunaConfigParser(props);
            SQLFeatureType ft = (SQLFeatureType) source.parse(cfg, parquet, "roads", SRIDS);

            // id, geom and the bbox covering column reserved, only "name" remains
            assertEquals(1, ft.getProperties().size());
            assertEquals("name", ft.getProperties().get(0).getName());
        }
    }

    @Test
    public void excludesPropertiesWithTilde() throws Exception {
        Path parquet = writeParquet(false);
        try (DuckDBSimpleSource source = new DuckDBSimpleSource()) {
            Properties props = roads(parquet);
            props.put("collections.roads.properties", "*,~name");
            SQLFeatureType ft = (SQLFeatureType) source.parse(new HakunaConfigParser(props), parquet, "roads", SRIDS);
            assertEquals(0, ft.getProperties().size());
        }
    }

    @Test
    public void configuredBboxColumnMustExist() throws Exception {
        Path parquet = writeParquet(false);
        try (DuckDBSimpleSource source = new DuckDBSimpleSource()) {
            Properties props = roads(parquet);
            props.put("collections.roads.properties", "name");
            props.put("collections.roads.geometry.bbox", "bbox");
            HakunaConfigParser cfg = new HakunaConfigParser(props);
            assertThrows(IllegalArgumentException.class, () -> source.parse(cfg, parquet, "roads", SRIDS));
        }
    }

    @Test
    public void testOptions() throws Exception {
        Properties config = new Properties();
        try (DuckDBDatabase db = new DuckDBDatabase(lib, DuckDBSimpleSource.getOptions(new HakunaConfigParser(config)))) {
            assertEquals(reference("memory_limit", DuckDBSimpleSource.DEFAULT_MEMORY_LIMIT), setting(db, "memory_limit"));
        }

        config.setProperty("duckdb.memory_limit", "256MB");
        config.setProperty("duckdb.threads", "2");
        String tempDirectory = Files.createTempDirectory("duckdb-tmp").toString();
        config.setProperty("duckdb.temp_directory", tempDirectory);
        try (DuckDBDatabase db = new DuckDBDatabase(lib, DuckDBSimpleSource.getOptions(new HakunaConfigParser(config)))) {
            assertEquals(reference("memory_limit", "256MB"), setting(db, "memory_limit"));
            assertEquals("2", setting(db, "threads"));
            assertEquals(tempDirectory, setting(db, "temp_directory"));
        }
    }

    private static String setting(DuckDBDatabase db, String name) throws Exception {
        try (DuckDBConnection c = db.connect()) {
            return c.queryStrings("SELECT current_setting('" + name + "')::VARCHAR").get(0)[0];
        }
    }

    /** DuckDB normalises the value (1GB => 953.6 MiB), so let DuckDB itself produce the expectation. */
    private static String reference(String name, String value) throws Exception {
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of());
                DuckDBConnection c = db.connect()) {
            c.execute("SET " + name + " = '" + value + "'");
            return c.queryStrings("SELECT current_setting('" + name + "')::VARCHAR").get(0)[0];
        }
    }

    private static Properties roads(Path parquet) {
        Properties props = new Properties();
        props.put("collections", "roads");
        props.put("collections.roads.table", parquet.toString().replace('\\', '/'));
        props.put("collections.roads.id.mapping", "id");
        props.put("collections.roads.geometry.mapping", "geom");
        props.put("collections.roads.geometry.type", "POINT");
        props.put("collections.roads.srid.storage", "4326");
        return props;
    }

    private static Path writeParquet(boolean withBbox) throws Exception {
        Path dir = Files.createTempDirectory("duckdb-test");
        Path parquet = dir.resolve("roads.parquet");
        parquet.toFile().deleteOnExit();
        dir.toFile().deleteOnExit();

        String bboxSelect = withBbox
                ? ", {'xmin': ST_XMin(g), 'ymin': ST_YMin(g), 'xmax': ST_XMax(g), 'ymax': ST_YMax(g)} AS bbox"
                : "";

        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of());
                DuckDBConnection c = db.connect()) {
            c.execute(
                "COPY (SELECT id, name, g AS geom" + bboxSelect + " FROM (VALUES " +
                "  (1::BIGINT, 'a', ST_Point(1, 2))," +
                "  (2::BIGINT, 'b', ST_Point(3, 4))" +
                ") AS t(id, name, g)) TO '" + parquet.toString().replace('\\', '/') +
                "' (FORMAT parquet)");
        }
        return parquet;
    }

}
