package fi.nls.hakunapi.simple.duckdb;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;

import javax.sql.DataSource;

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

/**
 * Streaming DuckDB GeoParquet feature producer. Rows are read one at a time, see
 * {@link ResultSetFeatureStream}.
 */
public class SimpleDuckDB implements FeatureProducer {

    private static final Logger LOG = LoggerFactory.getLogger(SimpleDuckDB.class);

    private final DataSource ds;

    public SimpleDuckDB(DataSource ds) {
        this.ds = ds;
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
        DuckDBUtil.from(q, ft.getParquetPath(), ft.getPrimaryTable());
        DuckDBUtil.where(q, filters);
        if (limit != LimitParam.UNLIMITED) {
            DuckDBUtil.orderBy(q, col.getOrderBy());
            // Limit by n + 1 so that we know if there's next
            DuckDBUtil.limit(q, limit + 1);
            DuckDBUtil.offset(q, request.getOffset());
        }
        String query = q.toString();

        Connection c = null;
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            c = ds.getConnection();
            ps = c.prepareStatement(query);
            DuckDBUtil.bind(c, ps, filters);
            LOG.debug("{}", ps);
            rs = ps.executeQuery();
            int numColsRs = rs.getMetaData().getColumnCount();
            return new ResultSetFeatureStream(c, ps, rs, numColsRs, mappers);
        } catch (Exception e) {
            U.closeSilent(rs);
            U.closeSilent(ps);
            U.closeSilent(c);
            throw e;
        }
    }

    @Override
    public int getNumberMatched(GetFeatureRequest request, GetFeatureCollection col) throws Exception {
        SQLFeatureType ft = (SQLFeatureType) col.getFt();
        List<Filter> filters = col.getFilters();

        StringBuilder q = new StringBuilder("SELECT COUNT(*)");
        DuckDBUtil.from(q, ft.getParquetPath(), ft.getPrimaryTable());
        DuckDBUtil.where(q, filters);
        String query = q.toString();

        try (Connection c = ds.getConnection();
                PreparedStatement ps = c.prepareStatement(query)) {
            DuckDBUtil.bind(c, ps, filters);
            LOG.debug("{}", ps);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return -1;
                }
                return rs.getInt(1);
            }
        }
    }

}
