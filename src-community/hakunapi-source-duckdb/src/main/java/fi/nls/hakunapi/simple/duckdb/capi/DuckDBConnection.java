package fi.nls.hakunapi.simple.duckdb.capi;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * A duckdb_connection and the native memory of everything done through it: statements,
 * bound values, results. All of it is released by {@link #close()}.
 *
 * <p>Confined to the thread that opened it, {@link #interrupt()} excepted.
 */
public class DuckDBConnection implements AutoCloseable {

    private final DuckDBLibrary lib;
    private final Arena arena;
    private final MemorySegment holder;
    // The duckdb_connection itself: unlike the holder, readable from any thread
    private final MemorySegment handle;

    private boolean closed;

    public DuckDBConnection(DuckDBLibrary lib, MemorySegment db) throws SQLException {
        this.lib = lib;
        this.arena = Arena.ofConfined();
        this.holder = arena.allocate(ValueLayout.ADDRESS);
        int state;
        try {
            state = (int) lib.connect.invokeExact(db, holder);
        } catch (Throwable t) {
            arena.close();
            throw DuckDBLibrary.toSQLException(t);
        }
        if (state != DuckDBLibrary.DUCKDB_SUCCESS) {
            arena.close();
            throw new SQLException("Failed to connect to DuckDB");
        }
        this.handle = holder.get(ValueLayout.ADDRESS, 0);
    }

    public DuckDBPreparedStatement prepare(String sql) throws SQLException {
        return new DuckDBPreparedStatement(lib, arena, holder.get(ValueLayout.ADDRESS, 0), sql);
    }

    /** Runs a statement whose result, if any, is of no interest */
    public void execute(String sql) throws SQLException {
        try (DuckDBResult result = query(sql)) {
            // NOP
        }
    }

    /** A materialised result, for statements that return little */
    public DuckDBResult query(String sql) throws SQLException {
        MemorySegment result = arena.allocate(DuckDBLibrary.RESULT);
        int state;
        try {
            state = (int) lib.query.invokeExact(holder.get(ValueLayout.ADDRESS, 0), arena.allocateFrom(sql), result);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
        return DuckDBResult.of(lib, arena, result, state, sql);
    }

    /**
     * Every row of a query whose columns are all VARCHAR, for metadata. Values are null for NULL.
     */
    public List<String[]> queryStrings(String sql) throws SQLException {
        List<String[]> rows = new ArrayList<>();
        try (DuckDBResult result = query(sql)) {
            int n = result.getColumnCount();
            for (int i = 0; i < n; i++) {
                if (result.getTypeId(i) != DuckDBLibrary.TYPE_VARCHAR) {
                    throw new SQLException("Column " + result.getColumnName(i) + " is not VARCHAR: " + sql);
                }
            }
            for (MemorySegment chunk = result.fetchChunk(); chunk != null; chunk = result.fetchChunk()) {
                int size = result.getChunkSize(chunk);
                for (int row = 0; row < size; row++) {
                    String[] values = new String[n];
                    for (int i = 0; i < n; i++) {
                        long validity = result.getValidity(chunk, i);
                        if (DuckDBVectors.isValid(validity, row)) {
                            values[i] = DuckDBVectors.getString(result.getData(chunk, i), row);
                        }
                    }
                    rows.add(values);
                }
            }
        }
        return rows;
    }

    /**
     * Makes the running query fail. Safe to call from any thread, also after {@link #close()}:
     * the two are synchronized so that a disconnected connection is never touched.
     */
    public synchronized void interrupt() {
        if (closed) {
            return;
        }
        try {
            lib.interrupt.invokeExact(handle);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            lib.disconnect.invokeExact(holder);
        } catch (Throwable ignore) {
            // Nothing to be done
        } finally {
            arena.close();
        }
    }

}
