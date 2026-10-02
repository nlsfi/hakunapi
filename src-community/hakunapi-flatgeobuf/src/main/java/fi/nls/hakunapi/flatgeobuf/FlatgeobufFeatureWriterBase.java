package fi.nls.hakunapi.flatgeobuf;

import java.io.OutputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.FeatureWriter;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.geom.HakunaGeometry;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.core.property.HakunaPropertyWriters;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.schemas.Crs;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.util.PackedLocalDate;
import fi.nls.hakunapi.core.util.PackedLocalTime;

/**
 * Maps the FeatureWriter calls onto {@link FlatgeobufEncoder} columns. The id is
 * the first column, FlatGeobuf has no feature id of its own. Values of a column
 * this does not write (JSON, arrays, nested objects, other geometries) are
 * skipped, a null value is left out as FlatGeobuf does.
 */
public abstract class FlatgeobufFeatureWriterBase implements FeatureWriter {

    protected FlatgeobufEncoder fgb;
    protected SRIDCode srid;
    // Column names by index, and the column the next property is expected in, see getColumn
    protected String[] columnNames;
    protected int nextColumn;
    protected int object;
    protected int array;

    @Override
    public void init(OutputStream out, SRIDCode srid) throws Exception {
        this.fgb = new FlatgeobufEncoder(out);
        this.srid = srid;
    }

    @Override
    public void close() throws Exception {
        // An item by id request closes the writer without init when the feature is not found
        if (fgb != null) {
            fgb.flush();
        }
    }

    protected FlatgeobufHeader getHeader(FeatureType ft, String layername, long featuresCount) {
        HakunaProperty id = ft.getId();
        List<FlatgeobufColumn> cols = new ArrayList<>();
        cols.add(new FlatgeobufColumn(id.getName(), getIdColumnType(id.getType()), id.nullable(), id.unique(), true));
        for (HakunaProperty p : ft.getProperties()) {
            byte type = getColumnType(p.getType());
            if (type < 0 || p.getPropertyWriter() == HakunaPropertyWriters.HIDDEN || p.getName().equals(id.getName())) {
                continue;
            }
            cols.add(new FlatgeobufColumn(p.getName(), type, p.nullable(), p.unique(), false));
        }
        // The id is written by startFeature, a property of the same name is not written
        this.columnNames = new String[cols.size()];
        for (int i = 0; i < cols.size(); i++) {
            columnNames[i] = cols.get(i).name();
        }
        this.nextColumn = 1;

        HakunaPropertyGeometry geom = ft.getGeom();
        byte geometryType = geom == null ? GeometryType.Unknown : (byte) geom.getGeometryType().wkbType;
        boolean hasZ = srid.getDimension().hasZ();
        boolean hasM = srid.getDimension().hasM();
        return new FlatgeobufHeader(layername, ft.getTitle(), ft.getDescription(),
                geometryType, hasZ, hasM, cols, featuresCount, getCrs(srid.getSrid()));
    }

    protected static FlatgeobufCrs getCrs(int srid) {
        if (srid == Crs.CRS84_SRID) {
            return new FlatgeobufCrs("OGC", 0, "CRS84");
        }
        return srid == 0 ? null : new FlatgeobufCrs("EPSG", srid, null);
    }

    /**
     * @return -1 for the types not written, see the README
     */
    protected static byte getColumnType(HakunaPropertyType type) {
        return switch (type) {
        case BOOLEAN -> ColumnType.Bool;
        case INT -> ColumnType.Int;
        case LONG -> ColumnType.Long;
        case FLOAT -> ColumnType.Float;
        case DOUBLE -> ColumnType.Double;
        case STRING, UUID -> ColumnType.String;
        case DATE, TIMESTAMP, TIMESTAMPTZ -> ColumnType.DateTime;
        case JSON -> ColumnType.Json;
        case GEOMETRY, ARRAY -> -1;
        };
    }

    /**
     * Any id type other than INT and LONG reaches startFeature as a String
     */
    protected static byte getIdColumnType(HakunaPropertyType type) {
        return switch (type) {
        case INT -> ColumnType.Int;
        case LONG -> ColumnType.Long;
        default -> ColumnType.String;
        };
    }

    protected void writeId(String fid) {
        fgb.writeString(0, fid);
    }

    protected void writeId(long fid) {
        if (fgb.getColumnType(0) == ColumnType.Int) {
            fgb.writeInt(0, (int) fid);
        } else {
            fgb.writeLong(0, fid);
        }
    }

    protected void writeId(int fid) {
        if (fgb.getColumnType(0) == ColumnType.Long) {
            fgb.writeLong(0, fid);
        } else {
            fgb.writeInt(0, fid);
        }
    }

    @Override
    public void end(boolean timeStamp, List<Link> links, int numberReturned) throws Exception {
        // NOP
    }

    @Override
    public void writeTimeStamp() throws Exception {
        // NOP
    }

    @Override
    public void writeLinks(List<Link> link) throws Exception {
        // NOP
    }

    @Override
    public void writeNumberReturned(int numberReturned) throws Exception {
        // NOP
    }

    @Override
    public void writeAttribute(String name, String value) throws Exception {
        writeProperty(name, value);
    }

    @Override
    public void writeGeometry(String name, HakunaGeometry geometry) throws Exception {
        if (geometry != null && object == 0 && array == 0) {
            fgb.writeGeometry(geometry);
        }
    }

    @Override
    public void writeProperty(String name, HakunaGeometry geometry) throws Exception {
        // NOP
        // Single geometry per feature
    }

    @Override
    public void writeProperty(String name, String value) throws Exception {
        int i = getColumn(name);
        if (i >= 0 && value != null) {
            fgb.writeString(i, value);
        }
    }

    @Override
    public void writeProperty(String name, LocalDate value) throws Exception {
        int i = getColumn(name);
        if (i >= 0 && value != null) {
            fgb.writeDate(i, value.getYear(), value.getMonthValue(), value.getDayOfMonth());
        }
    }

    @Override
    public void writeProperty(String name, LocalDateTime value) throws Exception {
        int i = getColumn(name);
        if (i >= 0 && value != null) {
            fgb.writeDateTime(i, value.getYear(), value.getMonthValue(), value.getDayOfMonth(),
                    value.getHour(), value.getMinute(), value.getSecond(), value.getNano(), false);
        }
    }

    @Override
    public void writeProperty(String name, Instant value) throws Exception {
        int i = getColumn(name);
        if (i >= 0 && value != null) {
            LocalDateTime t = LocalDateTime.ofInstant(value, ZoneOffset.UTC);
            fgb.writeDateTime(i, t.getYear(), t.getMonthValue(), t.getDayOfMonth(),
                    t.getHour(), t.getMinute(), t.getSecond(), t.getNano(), true);
        }
    }

    @Override
    public void writeTimestampProperty(String name, int date, long time) throws Exception {
        int i = getColumn(name);
        if (i >= 0) {
            fgb.writeDateTime(i,
                    PackedLocalDate.getYear(date), PackedLocalDate.getMonth(date), PackedLocalDate.getDay(date),
                    PackedLocalTime.getHour(time), PackedLocalTime.getMins(time), PackedLocalTime.getSecs(time),
                    PackedLocalTime.getNano(time), false);
        }
    }

    @Override
    public void writeProperty(String name, boolean value) throws Exception {
        int i = getColumn(name);
        if (i >= 0) {
            fgb.writeBoolean(i, value);
        }
    }

    @Override
    public void writeProperty(String name, int value) throws Exception {
        int i = getColumn(name);
        if (i >= 0) {
            fgb.writeInt(i, value);
        }
    }

    @Override
    public void writeProperty(String name, long value) throws Exception {
        int i = getColumn(name);
        if (i >= 0) {
            fgb.writeLong(i, value);
        }
    }

    @Override
    public void writeProperty(String name, float value) throws Exception {
        int i = getColumn(name);
        if (i >= 0) {
            fgb.writeFloat(i, value);
        }
    }

    @Override
    public void writeProperty(String name, double value) throws Exception {
        int i = getColumn(name);
        if (i >= 0) {
            fgb.writeDouble(i, value);
        }
    }

    @Override
    public void writeJsonProperty(String name, byte[] json) throws Exception {
        int i = getColumn(name);
        if (i >= 0 && json != null) {
            fgb.writeJson(i, json);
        }
    }

    @Override
    public void writeNullProperty(String name) throws Exception {
        // A null value is a property left out, only the expected column moves on
        getColumn(name);
    }

    @Override
    public void writeStartObject(String name) throws Exception {
        object++;
    }

    @Override
    public void writeCloseObject() throws Exception {
        object--;
    }

    @Override
    public void writeStartArray(String name) throws Exception {
        array++;
    }

    @Override
    public void writeCloseArray() throws Exception {
        array--;
    }

    /**
     * The properties of every feature come in the same order, by the same String
     * instances, so the column after the previous one is tried first, by reference.
     * Only a property that is not a column (an array, a hidden one) or comes out of
     * order goes through the columns one by one.
     *
     * @return the column index, -1 if the value is not written
     */
    protected int getColumn(String name) {
        if (object > 0 || array > 0) {
            return -1;
        }
        int i = nextColumn;
        if (i == columnNames.length) {
            // The id is column 0 and is not written by name
            i = 1;
        }
        if (i < columnNames.length && columnNames[i] == name) {
            nextColumn = i + 1;
            return i;
        }
        for (int c = 1; c < columnNames.length; c++) {
            if (columnNames[c].equals(name)) {
                nextColumn = c + 1;
                return c;
            }
        }
        return -1;
    }

}
