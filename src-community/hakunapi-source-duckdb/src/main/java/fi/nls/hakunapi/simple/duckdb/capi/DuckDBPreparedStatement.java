package fi.nls.hakunapi.simple.duckdb.capi;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;

/**
 * A duckdb_prepared_statement. Parameter indices are 1-based, as in JDBC. DuckDB copies a bound
 * value, so the memory it is passed in only has to outlive the bind call; it comes from the
 * connection's arena all the same.
 */
public class DuckDBPreparedStatement implements AutoCloseable {

    private final DuckDBLibrary lib;
    private final Arena arena;
    private final MemorySegment holder;
    private final MemorySegment stmt;
    private final String sql;

    private boolean closed;

    public DuckDBPreparedStatement(DuckDBLibrary lib, Arena arena, MemorySegment connection, String sql)
            throws SQLException {
        this.lib = lib;
        this.arena = arena;
        this.sql = sql;
        this.holder = arena.allocate(ValueLayout.ADDRESS);
        int state;
        try {
            state = (int) lib.prepare.invokeExact(connection, arena.allocateFrom(sql), holder);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
        this.stmt = holder.get(ValueLayout.ADDRESS, 0);
        if (state != DuckDBLibrary.DUCKDB_SUCCESS) {
            String error;
            try {
                error = DuckDBLibrary.getString((MemorySegment) lib.prepare_error.invokeExact(stmt));
            } catch (Throwable t) {
                error = t.getMessage();
            }
            // Must be destroyed even when preparing failed
            close();
            throw new SQLException(error + ": " + sql);
        }
    }

    public void setBoolean(int i, boolean v) throws SQLException {
        try {
            check((int) lib.bind_boolean.invokeExact(stmt, (long) i, v), i);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    public void setInt(int i, int v) throws SQLException {
        try {
            check((int) lib.bind_int32.invokeExact(stmt, (long) i, v), i);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    public void setLong(int i, long v) throws SQLException {
        try {
            check((int) lib.bind_int64.invokeExact(stmt, (long) i, v), i);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    public void setFloat(int i, float v) throws SQLException {
        try {
            check((int) lib.bind_float.invokeExact(stmt, (long) i, v), i);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    public void setDouble(int i, double v) throws SQLException {
        try {
            check((int) lib.bind_double.invokeExact(stmt, (long) i, v), i);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    public void setString(int i, String v) throws SQLException {
        byte[] b = v.getBytes(StandardCharsets.UTF_8);
        MemorySegment s = arena.allocate(Math.max(1, b.length));
        MemorySegment.copy(b, 0, s, ValueLayout.JAVA_BYTE, 0, b.length);
        try {
            check((int) lib.bind_varchar_length.invokeExact(stmt, (long) i, s, (long) b.length), i);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    public void setBytes(int i, byte[] v) throws SQLException {
        MemorySegment s = arena.allocate(Math.max(1, v.length));
        MemorySegment.copy(v, 0, s, ValueLayout.JAVA_BYTE, 0, v.length);
        try {
            check((int) lib.bind_blob.invokeExact(stmt, (long) i, s, (long) v.length), i);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    public void setDate(int i, LocalDate v) throws SQLException {
        MemorySegment date = arena.allocate(DuckDBLibrary.DATE);
        date.set(ValueLayout.JAVA_INT, 0, Math.toIntExact(v.toEpochDay()));
        try {
            check((int) lib.bind_date.invokeExact(stmt, (long) i, date), i);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    /** As a TIMESTAMP, i.e. the instant's wall time in UTC */
    public void setTimestamp(int i, Instant v) throws SQLException {
        MemorySegment ts = timestamp(v);
        try {
            check((int) lib.bind_timestamp.invokeExact(stmt, (long) i, ts), i);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    public void setTimestampTz(int i, Instant v) throws SQLException {
        MemorySegment ts = timestamp(v);
        try {
            check((int) lib.bind_timestamp_tz.invokeExact(stmt, (long) i, ts), i);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    public void setNull(int i) throws SQLException {
        try {
            check((int) lib.bind_null.invokeExact(stmt, (long) i), i);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    /** Streams: the first chunk is available before the whole result has been computed */
    public DuckDBResult executeStreaming() throws SQLException {
        MemorySegment result = arena.allocate(DuckDBLibrary.RESULT);
        int state;
        try {
            state = (int) lib.execute_prepared_streaming.invokeExact(stmt, result);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
        return DuckDBResult.of(lib, arena, result, state, sql);
    }

    /** Materialises the whole result, for queries that return a row or two */
    public DuckDBResult execute() throws SQLException {
        MemorySegment result = arena.allocate(DuckDBLibrary.RESULT);
        int state;
        try {
            state = (int) lib.execute_prepared.invokeExact(stmt, result);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
        return DuckDBResult.of(lib, arena, result, state, sql);
    }

    private MemorySegment timestamp(Instant v) {
        MemorySegment ts = arena.allocate(DuckDBLibrary.TIMESTAMP);
        long micros = Math.addExact(Math.multiplyExact(v.getEpochSecond(), 1_000_000L), v.getNano() / 1000);
        ts.set(ValueLayout.JAVA_LONG, 0, micros);
        return ts;
    }

    private void check(int state, int i) throws SQLException {
        if (state != DuckDBLibrary.DUCKDB_SUCCESS) {
            throw new SQLException("Failed to bind parameter " + i + ": " + sql);
        }
    }

    @Override
    public String toString() {
        return sql;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            lib.destroy_prepare.invokeExact(holder);
        } catch (Throwable ignore) {
            // Nothing to be done
        }
    }

}
