package fi.nls.hakunapi.simple.duckdb.filter;

import java.sql.SQLException;

import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.WKBWriter;

import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.simple.duckdb.SQLFeatureType;
import fi.nls.hakunapi.simple.duckdb.SQLUtil;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBPreparedStatement;

/**
 * A spatial predicate, exact.
 *
 * <p>The performance of GeoParquet reads comes from row-group / page pruning. When the file carries
 * a GeoParquet 1.1 covering bbox struct column ({@code struct<xmin,ymin,xmax,ymax>}) and the
 * predicate can only be true when the envelopes intersect, as with the implicit {@code &&} of
 * PostGIS, it is preceded by a plain comparison of the struct's fields. DuckDB pushes that down to
 * the Parquet statistics and skips whole row groups, and reads the geometries of the others only
 * where the comparison holds.
 *
 * <p>Without a covering column pruning relies on GeoParquet 2.0 native GEOMETRY column statistics
 * (newer DuckDB).
 */
public abstract class DuckDBGeometryFunction implements SQLFilter {

    public abstract String getFunctionName();

    /** Whether the predicate implies that the envelopes intersect */
    protected boolean impliesEnvelopesIntersect() {
        return true;
    }

    @Override
    public String toSQL(Filter filter) {
        HakunaProperty prop = filter.getProp();
        // DuckDB spatial ST_GeomFromWKB takes a single WKB blob argument (no SRID).
        String exact = String.format("%s(%s, ST_GeomFromWKB(?))", getFunctionName(), SQLUtil.toSQL(prop));
        if (!usesCovering(filter)) {
            return exact;
        }
        // Two bboxes intersect iff a.xmin <= b.xmax AND a.xmax >= b.xmin (and likewise for y).
        // Parenthesised as one: the filter may be under a NOT
        String bbox = SQLUtil.toSQL(prop.getTable(), getBboxColumn(prop));
        return String.format("(%1$s.xmin <= ? AND %1$s.xmax >= ? AND %1$s.ymin <= ? AND %1$s.ymax >= ? AND %2$s)",
                bbox, exact);
    }

    @Override
    public int bind(Filter filter, DuckDBPreparedStatement ps, int i) throws SQLException {
        Geometry geom = (Geometry) filter.getValue();
        if (usesCovering(filter)) {
            Envelope e = geom.getEnvelopeInternal();
            ps.setDouble(i++, e.getMaxX());
            ps.setDouble(i++, e.getMinX());
            ps.setDouble(i++, e.getMaxY());
            ps.setDouble(i++, e.getMinY());
        }

        int outputDimension = geom.getDimension() > 2 ? 3 : 2;
        byte[] wkb = new WKBWriter(outputDimension, false).write(geom);
        ps.setBytes(i++, wkb);

        return i;
    }

    private boolean usesCovering(Filter filter) {
        // An empty geometry has no envelope to compare with
        return impliesEnvelopesIntersect() && getBboxColumn(filter.getProp()) != null
                && !((Geometry) filter.getValue()).isEmpty();
    }

    private static String getBboxColumn(HakunaProperty prop) {
        return ((SQLFeatureType) prop.getFeatureType()).getBboxColumn();
    }

}
