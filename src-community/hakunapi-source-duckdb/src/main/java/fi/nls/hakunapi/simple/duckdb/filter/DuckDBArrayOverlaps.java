package fi.nls.hakunapi.simple.duckdb.filter;

import java.sql.SQLException;
import java.util.List;

import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyArray;
import fi.nls.hakunapi.simple.duckdb.SQLUtil;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBPreparedStatement;

public class DuckDBArrayOverlaps implements SQLFilter {

    @Override
    public String toSQL(Filter filter) {
        HakunaProperty prop = filter.getProp();
        List<?> arr = (List<?>) filter.getValue();
        // DuckDB has no postgres-style && operator; list_has_any tests list overlap.
        // The list is a literal of one parameter per element, so each binds as a plain value.
        StringBuilder sb = new StringBuilder();
        sb.append("list_has_any(").append(SQLUtil.toSQL(prop)).append(", [");
        for (int j = 0; j < arr.size(); j++) {
            sb.append("?,");
        }
        if (!arr.isEmpty()) {
            sb.setLength(sb.length() - 1);
        }
        sb.append("])");
        return sb.toString();
    }

    @Override
    public int bind(Filter filter, DuckDBPreparedStatement ps, int i) throws SQLException {
        HakunaPropertyArray prop = (HakunaPropertyArray) filter.getProp();
        List<?> arr = (List<?>) filter.getValue();
        for (Object value : arr) {
            switch (prop.getComponentType()) {
            case BOOLEAN:
                ps.setBoolean(i++, (Boolean) value);
                break;
            case INT:
                ps.setInt(i++, ((Number) value).intValue());
                break;
            case LONG:
                ps.setLong(i++, ((Number) value).longValue());
                break;
            case FLOAT:
                ps.setFloat(i++, ((Number) value).floatValue());
                break;
            case DOUBLE:
                ps.setDouble(i++, ((Number) value).doubleValue());
                break;
            case STRING:
                ps.setString(i++, (String) value);
                break;
            default:
                throw new IllegalArgumentException("No handler for array of type " + prop.getComponentType());
            }
        }
        return i;
    }

}
