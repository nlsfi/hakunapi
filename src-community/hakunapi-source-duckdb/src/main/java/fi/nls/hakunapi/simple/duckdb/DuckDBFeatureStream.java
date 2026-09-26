package fi.nls.hakunapi.simple.duckdb;

import java.lang.foreign.MemorySegment;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
 */
public class DuckDBFeatureStream implements FeatureStream {

    private static final Logger LOG = LoggerFactory.getLogger(DuckDBFeatureStream.class);

    private final DuckDBConnection c;
    private final DuckDBPreparedStatement ps;
    private final DuckDBResult rs;
    private final DuckDBChunkValueProvider valueProvider;
    private final List<ValueMapper> mappers;
    private final ValueContainer container;

    // Row within the current chunk, and the number of rows in it
    private int row;
    private int size;
    private boolean ready;
    private boolean closed;

    public DuckDBFeatureStream(DuckDBConnection c, DuckDBPreparedStatement ps, DuckDBResult rs,
            List<ValueMapper> mappers) {
        this.c = c;
        this.ps = ps;
        this.rs = rs;
        this.valueProvider = new DuckDBChunkValueProvider(rs);
        this.mappers = mappers;
        this.container = new ObjectArrayValueContainer(mappers.size());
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
                MemorySegment chunk = rs.fetchChunk();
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
            LOG.error("Failed to retrieve more features", e);
            close();
            return false;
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
        rs.close();
        ps.close();
        c.close();
    }

}
