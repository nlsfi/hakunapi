package fi.nls.hakunapi.simple.duckdb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Properties;

import org.junit.Test;

import fi.nls.hakunapi.core.config.HakunaConfigParser;

public class DuckDBDataSourceTest {

    /**
     * Without streaming the driver materialises the whole result before the first row,
     * so a full collection read would hold the entire file's rows in memory.
     */
    @Test
    public void testConnectionsStreamResults() throws Exception {
        try (DuckDBDataSource ds = new DuckDBDataSource(new Properties());
                Connection c = ds.getConnection();
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery("SELECT current_setting('jdbc_stream_results')")) {
            rs.next();
            assertEquals("true", rs.getString(1));
        }
    }

    /**
     * Copies the extension out of the default directory into a fresh one, so the configured
     * directory is used without a download.
     */
    @Test
    public void testExtensionDirectory() throws Exception {
        Path installed;
        try (DuckDBDataSource ds = new DuckDBDataSource(new Properties())) {
            installed = Paths.get(spatialInstallPath(ds));
        }
        // <dir>/<duckdb version>/<platform>/spatial.duckdb_extension
        Path defaultDir = installed.getParent().getParent().getParent();
        Path dir = Files.createTempDirectory("duckdb-ext");
        Path target = dir.resolve(defaultDir.relativize(installed));
        Files.createDirectories(target.getParent());
        Files.copy(installed, target);
        target.toFile().deleteOnExit();

        Properties options = new Properties();
        options.setProperty("extension_directory", dir.toString());
        try (DuckDBDataSource ds = new DuckDBDataSource(options)) {
            assertTrue(spatialInstallPath(ds).startsWith(dir.toString()));
        }
    }

    @Test
    public void testLimits() throws Exception {
        Properties config = new Properties();
        try (DuckDBDataSource ds = new DuckDBDataSource(DuckDBSimpleSource.getOptions(new HakunaConfigParser(config)))) {
            assertEquals(reference("memory_limit", DuckDBSimpleSource.DEFAULT_MEMORY_LIMIT), setting(ds, "memory_limit"));
        }

        config.setProperty("duckdb.memory_limit", "256MB");
        config.setProperty("duckdb.threads", "2");
        String tempDirectory = Files.createTempDirectory("duckdb-tmp").toString();
        config.setProperty("duckdb.temp_directory", tempDirectory);
        try (DuckDBDataSource ds = new DuckDBDataSource(DuckDBSimpleSource.getOptions(new HakunaConfigParser(config)))) {
            assertEquals(reference("memory_limit", "256MB"), setting(ds, "memory_limit"));
            assertEquals("2", setting(ds, "threads"));
            assertEquals(tempDirectory, setting(ds, "temp_directory"));
        }
    }

    private static String setting(DuckDBDataSource ds, String name) throws Exception {
        try (Connection c = ds.getConnection();
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery("SELECT current_setting('" + name + "')")) {
            rs.next();
            return rs.getString(1);
        }
    }

    /** DuckDB normalises the value (1GB => 953.6 MiB), so let DuckDB itself produce the expectation. */
    private static String reference(String name, String value) throws Exception {
        try (Connection c = DriverManager.getConnection("jdbc:duckdb:");
                Statement st = c.createStatement()) {
            st.execute("SET " + name + " = '" + value + "'");
            try (ResultSet rs = st.executeQuery("SELECT current_setting('" + name + "')")) {
                rs.next();
                return rs.getString(1);
            }
        }
    }

    private static String spatialInstallPath(DuckDBDataSource ds) throws Exception {
        try (Connection c = ds.getConnection();
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery("SELECT install_path FROM duckdb_extensions() WHERE extension_name = 'spatial'")) {
            rs.next();
            return rs.getString(1);
        }
    }

}
