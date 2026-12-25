package fi.nls.hakunapi.simple.duckdb;

import java.lang.foreign.MemorySegment;
import java.sql.SQLException;
import java.util.List;

import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.ObjectArrayValueContainer;
import fi.nls.hakunapi.core.ValueContainer;
import fi.nls.hakunapi.core.ValueMapper;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBConnection;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBPreparedStatement;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBResult;

/**
 * Streams a DuckDB result chunk by chunk, one row at a time into a single reused
 * {@link ValueContainer}.
 *
 * <p>A chunk is destroyed when the next one is fetched, which happens inside {@link #hasNext()}
 * once the previous row has been consumed. So the {@link ValueProvider} returned by
 * {@link #next()} - geometry views into the chunk included - is valid until the following
 * {@link #hasNext()}, the same discipline every caller already follows.
 *
 * <p>Owns the connection and everything opened through it, and is confined to the thread that
 * opened them.
 *
 * <p>A failure is thrown, not logged as the end of the stream, so that a cut off result is not
 * written out as a complete one.
 */
public class DuckDBFeatureStream implements FeatureStream {

    private final DuckDBConnection c;
    private final DuckDBPreparedStatement ps;
    private final DuckDBResult rs;
    private final DuckDBChunkValueProvider valueProvider;
    private final List<ValueMapper> mappers;
    private final ValueContainer container;
    private final QueryTimeout.Deadline deadline;

    // Row within the current chunk, and the number of rows in it
    private int row;
    private int size;
    private boolean ready;
    private boolean closed;

    public DuckDBFeatureStream(DuckDBConnection c, DuckDBPreparedStatement ps, DuckDBResult rs,
            List<ValueMapper> mappers, QueryTimeout.Deadline deadline) {
        this.c = c;
        this.ps = ps;
        this.rs = rs;
        this.valueProvider = new DuckDBChunkValueProvider(rs);
        this.mappers = mappers;
        this.deadline = deadline;
        this.container = new ObjectArrayValueContainer(mappers.size());
        deadline.pause();
    }

    @Override
    public boolean hasNext() {
        if (ready) {
            return true;
        }
        if (closed) {
            return false;
        }
        try {
            if (++row >= size) {
                MemorySegment chunk = fetchChunk();
                // Checked even without an error: an interrupt that came too late for this chunk
                if (deadline.isExpired()) {
                    throw new SQLException("Out of time");
                }
                if (chunk == null) {
                    close();
                    return false;
                }
                size = rs.getChunkSize(chunk);
                valueProvider.setChunk(rs, chunk);
                row = 0;
            }
            valueProvider.setRow(row);
            for (ValueMapper mapper : mappers) {
                mapper.accept(valueProvider, container);
            }
            ready = true;
            return true;
        } catch (Exception e) {
            boolean expired = deadline.isExpired();
            close();
            if (expired) {
                throw deadline.exceeded(e);
            }
            throw new IllegalStateException("Failed to retrieve more features", QueryErrors.typed(e));
        }
    }

    private MemorySegment fetchChunk() throws SQLException {
        deadline.resume();
        try {
            return rs.fetchChunk();
        } finally {
            deadline.pause();
        }
    }

    @Override
    public ValueProvider next() {
        ready = false;
        return container;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        deadline.close();
        rs.close();
        ps.close();
        c.close();
    }

}
