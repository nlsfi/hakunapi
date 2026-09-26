package fi.nls.hakunapi.simple.duckdb.capi;

import org.junit.Assume;

/**
 * The libduckdb for tests, from the dynamic linker's search path. Without one the tests skip, so
 * a JDK 22+ build does not need DuckDB installed - unless DUCKDB_REQUIRED is set, as CI does.
 * A library that loads but is too old or lacks a symbol fails either way.
 */
public class DuckDBTestLibrary {

    private DuckDBTestLibrary() {
        // Block init
    }

    public static DuckDBLibrary loadOrSkip() {
        try {
            return new DuckDBLibrary(null);
        } catch (IllegalArgumentException e) {
            // Only a failure to load the file at all carries the linker's error as the cause
            boolean notFound = e.getCause() != null;
            if (!notFound || System.getenv("DUCKDB_REQUIRED") != null) {
                throw e;
            }
            Assume.assumeNoException("libduckdb is not installed", e);
            return null;
        }
    }

}
