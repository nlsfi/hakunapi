package fi.nls.hakunapi.simple.duckdb.filter;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.simple.duckdb.SQLFeatureType;
import fi.nls.hakunapi.simple.duckdb.SQLUtil;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBPreparedStatement;

public abstract class SQLComparison implements SQLFilter {

    @Override
    public String toSQL(Filter filter) {
        String property = caseInsensitiveWrap(filter, SQLUtil.toSQL(filter.getProp()));
        return property + getOp() + "?";
    }

    protected static String caseInsensitiveWrap(Filter filter, String propertyName) {
        if (!filter.isCaseInsensitive()) {
            return propertyName;
        }
        HakunaProperty prop = filter.getProp();
        SQLFeatureType sft = (SQLFeatureType) prop.getFeatureType();
        switch (sft.getCaseInsensitiveStrategy()) {
        case LOWER: return String.format("lower(%s)", propertyName);
        case UPPER: return String.format("upper(%s)", propertyName);
        default: throw new IllegalArgumentException("Unknown caseInsensitiveStrategy " + sft.getCaseInsensitiveStrategy());
        }
    }

    @Override
    public int bind(Filter filter, DuckDBPreparedStatement ps, int i) throws SQLException {
        return doBind(filter, ps, i);
    }
    
    protected static int doBind(Filter filter, DuckDBPreparedStatement ps, int i) throws SQLException {
        Object value = filter.getValue();
        if (value instanceof Boolean) {
            ps.setBoolean(i, (Boolean) value);
        } else if (value instanceof Integer) {
            ps.setInt(i, (Integer) value);
        } else if (value instanceof Long) {
            ps.setLong(i, (Long) value);
        } else if (value instanceof Float) {
            ps.setFloat(i, (Float) value);
        } else if (value instanceof Double) {
            ps.setDouble(i, (Double) value);
        } else if (value instanceof String) {
            String s = (String) value;
            if (filter.isCaseInsensitive()) {
                SQLFeatureType sft = (SQLFeatureType) filter.getProp().getFeatureType();
                switch (sft.getCaseInsensitiveStrategy()) {
                case LOWER:
                    s = s.toLowerCase();
                    break;
                case UPPER:
                    s = s.toUpperCase();
                    break;
                default:
                    throw new IllegalArgumentException("Unknown caseInsensitiveStrategy " + sft.getCaseInsensitiveStrategy());
                }
            }
            ps.setString(i, s);
        } else if (value instanceof LocalDate) {
            ps.setDate(i, (LocalDate) value);
        } else if (value instanceof Instant) {
            setInstant(filter, ps, i, (Instant) value);
        } else if (value instanceof OffsetDateTime) {
            setInstant(filter, ps, i, ((OffsetDateTime) value).toInstant());
        } else if (value instanceof LocalDateTime) {
            // What a TIMESTAMP property parses a value without an offset to
            ps.setTimestamp(i, ((LocalDateTime) value).toInstant(ZoneOffset.UTC));
        } else if (value instanceof UUID) {
            // DuckDB casts the string to the UUID column's type
            ps.setString(i, value.toString());
        } else {
            throw new UnsupportedOperationException("Unsupported value type " + value.getClass().getName());
        }
        return i + 1;
    }

    /**
     * A TIMESTAMP column has no zone, and hakunapi reads its values as UTC. Bind the instant's UTC
     * wall time to it, so DuckDB does not cast through its session time zone.
     */
    private static void setInstant(Filter filter, DuckDBPreparedStatement ps, int i, Instant value) throws SQLException {
        if (filter.getProp().getType() == HakunaPropertyType.TIMESTAMP) {
            ps.setTimestamp(i, value);
        } else {
            ps.setTimestampTz(i, value);
        }
    }

    public abstract String getOp();

}
