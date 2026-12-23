package fi.nls.hakunapi.simple.duckdb.capi;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.sql.SQLException;
import java.util.Map;

/**
 * One in-memory DuckDB instance, opened through the C API. Every {@link #connect()} returns a
 * new connection to it, so concurrent feature streams each get their own.
 *
 * <p>{@code options} are DuckDB configuration options applied when the database is opened,
 * for example {@code memory_limit}, {@code threads} and {@code extension_directory}.
 * The {@code spatial} extension is installed and loaded before the constructor returns.
 */
public class DuckDBDatabase implements AutoCloseable {

    private final DuckDBLibrary lib;
    private final MemorySegment db;

    private boolean closed;

    public DuckDBDatabase(DuckDBLibrary lib, Map<String, String> options) throws SQLException {
        this.lib = lib;
        this.db = open(lib, options);
        try (DuckDBConnection c = connect()) {
            c.execute("INSTALL spatial");
            c.execute("LOAD spatial");
        } catch (SQLException e) {
            // Otherwise the native instance leaks, e.g. offline on the first start
            close();
            throw e;
        }
    }

    private static MemorySegment open(DuckDBLibrary lib, Map<String, String> options) throws SQLException {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment config = arena.allocate(ValueLayout.ADDRESS);
            if ((int) lib.create_config.invokeExact(config) != DuckDBLibrary.DUCKDB_SUCCESS) {
                throw new SQLException("Failed to create DuckDB config");
            }
            try {
                for (Map.Entry<String, String> e : options.entrySet()) {
                    int state = (int) lib.set_config.invokeExact(config.get(ValueLayout.ADDRESS, 0),
                            arena.allocateFrom(e.getKey()), arena.allocateFrom(e.getValue()));
                    if (state != DuckDBLibrary.DUCKDB_SUCCESS) {
                        throw new SQLException("Invalid DuckDB option " + e.getKey() + "=" + e.getValue());
                    }
                }
                MemorySegment db = arena.allocate(ValueLayout.ADDRESS);
                MemorySegment error = arena.allocate(ValueLayout.ADDRESS);
                int state = (int) lib.open_ext.invokeExact(MemorySegment.NULL, db,
                        config.get(ValueLayout.ADDRESS, 0), error);
                if (state != DuckDBLibrary.DUCKDB_SUCCESS) {
                    throw new SQLException("Failed to open DuckDB: "
                            + lib.getStringAndFree(error.get(ValueLayout.ADDRESS, 0)));
                }
                return db.get(ValueLayout.ADDRESS, 0);
            } finally {
                lib.destroy_config.invokeExact(config);
            }
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    public DuckDBLibrary getLibrary() {
        return lib;
    }

    /**
     * The connection is confined to the calling thread, as the native memory it allocates is.
     */
    public DuckDBConnection connect() throws SQLException {
        return new DuckDBConnection(lib, db);
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment holder = arena.allocate(ValueLayout.ADDRESS);
            holder.set(ValueLayout.ADDRESS, 0, db);
            lib.close.invokeExact(holder);
        } catch (Throwable ignore) {
            // Nothing to be done at shutdown
        }
    }

}
