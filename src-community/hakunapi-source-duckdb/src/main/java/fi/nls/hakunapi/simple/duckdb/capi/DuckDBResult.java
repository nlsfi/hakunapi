package fi.nls.hakunapi.simple.duckdb.capi;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SegmentAllocator;
import java.lang.foreign.ValueLayout;
import java.sql.SQLException;

/**
 * A duckdb_result and its current data chunk. {@link #fetchChunk()} destroys the previous chunk,
 * so every address read from a chunk is valid until the next fetch or {@link #close()}.
 */
public class DuckDBResult implements AutoCloseable {

    private final DuckDBLibrary lib;
    private final Arena arena;
    private final MemorySegment result;
    private final MemorySegment chunkHolder;

    private final String[] names;
    private final int[] typeIds;
    private final String[] aliases;
    /** DECIMAL columns: the physical type of the value and its scale */
    private final int[] decimalInternalTypes;
    private final int[] decimalScales;

    private MemorySegment chunk;
    private boolean closed;

    /**
     * Takes ownership of {@code result}: on failure it is destroyed and the error thrown.
     */
    public static DuckDBResult of(DuckDBLibrary lib, Arena arena, MemorySegment result, int state, String sql)
            throws SQLException {
        if (state != DuckDBLibrary.DUCKDB_SUCCESS) {
            String error;
            try {
                error = DuckDBLibrary.getString((MemorySegment) lib.result_error.invokeExact(result));
                lib.destroy_result.invokeExact(result);
            } catch (Throwable t) {
                throw DuckDBLibrary.toSQLException(t);
            }
            throw new SQLException(error + ": " + sql);
        }
        try {
            return new DuckDBResult(lib, arena, result);
        } catch (Throwable t) {
            try {
                lib.destroy_result.invokeExact(result);
            } catch (Throwable ignore) {
                // The original failure is the one worth reporting
            }
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    private DuckDBResult(DuckDBLibrary lib, Arena arena, MemorySegment result) throws Throwable {
        this.lib = lib;
        this.arena = arena;
        this.result = result;
        this.chunkHolder = arena.allocate(ValueLayout.ADDRESS);

        int n = (int) (long) lib.column_count.invokeExact(result);
        names = new String[n];
        typeIds = new int[n];
        aliases = new String[n];
        decimalInternalTypes = new int[n];
        decimalScales = new int[n];
        MemorySegment typeHolder = arena.allocate(ValueLayout.ADDRESS);
        for (int i = 0; i < n; i++) {
            names[i] = DuckDBLibrary.getString((MemorySegment) lib.column_name.invokeExact(result, (long) i));
            MemorySegment type = (MemorySegment) lib.column_logical_type.invokeExact(result, (long) i);
            try {
                typeIds[i] = (int) lib.get_type_id.invokeExact(type);
                aliases[i] = lib.getStringAndFree((MemorySegment) lib.logical_type_get_alias.invokeExact(type));
                if (typeIds[i] == DuckDBLibrary.TYPE_DECIMAL) {
                    decimalInternalTypes[i] = (int) lib.decimal_internal_type.invokeExact(type);
                    decimalScales[i] = Byte.toUnsignedInt((byte) lib.decimal_scale.invokeExact(type));
                }
            } finally {
                typeHolder.set(ValueLayout.ADDRESS, 0, type);
                lib.destroy_logical_type.invokeExact(typeHolder);
            }
        }
    }

    /** Native memory that lives as long as the connection */
    public SegmentAllocator getAllocator() {
        return arena;
    }

    public int getColumnCount() {
        return names.length;
    }

    public String getColumnName(int i) {
        return names[i];
    }

    /** duckdb_type, see DuckDBLibrary.TYPE_* */
    public int getTypeId(int i) {
        return typeIds[i];
    }

    /** The logical type's alias, e.g. JSON for a VARCHAR, or null */
    public String getAlias(int i) {
        return aliases[i];
    }

    public int getDecimalInternalType(int i) {
        return decimalInternalTypes[i];
    }

    public int getDecimalScale(int i) {
        return decimalScales[i];
    }

    public boolean isStreaming() throws SQLException {
        try {
            return (boolean) lib.result_is_streaming.invokeExact(result);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    /**
     * Destroys the current chunk and fetches the next one.
     * @return the chunk, or null when the result is exhausted
     */
    public MemorySegment fetchChunk() throws SQLException {
        try {
            destroyChunk();
            MemorySegment next = (MemorySegment) lib.fetch_chunk.invokeExact(result);
            if (next.equals(MemorySegment.NULL)) {
                String error = DuckDBLibrary.getString((MemorySegment) lib.result_error.invokeExact(result));
                if (error != null) {
                    throw new SQLException(error);
                }
                return null;
            }
            chunk = next;
            if ((long) lib.data_chunk_get_size.invokeExact(chunk) == 0) {
                // An empty chunk also marks the end
                destroyChunk();
                return null;
            }
            return chunk;
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    public int getChunkSize(MemorySegment chunk) throws SQLException {
        try {
            return (int) (long) lib.data_chunk_get_size.invokeExact(chunk);
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    /** Address of column i's data in the chunk */
    public long getData(MemorySegment chunk, int i) throws SQLException {
        try {
            MemorySegment vector = (MemorySegment) lib.data_chunk_get_vector.invokeExact(chunk, (long) i);
            return ((MemorySegment) lib.vector_get_data.invokeExact(vector)).address();
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    /** Address of column i's validity mask in the chunk, 0 when every row is valid */
    public long getValidity(MemorySegment chunk, int i) throws SQLException {
        try {
            MemorySegment vector = (MemorySegment) lib.data_chunk_get_vector.invokeExact(chunk, (long) i);
            return ((MemorySegment) lib.vector_get_validity.invokeExact(vector)).address();
        } catch (Throwable t) {
            throw DuckDBLibrary.toSQLException(t);
        }
    }

    private void destroyChunk() throws Throwable {
        if (chunk == null) {
            return;
        }
        chunkHolder.set(ValueLayout.ADDRESS, 0, chunk);
        chunk = null;
        lib.destroy_data_chunk.invokeExact(chunkHolder);
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            destroyChunk();
        } catch (Throwable ignore) {
            // Destroy the result regardless
        }
        try {
            lib.destroy_result.invokeExact(result);
        } catch (Throwable ignore) {
            // Nothing to be done
        }
    }

}
