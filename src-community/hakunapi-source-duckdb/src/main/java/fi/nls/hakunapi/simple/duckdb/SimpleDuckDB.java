package fi.nls.hakunapi.simple.duckdb;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.QueryContext;
import fi.nls.hakunapi.core.ValueMapper;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.util.EmptyFeatureStream;
import fi.nls.hakunapi.core.util.U;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBConnection;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBDatabase;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBPreparedStatement;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBResult;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBVectors;

/**
 * Streaming DuckDB GeoParquet feature producer. Rows are read one at a time, see
 * {@link DuckDBFeatureStream}.
 */
public class SimpleDuckDB implements FeatureProducer {

    private static final Logger LOG = LoggerFactory.getLogger(SimpleDuckDB.class);

    /**
     * The offset from which a page is searched for before it is read, see DuckDBUtil.fromPage. DuckDB
     * finds an earlier page with a heap of the best rows, which is as fast.
     */
    static final int DEEP_OFFSET = 5000;

    private final DuckDBDatabase db;

    private final QueryTimeout timeout;

    public SimpleDuckDB(DuckDBDatabase db, QueryTimeout timeout) {
        this.db = db;
        this.timeout = timeout;
    }

    @Override
    public FeatureStream getFeatures(GetFeatureRequest request, GetFeatureCollection col) throws Exception {
        SQLFeatureType ft = (SQLFeatureType) col.getFt();
        List<Filter> filters = col.getFilters();
        int limit = request.getLimit();

        if (filters.stream().anyMatch(it -> it == Filter.DENY)) {
            return new EmptyFeatureStream();
        }

        QueryContext ctx = new QueryContext();
        ctx.setSRID(request.getSRID());
        ctx.setSourceShouldProjectToSrid(ft.isSourceWillProject());

        StringBuilder q = new StringBuilder();
        List<ValueMapper> mappers = DuckDBUtil.select(q, col.getProperties(), ctx);
        // Limit by n + 1 so that we know if there's next
        if (limit != LimitParam.UNLIMITED && request.getOffset() >= DEEP_OFFSET && ft.isRowNumbered()
                && col.getOrderBy() != null && !col.getOrderBy().isEmpty()) {
            DuckDBUtil.fromPage(q, ft.getParquetPaths(), ft.getPrimaryTable(), filters, col.getOrderBy(),
                    limit + 1, request.getOffset());
        } else {
            DuckDBUtil.from(q, ft.getParquetPaths(), ft.getPrimaryTable());
            DuckDBUtil.where(q, filters);
            if (limit != LimitParam.UNLIMITED) {
                DuckDBUtil.orderBy(q, col.getOrderBy());
                DuckDBUtil.limit(q, limit + 1);
                DuckDBUtil.offset(q, request.getOffset());
            }
        }
        String query = q.toString();

        DuckDBConnection c = null;
        DuckDBPreparedStatement ps = null;
        DuckDBResult rs = null;
        QueryTimeout.Deadline deadline = null;
        try {
            c = db.connect();
            deadline = timeout.start(c);
            ps = c.prepare(query);
            DuckDBUtil.bind(ps, filters);
            LOG.debug("{}", ps);
            rs = ps.executeStreaming();
            return new DuckDBFeatureStream(c, ps, rs, mappers, deadline);
        } catch (Exception e) {
            U.closeSilent(deadline);
            U.closeSilent(rs);
            U.closeSilent(ps);
            U.closeSilent(c);
            if (deadline != null && deadline.isExpired()) {
                throw deadline.exceeded(e);
            }
            throw QueryErrors.typed(e);
        }
    }

    @Override
    public int getNumberMatched(GetFeatureRequest request, GetFeatureCollection col) throws Exception {
        SQLFeatureType ft = (SQLFeatureType) col.getFt();
        List<Filter> filters = col.getFilters();

        StringBuilder q = new StringBuilder("SELECT COUNT(*)");
        DuckDBUtil.from(q, ft.getParquetPaths(), ft.getPrimaryTable());
        DuckDBUtil.where(q, filters);
        String query = q.toString();

        try (DuckDBConnection c = db.connect();
                QueryTimeout.Deadline deadline = timeout.start(c)) {
            try (DuckDBPreparedStatement ps = c.prepare(query)) {
                DuckDBUtil.bind(ps, filters);
                LOG.debug("{}", ps);
                try (DuckDBResult rs = ps.execute()) {
                    MemorySegment chunk = rs.fetchChunk();
                    if (chunk == null) {
                        return -1;
                    }
                    // COUNT(*) is a BIGINT
                    return (int) DuckDBVectors.ALL.get(ValueLayout.JAVA_LONG, rs.getData(chunk, 0));
                }
            } catch (Exception e) {
                if (deadline.isExpired()) {
                    throw deadline.exceeded(e);
                }
                throw QueryErrors.typed(e);
            }
        }
    }

}
