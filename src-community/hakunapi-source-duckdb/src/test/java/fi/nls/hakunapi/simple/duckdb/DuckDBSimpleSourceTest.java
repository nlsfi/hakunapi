package fi.nls.hakunapi.simple.duckdb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;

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
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBTestLibrary;

public class DuckDBSimpleSourceTest {

    private static final int[] SRIDS = { 4326 };

    private static DuckDBLibrary lib;

    @BeforeClass
    public static void loadLibrary() {
        lib = DuckDBTestLibrary.loadOrSkip();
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

    /** Only an absent key or "*" with exclusions discovers columns, an explicit list is never widened */
    @Test
    public void testExplicitPropertiesAreNotWidened() throws Exception {
        Path parquet = writeParquet(false);
        try (DuckDBSimpleSource source = new DuckDBSimpleSource()) {
            Properties props = roads(parquet);
            SQLFeatureType ft = (SQLFeatureType) source.parse(new HakunaConfigParser(props), parquet, "roads", SRIDS);
            assertEquals(1, ft.getProperties().size());

            props.put("collections.roads.properties", "");
            ft = (SQLFeatureType) source.parse(new HakunaConfigParser(props), parquet, "roads", SRIDS);
            assertEquals(0, ft.getProperties().size());

            // "*" next to other names is a column name, which this file does not have
            props.put("collections.roads.properties", "*,name");
            HakunaConfigParser cfg = new HakunaConfigParser(props);
            assertThrows(SQLException.class, () -> source.parse(cfg, parquet, "roads", SRIDS));
        }
    }

    /**
     * The source's own connections read the configured tables - a file, a glob and a directory - and
     * nothing else, also for collections parsed after the database was opened.
     */
    @Test
    public void testFileAccessIsConfinedToTables() throws Exception {
        Path file = writeParquet(false);
        Path glob = writeParquet(false);
        Path directory = writeParquet(false);
        Path other = writeParquet(false);
        try (DuckDBSimpleSource source = new DuckDBSimpleSource()) {
            Properties props = roads(file);
            String[] tables = {
                    file.toString(),
                    glob.getParent() + "/*.parquet",
                    directory.getParent().toString() };
            String[] ids = { "roads", "glob", "directory" };
            for (int i = 0; i < ids.length; i++) {
                for (String key : new String[] { "id.mapping", "geometry.mapping", "geometry.type", "srid.storage" }) {
                    props.put("collections." + ids[i] + "." + key, props.getProperty("collections.roads." + key));
                }
                props.put("collections." + ids[i] + ".table", tables[i].replace('\\', '/'));
            }
            HakunaConfigParser cfg = new HakunaConfigParser(props);
            SQLFeatureType ft = null;
            for (String id : ids) {
                ft = (SQLFeatureType) source.parse(cfg, file, id, SRIDS);
            }

            try (DuckDBConnection c = ft.getDatabase().connect()) {
                for (String table : tables) {
                    c.execute("SELECT * FROM read_parquet('" + table.replace('\\', '/') + "')");
                }
                assertThrows(SQLException.class, () -> c.execute("SELECT * FROM read_text('/etc/hostname')"));
                String unlisted = other.toString().replace('\\', '/');
                assertThrows(SQLException.class, () -> c.execute("SELECT * FROM read_parquet('" + unlisted + "')"));
                assertThrows(SQLException.class, () -> c.execute("SET enable_external_access = true"));
            }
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

    /**
     * DuckDB writes every column OPTIONAL, so only the statistics can tell id and geom never hold a
     * NULL; name has one.
     */
    @Test
    public void testNullability() throws Exception {
        Path parquet = writeParquet(false);
        try (DuckDBSimpleSource source = new DuckDBSimpleSource()) {
            Properties props = roads(parquet);
            props.put("collections.roads.properties", "name");

            SQLFeatureType ft = (SQLFeatureType) source.parse(new HakunaConfigParser(props), parquet, "roads", SRIDS);
            assertFalse(ft.getId().nullable());
            assertFalse(ft.getGeom().nullable());
            assertTrue(ft.getProperties().get(0).nullable());

            props.put("collections.roads.nullability", "schema");
            ft = (SQLFeatureType) source.parse(new HakunaConfigParser(props), parquet, "roads", SRIDS);
            assertTrue(ft.getId().nullable());
            assertTrue(ft.getGeom().nullable());
            assertTrue(ft.getProperties().get(0).nullable());

            props.put("collections.roads.nullability", "maybe");
            HakunaConfigParser cfg = new HakunaConfigParser(props);
            assertThrows(IllegalArgumentException.class, () -> source.parse(cfg, parquet, "roads", SRIDS));
        }
    }

    /**
     * Only top-level columns REQUIRED in every file count; a REQUIRED struct field does not.
     */
    @Test
    public void testRequiredColumns() {
        List<String[]> rows = Arrays.asList(
                new String[] { "a.parquet", "duckdb_schema", "REQUIRED", "5" },
                new String[] { "a.parquet", "id", "REQUIRED", null },
                new String[] { "a.parquet", "bbox", "OPTIONAL", "2" },
                new String[] { "a.parquet", "xmin", "REQUIRED", null },
                new String[] { "a.parquet", "ymin", "REQUIRED", null },
                new String[] { "a.parquet", "l", "REQUIRED", "1" },
                new String[] { "a.parquet", "list", "REPEATED", "1" },
                new String[] { "a.parquet", "element", "REQUIRED", null },
                new String[] { "a.parquet", "n", "REQUIRED", null },
                new String[] { "a.parquet", "name", "REQUIRED", null },
                new String[] { "b.parquet", "duckdb_schema", "REQUIRED", "4" },
                new String[] { "b.parquet", "id", "REQUIRED", null },
                new String[] { "b.parquet", "l", "REQUIRED", "1" },
                new String[] { "b.parquet", "list", "REPEATED", "1" },
                new String[] { "b.parquet", "element", "OPTIONAL", null },
                new String[] { "b.parquet", "n", "REQUIRED", null },
                new String[] { "b.parquet", "name", "OPTIONAL", null });
        assertEquals(Set.of("id", "l", "n"), DuckDBSimpleSource.getRequiredColumns(rows));
    }

    @Test
    public void testFileNames() {
        List<String[]> rows = Arrays.asList(
                new String[] { "a.parquet", "duckdb_schema", "REQUIRED", "2" },
                new String[] { "a.parquet", "l", "OPTIONAL", "1" },
                new String[] { "a.parquet", "list", "REPEATED", null },
                new String[] { "a.parquet", "n", "OPTIONAL", null },
                new String[] { "a.parquet", "duckdb_schema", "REQUIRED", "1" },
                new String[] { "a.parquet", "n", "OPTIONAL", null },
                new String[] { "b.parquet", "duckdb_schema", "REQUIRED", "1" },
                new String[] { "b.parquet", "n", "OPTIONAL", null });
        assertEquals(List.of("a.parquet", "a.parquet", "b.parquet"), DuckDBSimpleSource.getFileNames(rows));
    }

    /** Types whose names carry parameters or are not a single word */
    @Test
    public void testPropertyTypes() throws Exception {
        Path parquet = Files.createTempDirectory("duckdb-test").resolve("types.parquet");
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of()); DuckDBConnection c = db.connect()) {
            c.execute("COPY (SELECT 1 AS id, 1.5::DECIMAL(9,2) AS \"a b\", now() AS tz, now()::TIMESTAMP AS ts,"
                    + " '{}'::JSON AS js, uuid() AS u, DATE '2026-01-01' AS d,"
                    + " ST_SetCRS(ST_Point(1, 2), 'EPSG:3067') AS geom) TO '" + parquet + "' (FORMAT parquet)");
        }
        Properties props = roads(parquet);
        // DuckDB identifiers are case-insensitive: the id and the geometry are not properties too
        props.put("collections.roads.id.mapping", "ID");
        props.put("collections.roads.geometry.mapping", "Geom");
        try (DuckDBSimpleSource source = new DuckDBSimpleSource()) {
            props.put("collections.roads.properties", "*");
            SQLFeatureType ft = (SQLFeatureType) source.parse(new HakunaConfigParser(props), parquet, "roads", SRIDS);
            assertEquals(HakunaPropertyType.INT, ft.getId().getType());
            assertEquals(List.of(HakunaPropertyType.DOUBLE, HakunaPropertyType.TIMESTAMPTZ, HakunaPropertyType.TIMESTAMP,
                    HakunaPropertyType.JSON, HakunaPropertyType.UUID, HakunaPropertyType.DATE),
                    ft.getProperties().stream().map(HakunaProperty::getType).toList());
        }
    }

    /**
     * Each metadata query opens a remote file again, unless DuckDB may remember its metadata.
     */
    @Test
    public void testRemoteFileRequests() throws Exception {
        byte[] file = Files.readAllBytes(writeParquet(true));
        AtomicInteger heads = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Accept-Ranges", "bytes");
                if ("HEAD".equals(exchange.getRequestMethod())) {
                    heads.incrementAndGet();
                    exchange.getResponseHeaders().set("Content-Length", Integer.toString(file.length));
                    exchange.sendResponseHeaders(200, -1);
                    return;
                }
                String[] range = exchange.getRequestHeaders().getFirst("Range").substring("bytes=".length()).split("-");
                int from = Integer.parseInt(range[0]);
                int to = Math.min(Integer.parseInt(range[1]), file.length - 1);
                exchange.getResponseHeaders().set("Content-Range", "bytes " + from + "-" + to + "/" + file.length);
                exchange.sendResponseHeaders(206, to - from + 1);
                exchange.getResponseBody().write(file, from, to - from + 1);
            }
        });
        server.start();
        try {
            Path url = Path.of("roads.parquet");
            Properties props = roads(url);
            props.put("collections.roads.table", "http://localhost:" + server.getAddress().getPort() + "/roads.parquet");
            try (DuckDBSimpleSource source = new DuckDBSimpleSource()) {
                source.parse(new HakunaConfigParser(props), url, "roads", SRIDS);
            }
            // DESCRIBE, parquet_schema and parquet_metadata
            assertEquals(3, heads.getAndSet(0));

            props.put("duckdb.enable_http_metadata_cache", "true");
            try (DuckDBSimpleSource source = new DuckDBSimpleSource()) {
                source.parse(new HakunaConfigParser(props), url, "roads", SRIDS);
            }
            assertEquals(1, heads.get());
        } finally {
            server.stop(0);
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

    @Test
    public void testS3Secret() throws Exception {
        Properties config = new Properties();
        assertNull(DuckDBSimpleSource.getS3Secret(new HakunaConfigParser(config)));

        config.setProperty("duckdb.s3.key_id", "key");
        config.setProperty("duckdb.s3.secret", "it's");
        config.setProperty("duckdb.s3.endpoint", "localhost:9000");
        config.setProperty("duckdb.s3.url_style", "path");
        config.setProperty("duckdb.s3.use_ssl", "false");
        String sql = DuckDBSimpleSource.getS3Secret(new HakunaConfigParser(config));
        assertEquals("CREATE SECRET hakunapi_s3 (TYPE s3, key_id 'key', secret 'it''s', endpoint 'localhost:9000', url_style 'path', use_ssl false)", sql);

        // DuckDB accepts it
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of());
                DuckDBConnection c = db.connect()) {
            c.execute("INSTALL httpfs");
            c.execute("LOAD httpfs");
            c.execute(sql);
            String secret = c.queryStrings("SELECT secret_string FROM duckdb_secrets()").get(0)[0];
            assertTrue(secret, secret.contains("endpoint=localhost:9000"));
            assertTrue(secret, secret.contains("use_ssl=false"));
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
                "  (2::BIGINT, 'b', ST_Point(3, 4))," +
                "  (3::BIGINT, NULL, ST_Point(5, 6))" +
                ") AS t(id, name, g)) TO '" + parquet.toString().replace('\\', '/') +
                "' (FORMAT parquet)");
        }
        return parquet;
    }

}
