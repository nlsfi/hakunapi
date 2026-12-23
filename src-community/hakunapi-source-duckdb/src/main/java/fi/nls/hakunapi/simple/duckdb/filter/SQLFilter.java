package fi.nls.hakunapi.simple.duckdb.filter;

import java.sql.SQLException;

import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBPreparedStatement;

public interface SQLFilter {

    public String toSQL(Filter filter);
    public int bind(Filter filter, DuckDBPreparedStatement ps, int i) throws SQLException;

}
