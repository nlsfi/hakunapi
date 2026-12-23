package fi.nls.hakunapi.simple.duckdb.capi;

import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class DuckDBLibraryTest {

    @Test
    public void testCheckVersion() {
        DuckDBLibrary.checkVersion("v1.5.5");
        DuckDBLibrary.checkVersion("v1.2.0");
        DuckDBLibrary.checkVersion("v2.0.0-dev123");
        DuckDBLibrary.checkVersion("1.2");

        assertThrows(IllegalArgumentException.class, () -> DuckDBLibrary.checkVersion("v1.1.3"));
        assertThrows(IllegalArgumentException.class, () -> DuckDBLibrary.checkVersion("v0.10.3"));
        assertThrows(IllegalArgumentException.class, () -> DuckDBLibrary.checkVersion("vX"));
    }

    @Test
    public void testMissingLibrary() {
        assertThrows(IllegalArgumentException.class, () -> new DuckDBLibrary("/no/such/libduckdb.so"));
    }

}
