package fi.nls.hakunapi.flatgeobuf;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;

import fi.nls.hakunapi.core.geom.HakunaGeometry;
import fi.nls.hakunapi.core.util.LocalDateOutput;

/**
 * Writes FlatGeobuf: the magic bytes and the header, and features one at a time
 * as they arrive. The index, if any, is not written here, see
 * {@link PackedRTreeWriter}. See
 * https://github.com/flatgeobuf/flatgeobuf/tree/master/src/fbs and
 * https://flatbuffers.dev/internals/
 *
 * <p>The flatbuffers are built front to back, which the format allows as long
 * as every uoffset points forward: a table's vtable is written right before
 * it, its children (strings, vectors, sub-tables) right after it. So nothing is
 * built twice and nothing is moved, only offsets are patched. Scalars are
 * aligned relative to the start of the buffer they are in, which GDAL's
 * verifier checks.
 *
 * <p>A feature is built whole in {@link #buf} - its size prefix comes first -
 * and the buffer is written out between features once it holds
 * {@link #FLUSH_AT} bytes. A feature larger than the buffer grows it.
 *
 * <p>Geometries come in as ISO WKB from {@link HakunaGeometry#toWKB(byte[], int)}.
 * FlatGeobuf xy is an interleaved little-endian double array, the layout of a
 * little-endian XY WKB ring's points, so such a ring is copied with one
 * arraycopy. Z and M are separate arrays in FlatGeobuf, so they, and big-endian
 * WKB, take a per-coordinate path.
 *
 * <p>The start of every feature - its Feature table, and the Geometry table of
 * a one-part geometry right after it - is the same bytes for every feature of
 * a layer. {@link #start(FlatgeobufHeader)} builds them once with the table
 * code into a scratch encoder, and features copy them from there.
 *
 * <p>With bounds the encoder takes each feature's bbox from the xy it has
 * written, for the index. A feature without geometry (or only NaN coordinates)
 * gets the empty bbox: +inf minimums and -inf maximums.
 *
 * <p>Not thread-safe, one instance per response.
 */
public class FlatgeobufEncoder {

    // 'f' 'g' 'b' major version 3, 'f' 'g' 'b' patch version 1
    public static final byte[] MAGIC = { 'f', 'g', 'b', 3, 'f', 'g', 'b', 1 };

    private static final int BUF_LEN = 128 * 1024;
    private static final int FLUSH_AT = 64 * 1024;
    private static final int PROPS_LEN = 1024;
    private static final int WKB_LEN = 64 * 1024;

    private static final VarHandle SHORT_LE = MethodHandles.byteArrayViewVarHandle(short[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle INT_LE = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle INT_BE = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.BIG_ENDIAN);
    private static final VarHandle LONG_LE = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle LONG_BE = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.BIG_ENDIAN);
    private static final VarHandle FLOAT_LE = MethodHandles.byteArrayViewVarHandle(float[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle DOUBLE_LE = MethodHandles.byteArrayViewVarHandle(double[].class, ByteOrder.LITTLE_ENDIAN);

    private static final long NAN_BITS = Double.doubleToRawLongBits(Double.NaN);

    // Header vtable slots, 4 + 2 * field index
    private static final int HEADER_SLOTS = 13;
    private static final int HEADER_NAME = 4;
    private static final int HEADER_ENVELOPE = 6;
    private static final int HEADER_GEOMETRY_TYPE = 8;
    private static final int HEADER_HAS_Z = 10;
    private static final int HEADER_HAS_M = 12;
    private static final int HEADER_COLUMNS = 18;
    private static final int HEADER_FEATURES_COUNT = 20;
    private static final int HEADER_INDEX_NODE_SIZE = 22;
    private static final int HEADER_CRS = 24;
    private static final int HEADER_TITLE = 26;
    private static final int HEADER_DESCRIPTION = 28;

    // Column vtable slots
    private static final int COLUMN_SLOTS = 10;
    private static final int COLUMN_NAME = 4;
    private static final int COLUMN_TYPE = 6;
    private static final int COLUMN_NULLABLE = 18;
    private static final int COLUMN_UNIQUE = 20;
    private static final int COLUMN_PRIMARY_KEY = 22;

    // Crs vtable slots
    private static final int CRS_SLOTS = 6;
    private static final int CRS_ORG = 4;
    private static final int CRS_CODE = 6;
    private static final int CRS_CODE_STRING = 14;

    // Feature vtable slots
    private static final int FEATURE_SLOTS = 2;
    private static final int FEATURE_GEOMETRY = 4;
    private static final int FEATURE_PROPERTIES = 6;

    // Geometry vtable slots
    private static final int GEOMETRY_SLOTS = 8;
    private static final int GEOMETRY_ENDS = 4;
    private static final int GEOMETRY_XY = 6;
    private static final int GEOMETRY_Z = 8;
    private static final int GEOMETRY_M = 10;
    private static final int GEOMETRY_TYPE = 16;
    private static final int GEOMETRY_PARTS = 18;

    // vtable + table header + padding, fields come on top of this
    private static final int TABLE_OVERHEAD = 16;

    private final OutputStream out;
    private final boolean bounds;
    // Bytes written to out
    private long written;

    private byte[] buf = new byte[BUF_LEN];
    private int pos;
    // Start of the flatbuffer being built, scalars are aligned relative to it
    private int base;
    // The table being built
    private int vtable;
    private int table;

    private byte geometryType;
    private boolean hasZ;
    private boolean hasM;
    private byte[] columnTypes;

    // The feature being built
    private int sizePrefix;
    private int featureVtable;
    private int geometryField;
    private int propertiesField;
    private boolean hasGeometry;
    private double minX;
    private double minY;
    private double maxX;
    private double maxY;
    // The feature last ended, from its size prefix
    private long featureOffset;
    private int featureLength;
    // The properties vector of the feature being built, appended at endFeature
    private byte[] props = new byte[PROPS_LEN];
    private int propsPos;

    // What startFeature() and startGeometry() copy instead of building the tables, null until start()
    private FeatureStamp featureStamp;
    private GeometryStamp geometryStamp;
    private GeometryStamp geometryStampEnds;

    // The WKB being read and how its current (sub)geometry is laid out
    private byte[] wkb = new byte[WKB_LEN];
    private boolean le;
    private int wkbType;
    private boolean wkbZ;
    private boolean wkbM;
    private int stride;

    // The geometry table being built
    private int endsField;
    private int xyField;
    private int zField;
    private int mField;
    private int xyData;
    private int zData;
    private int mData;

    public FlatgeobufEncoder(OutputStream out) {
        this(out, false);
    }

    /**
     * @param bounds whether to compute each feature's bbox
     */
    public FlatgeobufEncoder(OutputStream out, boolean bounds) {
        this.out = out;
        this.bounds = bounds;
    }

    /**
     * Sets up the encoding of features of this header without writing it
     */
    public void start(FlatgeobufHeader header) {
        this.geometryType = header.geometryType();
        this.hasZ = header.hasZ();
        this.hasM = header.hasM();
        List<FlatgeobufColumn> columns = header.columns();
        this.columnTypes = new byte[columns.size()];
        for (int i = 0; i < columnTypes.length; i++) {
            columnTypes[i] = columns.get(i).type();
        }
        stamp();
    }

    /**
     * Builds the start of a feature, and of its Geometry table with and without
     * ends, with the table code past the end of what buf holds, then forgets them
     * there. Called before any feature, so the feature state it sets is reset by
     * the first startFeature().
     */
    private void stamp() {
        featureStamp = null;
        geometryStamp = null;
        geometryStampEnds = null;
        int p = pos;
        int b = base;
        startFeature();
        featureStamp = new FeatureStamp(Arrays.copyOfRange(buf, base, pos),
                featureVtable - base, geometryField - base, propertiesField - base);
        geometryStamp = stampGeometry(false);
        geometryStampEnds = stampGeometry(true);
        pos = p;
        base = b;
    }

    private GeometryStamp stampGeometry(boolean ends) {
        int start = pos;
        startGeometry(geometryField, ends, -1);
        GeometryStamp stamp = new GeometryStamp(Arrays.copyOfRange(buf, start, pos), (int) INT_LE.get(buf, geometryField),
                vtable - base, table - base, endsField - base, xyField - base, zField - base, mField - base);
        pos = start;
        return stamp;
    }

    public void writeHeader(FlatgeobufHeader header) {
        start(header);
        List<FlatgeobufColumn> columns = header.columns();

        // Strings and the columns vector ensure room for themselves
        ensure(MAGIC.length + 4 + 4 + TABLE_OVERHEAD + 2 * HEADER_SLOTS + 8 * 8);
        System.arraycopy(MAGIC, 0, buf, pos, MAGIC.length);
        pos += MAGIC.length;
        int prefix = pos;
        pos += 4;
        base = pos;
        int root = reserveOffset();

        startTable(HEADER_SLOTS);
        patchOffset(root, table);
        int name = header.name() == null ? 0 : offsetField(HEADER_NAME);
        int title = header.title() == null ? 0 : offsetField(HEADER_TITLE);
        int description = header.description() == null ? 0 : offsetField(HEADER_DESCRIPTION);
        int cols = columns.isEmpty() ? 0 : offsetField(HEADER_COLUMNS);
        int crs = header.crs() == null ? 0 : offsetField(HEADER_CRS);
        int envelope = header.envelope() == null ? 0 : offsetField(HEADER_ENVELOPE);
        if (header.featuresCount() > 0) {
            longField(HEADER_FEATURES_COUNT, header.featuresCount());
        }
        // Always written, the schema default is 16 and 0 means no index
        shortField(HEADER_INDEX_NODE_SIZE, (short) header.indexNodeSize());
        byteField(HEADER_GEOMETRY_TYPE, geometryType);
        if (hasZ) {
            byteField(HEADER_HAS_Z, (byte) 1);
        }
        if (hasM) {
            byteField(HEADER_HAS_M, (byte) 1);
        }
        endTable();

        writeTableString(name, header.name());
        writeTableString(title, header.title());
        writeTableString(description, header.description());
        if (cols != 0) {
            writeColumns(cols, columns);
        }
        if (crs != 0) {
            writeCrs(crs, header.crs());
        }
        if (envelope != 0) {
            double[] e = header.envelope();
            ensure(4 + 4 + 8 * e.length);
            int data = startDoubleVector(envelope, e.length);
            for (int i = 0; i < e.length; i++) {
                DOUBLE_LE.set(buf, data + 8 * i, e[i]);
            }
        }

        INT_LE.set(buf, prefix, pos - base);
    }

    public byte getColumnType(int column) {
        return columnTypes[column];
    }

    public void startFeature() {
        ensure(4 + 4 + TABLE_OVERHEAD + 2 * FEATURE_SLOTS + 8);
        sizePrefix = pos;
        pos += 4;
        base = pos;
        if (featureStamp != null) {
            byte[] b = featureStamp.bytes();
            System.arraycopy(b, 0, buf, base, b.length);
            pos = base + b.length;
            featureVtable = base + featureStamp.vtable();
            geometryField = base + featureStamp.geometry();
            propertiesField = base + featureStamp.properties();
        } else {
            int root = reserveOffset();
            startTable(FEATURE_SLOTS);
            patchOffset(root, table);
            featureVtable = vtable;
            geometryField = offsetField(FEATURE_GEOMETRY);
            propertiesField = offsetField(FEATURE_PROPERTIES);
            endTable();
        }
        hasGeometry = false;
        propsPos = 0;
        minX = Double.POSITIVE_INFINITY;
        minY = Double.POSITIVE_INFINITY;
        maxX = Double.NEGATIVE_INFINITY;
        maxY = Double.NEGATIVE_INFINITY;
    }

    /**
     * Writes the geometry as the header's geometry type. A Polygon, LineString or
     * Point in a layer of the corresponding Multi type is written as a one-part
     * Multi, any other mismatch is an error: a reader trusts the header's type.
     */
    public void writeGeometry(HakunaGeometry geometry) throws IllegalArgumentException {
        int len = geometry.getWKBLength();
        if (wkb.length < len) {
            wkb = new byte[Math.max(len, wkb.length * 2)];
        }
        geometry.toWKB(wkb, 0);
        hasGeometry = true;

        readWKBHeader(0);
        if (geometryType == GeometryType.Unknown) {
            writeAny(0, geometryField, true);
        } else if (wkbType == geometryType) {
            writeAny(0, geometryField, false);
        } else if (wkbType == GeometryType.Polygon && geometryType == GeometryType.MultiPolygon) {
            writePolygonAsMulti(geometryField);
        } else if (wkbType == GeometryType.LineString && geometryType == GeometryType.MultiLineString) {
            writeLineStringAsMulti(geometryField);
        } else if (wkbType == GeometryType.Point && geometryType == GeometryType.MultiPoint) {
            // A one-point MultiPoint has the same encoding
            writeAny(0, geometryField, false);
        } else {
            throw new IllegalArgumentException("Geometry type " + wkbType + " in a layer of geometry type " + geometryType);
        }
    }

    public void writeBoolean(int column, boolean value) {
        startProperty(column, ColumnType.Bool, 1);
        props[propsPos++] = (byte) (value ? 1 : 0);
    }

    public void writeInt(int column, int value) {
        startProperty(column, ColumnType.Int, 4);
        INT_LE.set(props, propsPos, value);
        propsPos += 4;
    }

    public void writeLong(int column, long value) {
        startProperty(column, ColumnType.Long, 8);
        LONG_LE.set(props, propsPos, value);
        propsPos += 8;
    }

    public void writeFloat(int column, float value) {
        startProperty(column, ColumnType.Float, 4);
        FLOAT_LE.set(props, propsPos, value);
        propsPos += 4;
    }

    public void writeDouble(int column, double value) {
        startProperty(column, ColumnType.Double, 8);
        DOUBLE_LE.set(props, propsPos, value);
        propsPos += 8;
    }

    public void writeString(int column, String value) {
        // At most 3 UTF-8 bytes per char, a surrogate pair is 4 bytes for 2 chars
        startProperty(column, ColumnType.String, 4 + 3 * value.length());
        int len = propsPos;
        propsPos = encodeUTF8(value, props, propsPos + 4);
        INT_LE.set(props, len, propsPos - len - 4);
    }

    /**
     * @param json UTF-8 JSON, stored like a String
     */
    public void writeJson(int column, byte[] json) {
        startProperty(column, ColumnType.Json, 4 + json.length);
        INT_LE.set(props, propsPos, json.length);
        System.arraycopy(json, 0, props, propsPos + 4, json.length);
        propsPos += 4 + json.length;
    }

    /**
     * ISO 8601 date, yyyy-MM-dd
     */
    public void writeDate(int column, int year, int month, int day) {
        startProperty(column, ColumnType.DateTime, 4 + LocalDateOutput.MAX_BYTE_LEN);
        int len = propsPos;
        propsPos = LocalDateOutput.outputLocalDate(year, month, day, props, propsPos + 4);
        INT_LE.set(props, len, propsPos - len - 4);
    }

    /**
     * ISO 8601 date and time, yyyy-MM-ddTHH:mm:ss[.fraction][Z]
     *
     * @param utc whether the value is an instant (Z) or a local date-time (no offset)
     */
    public void writeDateTime(int column, int year, int month, int day, int hour, int minute, int second, int nano, boolean utc) {
        // date + 'T' + time + 'Z'
        startProperty(column, ColumnType.DateTime, 4 + LocalDateOutput.MAX_BYTE_LEN + 1 + LocalDateOutput.MAX_BYTE_LEN_TIME + 1);
        int len = propsPos;
        int p = LocalDateOutput.outputLocalDate(year, month, day, props, propsPos + 4);
        props[p++] = 'T';
        p = LocalDateOutput.outputLocalTime(hour, minute, second, nano, props, p);
        if (utc) {
            props[p++] = 'Z';
        }
        propsPos = p;
        INT_LE.set(props, len, propsPos - len - 4);
    }

    public void endFeature() throws IOException {
        if (!hasGeometry) {
            SHORT_LE.set(buf, featureVtable + FEATURE_GEOMETRY, (short) 0);
        }
        if (propsPos == 0) {
            SHORT_LE.set(buf, featureVtable + FEATURE_PROPERTIES, (short) 0);
        } else {
            ensure(4 + 4 + propsPos);
            align(4);
            patchOffset(propertiesField, pos);
            INT_LE.set(buf, pos, propsPos);
            pos += 4;
            System.arraycopy(props, 0, buf, pos, propsPos);
            pos += propsPos;
        }
        INT_LE.set(buf, sizePrefix, pos - base);
        featureOffset = written + sizePrefix;
        featureLength = pos - sizePrefix;
        if (pos >= FLUSH_AT) {
            flush();
        }
    }

    /**
     * @return where the feature last ended starts in the output, at its size prefix
     */
    public long getFeatureOffset() {
        return featureOffset;
    }

    /**
     * @return the length of the feature last ended, with its size prefix
     */
    public int getFeatureLength() {
        return featureLength;
    }

    public double getMinX() {
        return minX;
    }

    public double getMinY() {
        return minY;
    }

    public double getMaxX() {
        return maxX;
    }

    public double getMaxY() {
        return maxY;
    }

    /**
     * Writes what is buffered to the OutputStream, call between features only
     */
    public void flush() throws IOException {
        if (pos > 0) {
            out.write(buf, 0, pos);
            written += pos;
            pos = 0;
        }
    }

    private void writeColumns(int field, List<FlatgeobufColumn> columns) {
        int n = columns.size();
        ensure(4 + 4 + 4 * n);
        align(4);
        patchOffset(field, pos);
        INT_LE.set(buf, pos, n);
        pos += 4;
        int slots = pos;
        pos += 4 * n;
        for (int i = 0; i < n; i++) {
            FlatgeobufColumn column = columns.get(i);
            ensure(TABLE_OVERHEAD + 2 * COLUMN_SLOTS + 16);
            startTable(COLUMN_SLOTS);
            patchOffset(slots + 4 * i, table);
            int name = offsetField(COLUMN_NAME);
            byteField(COLUMN_TYPE, column.type());
            if (!column.nullable()) {
                // Schema default is true
                byteField(COLUMN_NULLABLE, (byte) 0);
            }
            if (column.unique()) {
                byteField(COLUMN_UNIQUE, (byte) 1);
            }
            if (column.primaryKey()) {
                byteField(COLUMN_PRIMARY_KEY, (byte) 1);
            }
            endTable();
            writeTableString(name, column.name());
        }
    }

    private void writeCrs(int field, FlatgeobufCrs crs) {
        ensure(TABLE_OVERHEAD + 2 * CRS_SLOTS + 3 * 4);
        startTable(CRS_SLOTS);
        patchOffset(field, table);
        int org = crs.org() == null ? 0 : offsetField(CRS_ORG);
        int codeString = crs.codeString() == null ? 0 : offsetField(CRS_CODE_STRING);
        if (crs.code() != 0) {
            intField(CRS_CODE, crs.code());
        }
        endTable();
        writeTableString(org, crs.org());
        writeTableString(codeString, crs.codeString());
    }

    /**
     * Writes the (sub)geometry at p in wkb as a Geometry table
     *
     * @param ref position of the uoffset to point at the table
     * @param writeType whether the table says its type, needed when the header's
     *        type is Unknown and for the parts of a GeometryCollection
     * @return position in wkb right after the (sub)geometry
     */
    private int writeAny(int p, int ref, boolean writeType) {
        p = readWKBHeader(p);
        int type = writeType ? wkbType : -1;
        switch (wkbType) {
        case GeometryType.Point:
            return writePoint(p, ref, type);
        case GeometryType.LineString:
            return writeLineString(p, ref, type);
        case GeometryType.Polygon:
            return writePolygon(p, ref, type);
        case GeometryType.MultiPoint:
            return writeMultiPoint(p, ref, type);
        case GeometryType.MultiLineString:
            return writeMultiLineString(p, ref, type);
        case GeometryType.MultiPolygon:
            return writeMultiPolygon(p, ref, type);
        case GeometryType.GeometryCollection:
            return writeGeometryCollection(p, ref, type);
        default:
            throw new IllegalArgumentException("Unsupported WKB geometry type " + wkbType);
        }
    }

    private int writePoint(int p, int ref, int type) {
        startGeometry(ref, false, type);
        startCoordinates(1);
        copyPoints(p, 1, 0);
        return p + stride;
    }

    private int writeLineString(int p, int ref, int type) {
        final int n = readInt(p);
        p += 4;
        startGeometry(ref, false, type);
        startCoordinates(n);
        copyPoints(p, n, 0);
        return p + n * stride;
    }

    private int writePolygon(int p, int ref, int type) {
        final int numRings = readInt(p);
        p += 4;

        int total = 0;
        for (int i = 0, q = p; i < numRings; i++) {
            int n = readInt(q);
            total += n;
            q += 4 + n * stride;
        }

        // ends can be left out for a single ring
        startGeometry(ref, numRings > 1, type);
        if (numRings > 1) {
            startEnds(numRings);
            int end = 0;
            for (int i = 0, q = p; i < numRings; i++) {
                int n = readInt(q);
                end += n;
                INT_LE.set(buf, pos, end);
                pos += 4;
                q += 4 + n * stride;
            }
        }
        startCoordinates(total);
        int k = 0;
        for (int i = 0; i < numRings; i++) {
            int n = readInt(p);
            p += 4;
            copyPoints(p, n, k);
            k += n;
            p += n * stride;
        }
        return p;
    }

    private int writeMultiPoint(int p, int ref, int type) {
        final int n = readInt(p);
        p += 4;
        startGeometry(ref, false, type);
        startCoordinates(n);
        for (int i = 0; i < n; i++) {
            p = readWKBHeader(p);
            copyPoints(p, 1, i);
            p += stride;
        }
        return p;
    }

    private int writeMultiLineString(int p, int ref, int type) {
        final int numLines = readInt(p);
        p += 4;

        int total = 0;
        for (int i = 0, q = p; i < numLines; i++) {
            q = readWKBHeader(q);
            int n = readInt(q);
            total += n;
            q += 4 + n * stride;
        }

        // Unlike for a Polygon, GDAL requires ends for a MultiLineString of one part
        startGeometry(ref, true, type);
        startEnds(numLines);
        int end = 0;
        for (int i = 0, q = p; i < numLines; i++) {
            q = readWKBHeader(q);
            int n = readInt(q);
            end += n;
            INT_LE.set(buf, pos, end);
            pos += 4;
            q += 4 + n * stride;
        }
        startCoordinates(total);
        int k = 0;
        for (int i = 0; i < numLines; i++) {
            p = readWKBHeader(p);
            int n = readInt(p);
            p += 4;
            copyPoints(p, n, k);
            k += n;
            p += n * stride;
        }
        return p;
    }

    private void writeLineStringAsMulti(int ref) {
        int p = readWKBHeader(0);
        final int n = readInt(p);
        startGeometry(ref, true, -1);
        startEnds(1);
        INT_LE.set(buf, pos, n);
        pos += 4;
        startCoordinates(n);
        copyPoints(p + 4, n, 0);
    }

    private int writeMultiPolygon(int p, int ref, int type) {
        final int n = readInt(p);
        p += 4;
        int slots = startParts(ref, type, n);
        for (int i = 0; i < n; i++) {
            p = readWKBHeader(p);
            p = writePolygon(p, slots + 4 * i, -1);
        }
        return p;
    }

    private void writePolygonAsMulti(int ref) {
        int slots = startParts(ref, -1, 1);
        writePolygon(readWKBHeader(0), slots, -1);
    }

    private int writeGeometryCollection(int p, int ref, int type) {
        final int n = readInt(p);
        p += 4;
        int slots = startParts(ref, type, n);
        for (int i = 0; i < n; i++) {
            p = writeAny(p, slots + 4 * i, true);
        }
        return p;
    }

    /**
     * Geometry table of xy (+ z, m) and optionally ends, the vectors follow with
     * {@link #startEnds(int)} and {@link #startCoordinates(int)}
     */
    private void startGeometry(int ref, boolean ends, int type) {
        ensure(TABLE_OVERHEAD + 2 * GEOMETRY_SLOTS + 5 * 4);
        GeometryStamp stamp = ends ? geometryStampEnds : geometryStamp;
        // The stamp was built right after the Feature table, as the feature's geometry, without a type
        if (stamp != null && type < 0 && ref == geometryField && pos - base == featureStamp.bytes().length) {
            byte[] b = stamp.bytes();
            System.arraycopy(b, 0, buf, pos, b.length);
            pos += b.length;
            INT_LE.set(buf, ref, stamp.ref());
            vtable = base + stamp.vtable();
            table = base + stamp.table();
            endsField = ends ? base + stamp.ends() : 0;
            xyField = base + stamp.xy();
            zField = hasZ ? base + stamp.z() : 0;
            mField = hasM ? base + stamp.m() : 0;
            return;
        }
        startTable(GEOMETRY_SLOTS);
        patchOffset(ref, table);
        endsField = ends ? offsetField(GEOMETRY_ENDS) : 0;
        xyField = offsetField(GEOMETRY_XY);
        zField = hasZ ? offsetField(GEOMETRY_Z) : 0;
        mField = hasM ? offsetField(GEOMETRY_M) : 0;
        if (type >= 0) {
            byteField(GEOMETRY_TYPE, (byte) type);
        }
        endTable();
    }

    /**
     * Geometry table of parts and the parts vector
     *
     * @return position of the first part's uoffset
     */
    private int startParts(int ref, int type, int n) {
        ensure(TABLE_OVERHEAD + 2 * GEOMETRY_SLOTS + 2 * 4 + 4 + 4 + 4 * n);
        startTable(GEOMETRY_SLOTS);
        patchOffset(ref, table);
        int parts = offsetField(GEOMETRY_PARTS);
        if (type >= 0) {
            byteField(GEOMETRY_TYPE, (byte) type);
        }
        endTable();
        align(4);
        patchOffset(parts, pos);
        INT_LE.set(buf, pos, n);
        pos += 4;
        int slots = pos;
        pos += 4 * n;
        return slots;
    }

    /**
     * Starts the ends vector of n uint elements, the caller writes them
     */
    private void startEnds(int n) {
        ensure(4 + 4 + 4 * n);
        align(4);
        patchOffset(endsField, pos);
        INT_LE.set(buf, pos, n);
        pos += 4;
    }

    /**
     * Reserves the xy (z, m) vectors of n points, filled with {@link #copyPoints(int, int, int)}
     */
    private void startCoordinates(int n) {
        ensure(3 * (4 + 8) + n * (16 + (hasZ ? 8 : 0) + (hasM ? 8 : 0)));
        xyData = startDoubleVector(xyField, 2 * n);
        if (hasZ) {
            zData = startDoubleVector(zField, n);
        }
        if (hasM) {
            mData = startDoubleVector(mField, n);
        }
    }

    private int startDoubleVector(int field, int n) {
        // The elements, not the length, are 8-byte aligned
        while (((pos - base) & 7) != 4) {
            buf[pos++] = 0;
        }
        patchOffset(field, pos);
        INT_LE.set(buf, pos, n);
        pos += 4;
        int data = pos;
        pos += 8 * n;
        return data;
    }

    /**
     * Copies n points at src in wkb to the coordinate vectors, from point index k
     */
    private void copyPoints(int src, int n, int k) {
        if (le && stride == 16) {
            System.arraycopy(wkb, src, buf, xyData + 16 * k, 16 * n);
        } else {
            for (int i = 0, s = src, d = xyData + 16 * k; i < n; i++, s += stride, d += 16) {
                LONG_LE.set(buf, d, readLong(s));
                LONG_LE.set(buf, d + 8, readLong(s + 8));
            }
        }
        if (bounds) {
            expand(xyData + 16 * k, n);
        }
        if (hasZ) {
            copyOrdinate(src, n, zData + 8 * k, wkbZ ? 16 : -1);
        }
        if (hasM) {
            copyOrdinate(src, n, mData + 8 * k, wkbM ? (wkbZ ? 24 : 16) : -1);
        }
    }

    /**
     * Expands the feature's bbox by n points of xy at p in buf. A NaN fails
     * every comparison, so it is skipped.
     */
    private void expand(int p, int n) {
        double minX = this.minX;
        double minY = this.minY;
        double maxX = this.maxX;
        double maxY = this.maxY;
        for (int i = 0; i < n; i++, p += 16) {
            double x = (double) DOUBLE_LE.get(buf, p);
            double y = (double) DOUBLE_LE.get(buf, p + 8);
            if (x < minX) {
                minX = x;
            }
            if (x > maxX) {
                maxX = x;
            }
            if (y < minY) {
                minY = y;
            }
            if (y > maxY) {
                maxY = y;
            }
        }
        this.minX = minX;
        this.minY = minY;
        this.maxX = maxX;
        this.maxY = maxY;
    }

    /**
     * @param off offset of the ordinate in a WKB point, -1 if the WKB does not
     *        have it, then NaN is written
     */
    private void copyOrdinate(int src, int n, int dst, int off) {
        if (off < 0) {
            for (int i = 0; i < n; i++, dst += 8) {
                LONG_LE.set(buf, dst, NAN_BITS);
            }
            return;
        }
        for (int i = 0, s = src + off; i < n; i++, s += stride, dst += 8) {
            LONG_LE.set(buf, dst, readLong(s));
        }
    }

    /**
     * Reads the byte order and type of the WKB (sub)geometry at p
     *
     * @return position of its body
     */
    private int readWKBHeader(int p) {
        le = wkb[p] != 0;
        int type = readInt(p + 1);
        // ISO WKB: 1000 Z, 2000 M, 3000 ZM
        int dim = type / 1000;
        wkbType = type % 1000;
        wkbZ = dim == 1 || dim == 3;
        wkbM = dim == 2 || dim == 3;
        stride = 8 * (2 + (wkbZ ? 1 : 0) + (wkbM ? 1 : 0));
        return p + 5;
    }

    private int readInt(int p) {
        return le ? (int) INT_LE.get(wkb, p) : (int) INT_BE.get(wkb, p);
    }

    private long readLong(int p) {
        return le ? (long) LONG_LE.get(wkb, p) : (long) LONG_BE.get(wkb, p);
    }

    private void startProperty(int column, byte type, int maxLen) {
        if (columnTypes[column] != type) {
            throw new IllegalArgumentException("Column " + column + " is of type " + columnTypes[column] + ", not " + type);
        }
        if (propsPos + 2 + maxLen > props.length) {
            props = Arrays.copyOf(props, Math.max(props.length * 2, propsPos + 2 + maxLen));
        }
        SHORT_LE.set(props, propsPos, (short) column);
        propsPos += 2;
    }

    /**
     * Writes a vtable of the given number of slots and the start of its table.
     * The caller has ensured room for both and for the table's fields.
     */
    private void startTable(int slots) {
        align(2);
        vtable = pos;
        int vtableLen = 4 + 2 * slots;
        Arrays.fill(buf, pos, pos + vtableLen, (byte) 0);
        SHORT_LE.set(buf, pos, (short) vtableLen);
        pos += vtableLen;
        align(4);
        table = pos;
        // soffset from the table back to its vtable
        INT_LE.set(buf, pos, table - vtable);
        pos += 4;
    }

    private void endTable() {
        SHORT_LE.set(buf, vtable + 2, (short) (pos - table));
    }

    /**
     * @return position of the uoffset field, for {@link #patchOffset(int, int)}
     */
    private int offsetField(int slot) {
        align(4);
        SHORT_LE.set(buf, vtable + slot, (short) (pos - table));
        return reserveOffset();
    }

    private void byteField(int slot, byte value) {
        SHORT_LE.set(buf, vtable + slot, (short) (pos - table));
        buf[pos++] = value;
    }

    private void shortField(int slot, short value) {
        align(2);
        SHORT_LE.set(buf, vtable + slot, (short) (pos - table));
        SHORT_LE.set(buf, pos, value);
        pos += 2;
    }

    private void intField(int slot, int value) {
        align(4);
        SHORT_LE.set(buf, vtable + slot, (short) (pos - table));
        INT_LE.set(buf, pos, value);
        pos += 4;
    }

    private void longField(int slot, long value) {
        align(8);
        SHORT_LE.set(buf, vtable + slot, (short) (pos - table));
        LONG_LE.set(buf, pos, value);
        pos += 8;
    }

    private int reserveOffset() {
        int field = pos;
        // Zeroed so that a field left out (vtable slot 0) does not carry stale bytes
        INT_LE.set(buf, pos, 0);
        pos += 4;
        return field;
    }

    private void patchOffset(int field, int target) {
        INT_LE.set(buf, field, target - field);
    }

    /**
     * Writes s as the string the uoffset field points at, nothing if field is 0
     */
    private void writeTableString(int field, String s) {
        if (field == 0) {
            return;
        }
        // length + at most 3 bytes per char + null terminator + padding
        ensure(4 + 3 * s.length() + 1 + 3);
        align(4);
        patchOffset(field, pos);
        int len = pos;
        pos = encodeUTF8(s, buf, pos + 4);
        INT_LE.set(buf, len, pos - len - 4);
        buf[pos++] = 0;
    }

    private void align(int n) {
        while (((pos - base) & (n - 1)) != 0) {
            buf[pos++] = 0;
        }
    }

    private void ensure(int n) {
        if (pos + n > buf.length) {
            buf = Arrays.copyOf(buf, Math.max(buf.length * 2, pos + n));
        }
    }

    /**
     * The caller has ensured room for 3 bytes per char. An unpaired surrogate is
     * written as '?', like String.getBytes does.
     *
     * @return position after the last byte written
     */
    protected static int encodeUTF8(String s, byte[] b, int p) {
        final int n = s.length();
        int i = 0;
        for (; i < n; i++) {
            char c = s.charAt(i);
            if (c >= 0x80) {
                break;
            }
            b[p++] = (byte) c;
        }
        for (; i < n; i++) {
            char c = s.charAt(i);
            if (c < 0x80) {
                b[p++] = (byte) c;
            } else if (c < 0x800) {
                b[p++] = (byte) (0xC0 | (c >> 6));
                b[p++] = (byte) (0x80 | (c & 0x3F));
            } else if (!Character.isSurrogate(c)) {
                b[p++] = (byte) (0xE0 | (c >> 12));
                b[p++] = (byte) (0x80 | ((c >> 6) & 0x3F));
                b[p++] = (byte) (0x80 | (c & 0x3F));
            } else if (Character.isHighSurrogate(c) && i + 1 < n && Character.isLowSurrogate(s.charAt(i + 1))) {
                int cp = Character.toCodePoint(c, s.charAt(++i));
                b[p++] = (byte) (0xF0 | (cp >> 18));
                b[p++] = (byte) (0x80 | ((cp >> 12) & 0x3F));
                b[p++] = (byte) (0x80 | ((cp >> 6) & 0x3F));
                b[p++] = (byte) (0x80 | (cp & 0x3F));
            } else {
                b[p++] = '?';
            }
        }
        return p;
    }

    /**
     * The bytes of a Feature table from the start of its buffer, and its vtable
     * and field positions relative to that start
     */
    private record FeatureStamp(byte[] bytes, int vtable, int geometry, int properties) {}

    /**
     * The bytes of a Geometry table and its vtable written right after a
     * FeatureStamp, the uoffset to it from the feature's geometry field, and its
     * positions relative to the start of the buffer
     */
    private record GeometryStamp(byte[] bytes, int ref, int vtable, int table, int ends, int xy, int z, int m) {}

}
