package fi.nls.hakunapi.simple.duckdb.capi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Test;

public class DuckDBDatabaseTest {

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
     * Without the streaming execution the whole result is materialised before the first chunk,
     * so a full collection read would hold the entire file's rows in memory.
     */
    @Test
    public void testStreams() throws Exception {
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of());
                DuckDBConnection c = db.connect();
                DuckDBPreparedStatement ps = c.prepare("SELECT i FROM range(100000) t(i)");
                DuckDBResult rs = ps.executeStreaming()) {
            assertTrue(rs.isStreaming());
            long n = 0;
            for (java.lang.foreign.MemorySegment chunk = rs.fetchChunk(); chunk != null; chunk = rs.fetchChunk()) {
                n += rs.getChunkSize(chunk);
            }
            assertEquals(100000, n);
        }
    }

    @Test
    public void testQueryStrings() throws Exception {
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of());
                DuckDBConnection c = db.connect()) {
            List<String[]> rows = c.queryStrings("SELECT * FROM (VALUES ('a', NULL), ('a string longer than twelve', 'b')) t(x, y)");
            assertEquals(2, rows.size());
            assertEquals("a", rows.get(0)[0]);
            assertNull(rows.get(0)[1]);
            assertEquals("a string longer than twelve", rows.get(1)[0]);
            assertEquals("b", rows.get(1)[1]);
        }
    }

    @Test
    public void testErrors() throws Exception {
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of());
                DuckDBConnection c = db.connect()) {
            assertThrows(SQLException.class, () -> c.prepare("SELECT * FROM no_such_table"));
            assertThrows(SQLException.class, () -> c.execute("SELEC 1"));
            // The connection stays usable
            assertEquals("1", c.queryStrings("SELECT 1::VARCHAR").get(0)[0]);
        }
        assertThrows(SQLException.class, () -> new DuckDBDatabase(lib, Map.of("no_such_option", "1")));
    }

    /**
     * Copies the extension out of the default directory into a fresh one, so the configured
     * directory is used without a download.
     */
    @Test
    public void testExtensionDirectory() throws Exception {
        Path installed;
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of())) {
            installed = Paths.get(spatialInstallPath(db));
        }
        // <dir>/<duckdb version>/<platform>/spatial.duckdb_extension
        Path defaultDir = installed.getParent().getParent().getParent();
        Path dir = Files.createTempDirectory("duckdb-ext");
        Path target = dir.resolve(defaultDir.relativize(installed));
        Files.createDirectories(target.getParent());
        Files.copy(installed, target);
        target.toFile().deleteOnExit();

        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of("extension_directory", dir.toString()))) {
            assertTrue(spatialInstallPath(db).startsWith(dir.toString()));
        }
    }

    private static String spatialInstallPath(DuckDBDatabase db) throws Exception {
        try (DuckDBConnection c = db.connect()) {
            return c.queryStrings("SELECT install_path FROM duckdb_extensions() WHERE extension_name = 'spatial'").get(0)[0];
        }
    }

}
