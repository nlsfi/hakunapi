package fi.nls.hakunapi.simple.duckdb;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.SegmentAllocator;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.geom.HakunaGeometry;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBLibrary;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBResult;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBVectors;

/**
 * One row of the current data chunk, read straight from the chunk's vectors.
 *
 * {@link #setChunk} reads each column's data and validity address once per chunk; a value is then
 * a validity bit test and one read at an offset. Values are only valid until the chunk is
 * destroyed, i.e. until the stream fetches the next one - the mappers copy them into the
 * container, and the one thing that stays a view, the geometry, lives exactly as long as the
 * container's row does.
 */
public class DuckDBChunkValueProvider implements ValueProvider {

    private static final double TWO_TO_64 = 18446744073709551616.0;

    private final int[] typeIds;
    private final int[] decimalInternalTypes;
    private final double[] decimalDivisors;
    private final long[] data;
    private final long[] validity;
    private final HakunaGeometryDuckDB[] geometries;
    private final HakunaGeometryDuckDBInPlace[] inPlace;
    private final SegmentAllocator allocator;

    private byte[] scratch = new byte[256];
    private int row;

    public DuckDBChunkValueProvider(DuckDBResult result) {
        int n = result.getColumnCount();
        typeIds = new int[n];
        decimalInternalTypes = new int[n];
        decimalDivisors = new double[n];
        data = new long[n];
        validity = new long[n];
        geometries = new HakunaGeometryDuckDB[n];
        inPlace = new HakunaGeometryDuckDBInPlace[n];
        allocator = result.getAllocator();
        for (int i = 0; i < n; i++) {
            typeIds[i] = result.getTypeId(i);
            if (typeIds[i] == DuckDBLibrary.TYPE_DECIMAL) {
                decimalInternalTypes[i] = result.getDecimalInternalType(i);
                decimalDivisors[i] = Math.pow(10, result.getDecimalScale(i));
            }
        }
    }

    public void setChunk(DuckDBResult result, MemorySegment chunk) throws SQLException {
        for (int i = 0; i < data.length; i++) {
            data[i] = result.getData(chunk, i);
            validity[i] = result.getValidity(chunk, i);
        }
    }

    public void setRow(int row) {
        this.row = row;
    }

    @Override
    public int size() {
        return data.length;
    }

    @Override
    public boolean isNull(int i) {
        return !DuckDBVectors.isValid(validity[i], row);
    }

    @Override
    public Boolean getBoolean(int i) {
        return isNull(i) ? null : getPrimitiveBoolean(i);
    }

    @Override
    public boolean getPrimitiveBoolean(int i) {
        if (typeIds[i] != DuckDBLibrary.TYPE_BOOLEAN) {
            throw wrongType(i, "BOOLEAN");
        }
        return DuckDBVectors.ALL.get(ValueLayout.JAVA_BYTE, data[i] + row) != 0;
    }

    @Override
    public Integer getInt(int i) {
        return isNull(i) ? null : getPrimitiveInt(i);
    }

    @Override
    public int getPrimitiveInt(int i) {
        long d = data[i];
        switch (typeIds[i]) {
        case DuckDBLibrary.TYPE_INTEGER:
            return DuckDBVectors.ALL.get(ValueLayout.JAVA_INT, d + ((long) row << 2));
        case DuckDBLibrary.TYPE_SMALLINT:
            return (int) DuckDBVectors.ALL.get(ValueLayout.JAVA_SHORT, d + ((long) row << 1));
        case DuckDBLibrary.TYPE_TINYINT:
            return (int) DuckDBVectors.ALL.get(ValueLayout.JAVA_BYTE, d + row);
        case DuckDBLibrary.TYPE_USMALLINT:
            return Short.toUnsignedInt(DuckDBVectors.ALL.get(ValueLayout.JAVA_SHORT, d + ((long) row << 1)));
        case DuckDBLibrary.TYPE_UTINYINT:
            return Byte.toUnsignedInt(DuckDBVectors.ALL.get(ValueLayout.JAVA_BYTE, d + row));
        default:
            throw wrongType(i, "INT");
        }
    }

    @Override
    public Long getLong(int i) {
        return isNull(i) ? null : getPrimitiveLong(i);
    }

    @Override
    public long getPrimitiveLong(int i) {
        switch (typeIds[i]) {
        case DuckDBLibrary.TYPE_BIGINT:
            return DuckDBVectors.ALL.get(ValueLayout.JAVA_LONG, data[i] + ((long) row << 3));
        case DuckDBLibrary.TYPE_UINTEGER:
            return Integer.toUnsignedLong(DuckDBVectors.ALL.get(ValueLayout.JAVA_INT, data[i] + ((long) row << 2)));
        case DuckDBLibrary.TYPE_INTEGER:
        case DuckDBLibrary.TYPE_SMALLINT:
        case DuckDBLibrary.TYPE_TINYINT:
        case DuckDBLibrary.TYPE_USMALLINT:
        case DuckDBLibrary.TYPE_UTINYINT:
            return getPrimitiveInt(i);
        default:
            throw wrongType(i, "LONG");
        }
    }

    @Override
    public Float getFloat(int i) {
        return isNull(i) ? null : getPrimitiveFloat(i);
    }

    @Override
    public float getPrimitiveFloat(int i) {
        if (typeIds[i] != DuckDBLibrary.TYPE_FLOAT) {
            throw wrongType(i, "FLOAT");
        }
        return DuckDBVectors.ALL.get(ValueLayout.JAVA_FLOAT, data[i] + ((long) row << 2));
    }

    @Override
    public Double getDouble(int i) {
        return isNull(i) ? null : getPrimitiveDouble(i);
    }

    @Override
    public double getPrimitiveDouble(int i) {
        long d = data[i];
        switch (typeIds[i]) {
        case DuckDBLibrary.TYPE_DOUBLE:
            return DuckDBVectors.ALL.get(ValueLayout.JAVA_DOUBLE, d + ((long) row << 3));
        case DuckDBLibrary.TYPE_FLOAT:
            return (double) DuckDBVectors.ALL.get(ValueLayout.JAVA_FLOAT, d + ((long) row << 2));
        case DuckDBLibrary.TYPE_DECIMAL:
            return getDecimal(i, d);
        default:
            throw wrongType(i, "DOUBLE");
        }
    }

    /** The unscaled value is stored in the smallest integer type its width fits */
    private double getDecimal(int i, long d) {
        switch (decimalInternalTypes[i]) {
        case DuckDBLibrary.TYPE_SMALLINT:
            return DuckDBVectors.ALL.get(ValueLayout.JAVA_SHORT, d + ((long) row << 1)) / decimalDivisors[i];
        case DuckDBLibrary.TYPE_INTEGER:
            return DuckDBVectors.ALL.get(ValueLayout.JAVA_INT, d + ((long) row << 2)) / decimalDivisors[i];
        case DuckDBLibrary.TYPE_BIGINT:
            return DuckDBVectors.ALL.get(ValueLayout.JAVA_LONG, d + ((long) row << 3)) / decimalDivisors[i];
        case DuckDBLibrary.TYPE_HUGEINT:
            // duckdb_hugeint { uint64_t lower; int64_t upper; }
            long lower = DuckDBVectors.ALL.get(ValueLayout.JAVA_LONG, d + ((long) row << 4));
            long upper = DuckDBVectors.ALL.get(ValueLayout.JAVA_LONG, d + ((long) row << 4) + 8);
            double unsignedLower = (lower >>> 1) * 2.0 + (lower & 1);
            return (upper * TWO_TO_64 + unsignedLower) / decimalDivisors[i];
        default:
            throw new IllegalStateException("Unexpected DECIMAL internal type " + decimalInternalTypes[i]);
        }
    }

    @Override
    public String getString(int i) {
        if (isNull(i)) {
            return null;
        }
        if (typeIds[i] != DuckDBLibrary.TYPE_VARCHAR) {
            throw wrongType(i, "STRING");
        }
        long d = data[i];
        int length = DuckDBVectors.getStringLength(d, row);
        if (length > scratch.length) {
            scratch = new byte[Math.max(length, scratch.length * 2)];
        }
        DuckDBVectors.copy(DuckDBVectors.getStringAddress(d, row, length), scratch, 0, length);
        return new String(scratch, 0, length, StandardCharsets.UTF_8);
    }

    @Override
    public byte[] getJSON(int i) {
        if (isNull(i)) {
            return null;
        }
        if (typeIds[i] != DuckDBLibrary.TYPE_VARCHAR) {
            throw wrongType(i, "JSON");
        }
        return DuckDBVectors.getBytes(data[i], row);
    }

    @Override
    public LocalDate getLocalDate(int i) {
        if (isNull(i)) {
            return null;
        }
        if (typeIds[i] != DuckDBLibrary.TYPE_DATE) {
            throw wrongType(i, "DATE");
        }
        // duckdb_date: days since the epoch
        return LocalDate.ofEpochDay(DuckDBVectors.ALL.get(ValueLayout.JAVA_INT, data[i] + ((long) row << 2)));
    }

    @Override
    public LocalDateTime getLocalDateTime(int i) {
        if (isNull(i)) {
            return null;
        }
        int type = typeIds[i];
        if (type != DuckDBLibrary.TYPE_TIMESTAMP && type != DuckDBLibrary.TYPE_TIMESTAMP_MS
                && type != DuckDBLibrary.TYPE_TIMESTAMP_S && type != DuckDBLibrary.TYPE_TIMESTAMP_NS) {
            throw wrongType(i, "TIMESTAMP");
        }
        // Every precision is an int64 since the epoch, UTC
        long v = DuckDBVectors.ALL.get(ValueLayout.JAVA_LONG, data[i] + ((long) row << 3));
        switch (type) {
        case DuckDBLibrary.TYPE_TIMESTAMP:
            return LocalDateTime.ofEpochSecond(Math.floorDiv(v, 1_000_000L),
                    (int) Math.floorMod(v, 1_000_000L) * 1000, ZoneOffset.UTC);
        case DuckDBLibrary.TYPE_TIMESTAMP_MS:
            return LocalDateTime.ofEpochSecond(Math.floorDiv(v, 1000L),
                    (int) Math.floorMod(v, 1000L) * 1_000_000, ZoneOffset.UTC);
        case DuckDBLibrary.TYPE_TIMESTAMP_S:
            return LocalDateTime.ofEpochSecond(v, 0, ZoneOffset.UTC);
        default:
            return LocalDateTime.ofEpochSecond(Math.floorDiv(v, 1_000_000_000L),
                    (int) Math.floorMod(v, 1_000_000_000L), ZoneOffset.UTC);
        }
    }

    @Override
    public Instant getInstant(int i) {
        if (isNull(i)) {
            return null;
        }
        if (typeIds[i] != DuckDBLibrary.TYPE_TIMESTAMP_TZ) {
            throw wrongType(i, "TIMESTAMPTZ");
        }
        // Microseconds since the epoch, UTC
        long v = DuckDBVectors.ALL.get(ValueLayout.JAVA_LONG, data[i] + ((long) row << 3));
        return Instant.ofEpochSecond(Math.floorDiv(v, 1_000_000L), Math.floorMod(v, 1_000_000L) * 1000);
    }

    @Override
    public UUID getUUID(int i) {
        if (isNull(i)) {
            return null;
        }
        if (typeIds[i] != DuckDBLibrary.TYPE_UUID) {
            throw wrongType(i, "UUID");
        }
        // A hugeint { lower, upper } with the top bit of upper flipped, so that it sorts as unsigned
        long lower = DuckDBVectors.ALL.get(ValueLayout.JAVA_LONG, data[i] + ((long) row << 4));
        long upper = DuckDBVectors.ALL.get(ValueLayout.JAVA_LONG, data[i] + ((long) row << 4) + 8);
        return new UUID(upper ^ Long.MIN_VALUE, lower);
    }

    @Override
    public HakunaGeometry getHakunaGeometry(int i) {
        if (isNull(i)) {
            return null;
        }
        if (typeIds[i] != DuckDBLibrary.TYPE_BLOB) {
            throw wrongType(i, "GEOMETRY");
        }
        HakunaGeometryDuckDB g = geometries[i];
        if (g == null) {
            geometries[i] = g = new HakunaGeometryDuckDB();
            inPlace[i] = new HakunaGeometryDuckDBInPlace(allocator);
        }
        long d = data[i];
        int length = DuckDBVectors.getStringLength(d, row);
        long address = DuckDBVectors.getStringAddress(d, row, length);
        return g.reset(address, length).isTransformableInPlace() ? inPlace[i].reset(address, length) : g;
    }

    @Override
    public Object[] getArray(int i) {
        throw new UnsupportedOperationException("LIST columns are not supported");
    }

    @Override
    public Object getObject(int i) {
        if (isNull(i)) {
            return null;
        }
        switch (typeIds[i]) {
        case DuckDBLibrary.TYPE_BOOLEAN:
            return getBoolean(i);
        case DuckDBLibrary.TYPE_TINYINT:
        case DuckDBLibrary.TYPE_SMALLINT:
        case DuckDBLibrary.TYPE_INTEGER:
        case DuckDBLibrary.TYPE_UTINYINT:
        case DuckDBLibrary.TYPE_USMALLINT:
            return getInt(i);
        case DuckDBLibrary.TYPE_BIGINT:
        case DuckDBLibrary.TYPE_UINTEGER:
            return getLong(i);
        case DuckDBLibrary.TYPE_FLOAT:
            return getFloat(i);
        case DuckDBLibrary.TYPE_DOUBLE:
        case DuckDBLibrary.TYPE_DECIMAL:
            return getDouble(i);
        case DuckDBLibrary.TYPE_VARCHAR:
            return getString(i);
        case DuckDBLibrary.TYPE_DATE:
            return getLocalDate(i);
        case DuckDBLibrary.TYPE_TIMESTAMP:
        case DuckDBLibrary.TYPE_TIMESTAMP_S:
        case DuckDBLibrary.TYPE_TIMESTAMP_MS:
        case DuckDBLibrary.TYPE_TIMESTAMP_NS:
            return getLocalDateTime(i);
        case DuckDBLibrary.TYPE_TIMESTAMP_TZ:
            return getInstant(i);
        case DuckDBLibrary.TYPE_UUID:
            return getUUID(i);
        case DuckDBLibrary.TYPE_BLOB:
            return DuckDBVectors.getBytes(data[i], row);
        default:
            throw new UnsupportedOperationException("Unsupported DuckDB type " + typeIds[i] + " in column " + i);
        }
    }

    private UnsupportedOperationException wrongType(int i, String asType) {
        return new UnsupportedOperationException("Column " + i + " of DuckDB type " + typeIds[i]
                + " can not be read as " + asType);
    }

}
