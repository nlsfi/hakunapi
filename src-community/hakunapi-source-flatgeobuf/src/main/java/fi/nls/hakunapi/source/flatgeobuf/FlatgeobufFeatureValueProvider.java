package fi.nls.hakunapi.source.flatgeobuf;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.locationtech.jts.geom.CoordinateSequenceFilter;

import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.geom.HakunaGeometry;
import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;
import fi.nls.hakunapi.core.projection.JTSTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.util.PackedLocalDate;
import fi.nls.hakunapi.core.util.PackedLocalTime;
import fi.nls.hakunapi.source.flatgeobuf.geometry.HakunaGeometryFgbBase;
import fi.nls.hakunapi.source.flatgeobuf.geometry.HakunaMultiPolygonGeometryFgb;
import fi.nls.hakunapi.source.flatgeobuf.geometry.HakunaPolygonGeometryFgb;

public class FlatgeobufFeatureValueProvider implements ValueProvider {

    private static final ValueLayout.OfByte BYTE = ValueLayout.JAVA_BYTE;

    // Feature vtable slots, see feature.fbs
    private static final int FEATURE_GEOMETRY = 4;
    private static final int FEATURE_PROPERTIES = 6;

    private final HakunaGeometryFgbBase fg;
    private final byte[] propertyTypes;
    // Position of each property's value in seg, 0 when absent (null)
    private final long[] propertyOffsets;
    private final int targetSrid;
    private final CoordinateSequenceFilter transform;

    private MemorySegment seg;
    // Position of the Geometry table in seg, 0 when the feature has no geometry
    private long geometry;

    protected FlatgeobufFeatureValueProvider(byte geometryType, int srid, List<FlatgeobufColumn> columns, int targetSrid, ProjectionTransformer proj) {
        this.propertyTypes = new byte[columns.size()];
        for (int i = 0; i < columns.size(); i++) {
            propertyTypes[i] = columns.get(i).type();
        }
        this.fg = initHakunapiGeometry(geometryType, srid);
        this.propertyOffsets = new long[columns.size()];
        this.targetSrid = targetSrid;
        this.transform = proj.isNOP() ? null : new JTSTransformer(proj);
    }

    private static HakunaGeometryFgbBase initHakunapiGeometry(byte geometryType, int srid) {
        switch (geometryType) {
        case GeometryType.Polygon:
            return new HakunaPolygonGeometryFgb(srid);
        case GeometryType.MultiPolygon:
            return new HakunaMultiPolygonGeometryFgb(srid);
        default:
            throw new RuntimeException("Unknown geometry type: " + geometryType);
        }
    }

    /**
     * The index of property in a provider over columns: 0 is the geometry, column i
     * is 1 + i
     */
    public static int indexOf(List<FlatgeobufColumn> columns, HakunaProperty property) {
        if (property instanceof HakunaPropertyGeometry) {
            return 0;
        }
        String name = property.getColumn();
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).name().equals(name)) {
                return 1 + i;
            }
        }
        // Not reached: every property is built from a column of the header
        return 0;
    }

    /**
     * @param pos position of the Feature buffer in seg, after its size prefix
     */
    protected void setFeature(MemorySegment seg, long pos) {
        this.seg = seg;

        long feature = FlatBuffers.root(seg, pos);

        long p = FlatBuffers.field(seg, feature, FEATURE_GEOMETRY);
        geometry = p == 0 ? 0L : FlatBuffers.indirect(seg, p);
        fg.set(seg, geometry);

        Arrays.fill(propertyOffsets, 0L);
        p = FlatBuffers.field(seg, feature, FEATURE_PROPERTIES);
        if (p == 0) {
            return;
        }
        // [ubyte] vector of (ushort column index, value) pairs
        long properties = FlatBuffers.indirect(seg, p);
        long ptr = properties + 4;
        long end = ptr + Integer.toUnsignedLong(FlatBuffers.length(seg, properties));
        while (ptr < end) {
            int i = Short.toUnsignedInt(seg.get(FlatBuffers.SHORT, ptr));
            ptr += Short.BYTES;
            propertyOffsets[i] = ptr;
            ptr += byteLength(propertyTypes[i], seg, ptr);
        }
    }

    @Override
    public int size() {
        return 1 + propertyOffsets.length;
    }

    @Override
    public boolean isNull(int i) {
        return i == 0 ? geometry == 0 : propertyOffsets[i - 1] == 0;
    }

    @Override
    public Boolean getBoolean(int i) {
        return seg.get(BYTE, propertyOffsets[i - 1]) > 0;
    }

    @Override
    public Integer getInt(int i) {
        return seg.get(FlatBuffers.INT, propertyOffsets[i - 1]);
    }

    @Override
    public Long getLong(int i) {
        return seg.get(FlatBuffers.LONG, propertyOffsets[i - 1]);
    }

    @Override
    public Float getFloat(int i) {
        return seg.get(FlatBuffers.FLOAT, propertyOffsets[i - 1]);
    }

    @Override
    public Double getDouble(int i) {
        return seg.get(FlatBuffers.DOUBLE, propertyOffsets[i - 1]);
    }
    
    @Override
    public int getPrimitiveInt(int i) {
        return seg.get(FlatBuffers.INT, propertyOffsets[i - 1]);
    }
    
    @Override
    public int getPrimitiveLocalDateTimeDate(int i) {
        long off = propertyOffsets[i - 1];
        if (off == 0) {
            return 0;
        }
        return parseDate(seg, off + 4);
    }
    
    @Override
    public long getPrimitiveLocalDateTimeTime(int i) {
        long off = propertyOffsets[i - 1];
        if (off == 0) {
            return 0L;
        }
        int n = seg.get(FlatBuffers.INT, off);
        return parseTime(seg, n, off + 4);
    }

    @Override
    public String getString(int i) {
        long off = propertyOffsets[i - 1];
        if (off == 0) {
            return null;
        }
        return FlatBuffers.string(seg, off);
    }

    /**
     * @return the UTF-8 JSON of a Json column, stored like a String
     */
    @Override
    public byte[] getJSON(int i) {
        long off = propertyOffsets[i - 1];
        if (off == 0) {
            return null;
        }
        byte[] b = new byte[seg.get(FlatBuffers.INT, off)];
        MemorySegment.copy(seg, BYTE, off + 4, b, 0, b.length);
        return b;
    }

    @Override
    public Instant getInstant(int i) {
        return null;
    }

    @Override
    public LocalDateTime getLocalDateTime(int i) {
        long off = propertyOffsets[i - 1];
        if (off == 0) {
            return null;
        }
        int n = seg.get(FlatBuffers.INT, off);
        return parseLocalDateTime(seg, n, off + 4);
    }

    protected static LocalDateTime parseLocalDateTime(MemorySegment seg, int n, long off) {
        int date = parseDate(seg, off);
        long time = parseTime(seg, n, off);
        return LocalDateTime.of(PackedLocalDate.getYear(date), PackedLocalDate.getMonth(date), PackedLocalDate.getDay(date),
                PackedLocalTime.getHour(time), PackedLocalTime.getMins(time),
                PackedLocalTime.getSecs(time), PackedLocalTime.getNano(time));
    }

    /**
     * The date of the ISO 8601 value yyyy-MM-dd... at off, read as one long and
     * one short instead of byte by byte. The low nibble of an ASCII digit is its
     * value.
     */
    protected static int parseDate(MemorySegment seg, long off) {
        // yyyy-MM-
        long v = seg.get(FlatBuffers.LONG, off);
        // dd
        int d = seg.get(FlatBuffers.SHORT, off + 8);
        int yy = digit(v, 0) * 1000 + digit(v, 1) * 100 + digit(v, 2) * 10 + digit(v, 3);
        int mo = digit(v, 5) * 10 + digit(v, 6);
        int dd = digit(d, 0) * 10 + digit(d, 1);
        return PackedLocalDate.of(yy, mo, dd);
    }

    /**
     * @return the value of the ASCII digit in byte i of the little-endian v
     */
    private static int digit(long v, int i) {
        return (int) (v >>> (8 * i)) & 0xF;
    }

    /**
     * The time of the ISO 8601 value yyyy-MM-dd[THH:mm:ss[.fraction]][offset] of n
     * bytes at off. A date alone is midnight. An offset (Z, +hh:mm) is not applied,
     * the value is read as local, and fraction digits past nanoseconds are dropped.
     */
    protected static long parseTime(MemorySegment seg, int n, long off) {
        if (n < 19) {
            return PackedLocalTime.of(0, 0, 0, 0);
        }
        // HH:mm:ss
        long t = seg.get(FlatBuffers.LONG, off + 11);
        int hh = digit(t, 0) * 10 + digit(t, 1);
        int mi = digit(t, 3) * 10 + digit(t, 4);
        int ss = digit(t, 6) * 10 + digit(t, 7);
        int ns = 0;
        if (n > 19 && seg.get(BYTE, off + 19) == '.') {
            int digits = 0;
            for (int j = 20; j < n; j++) {
                int d = seg.get(BYTE, off + j) - '0';
                if (d < 0 || d > 9) {
                    break;
                }
                if (digits < 9) {
                    ns = ns * 10 + d;
                    digits++;
                }
            }
            // .5 is 500 000 000 ns
            for (; digits < 9; digits++) {
                ns *= 10;
            }
        }
        return PackedLocalTime.of(hh, mi, ss, ns);
    }

    @Override
    public LocalDate getLocalDate(int i) {
        return null;
    }

    @Override
    public HakunaGeometry getHakunaGeometry(int i) {
        if (i != 0) {
            throw new IllegalArgumentException();
        }
        if (geometry == 0) {
            return null;
        }
        if (transform != null) {
            org.locationtech.jts.geom.Geometry g = fg.toJTSGeometry();
            g.apply(transform);
            g.setSRID(targetSrid);
            return new HakunaGeometryJTS(g);
        }
        return fg;
    }

    /**
     * @return the geometry in storage CRS, the one filters are expressed in, or
     *         null if the feature has none. Valid until the next setFeature().
     */
    public HakunaGeometryFgbBase getStorageGeometry() {
        return geometry == 0 ? null : fg;
    }

    @Override
    public Object[] getArray(int i) {
        return null;
    }

    @Override
    public UUID getUUID(int i) {
        return null;
    }

    @Override
    public Object getObject(int i) {
        if (i == 0) {
            return getHakunaGeometry(0);
        }
        switch (propertyTypes[i - 1]) {
        case ColumnType.Bool:
            return getBoolean(i);
        case ColumnType.Int:
            return getInt(i);
        case ColumnType.Long:
            return getLong(i);
        case ColumnType.Float:
            return getFloat(i);
        case ColumnType.Double:
            return getDouble(i);
        case ColumnType.DateTime:
            return getLocalDateTime(i);
        case ColumnType.String:
        case ColumnType.Json:
            return getString(i);
        default:
            throw new IllegalArgumentException(propertyTypes[i - 1] + " not yet supported");
        }
    }
    
    private static int byteLength(final byte columnType, final MemorySegment seg, long pos) {
        switch (columnType) {
        case ColumnType.Bool:
            return 1;
        case ColumnType.Int:
        case ColumnType.Float:
            return 4;
        case ColumnType.Long:
        case ColumnType.Double:
            return 8;
        case ColumnType.DateTime:
        case ColumnType.String:
        case ColumnType.Json:
            return 4 + seg.get(FlatBuffers.INT, pos);
        default:
            throw new IllegalArgumentException(columnType + " not yet supported");
        }
    }

}
