package fi.nls.hakunapi.simple.duckdb.filter;

import java.sql.SQLException;

import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.simple.duckdb.SQLUtil;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBPreparedStatement;

public class SQLIsNotNull implements SQLFilter {

    @Override
    public String toSQL(Filter filter) {
        HakunaProperty prop = filter.getProp();
        return SQLUtil.toSQL(prop) + " IS NOT NULL";
    }

    @Override
    public int bind(Filter filter, DuckDBPreparedStatement ps, int i) throws SQLException {
        return i;
    }

}
