package fi.nls.hakunapi.flatgeobuf;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.WKTReader;

import fi.nls.hakunapi.core.GeometryWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometry;
import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;

public class FlatgeobufEncoderTest {

    private static final List<FlatgeobufColumn> COLUMNS = Arrays.asList(
            new FlatgeobufColumn("id", ColumnType.Long, false, true, true),
            new FlatgeobufColumn("b", ColumnType.Bool, true, false, false),
            new FlatgeobufColumn("i", ColumnType.Int, true, false, false),
            new FlatgeobufColumn("f", ColumnType.Float, true, false, false),
            new FlatgeobufColumn("d", ColumnType.Double, true, false, false),
            new FlatgeobufColumn("s", ColumnType.String, true, false, false),
            new FlatgeobufColumn("t", ColumnType.DateTime, true, false, false));

    @Test
    public void testHeader() throws Exception {
        FlatgeobufHeader h = new FlatgeobufHeader("layer", "Title", "Kuvaus äö", GeometryType.Polygon, true, false,
                COLUMNS, 0L, new FlatgeobufCrs("EPSG", 3067, null));
        FlatgeobufTestReader r = new FlatgeobufTestReader(encode(h, e -> {}));
        int t = r.header;

        assertEquals("layer", r.string(t, FlatgeobufTestReader.NAME));
        assertEquals("Title", r.string(t, FlatgeobufTestReader.TITLE));
        assertEquals("Kuvaus äö", r.string(t, FlatgeobufTestReader.DESCRIPTION));
        assertEquals(0, r.field(t, FlatgeobufTestReader.ENVELOPE));
        assertEquals(GeometryType.Polygon, r.u8(t, FlatgeobufTestReader.GEOMETRY_TYPE, -1));
        assertEquals(1, r.u8(t, FlatgeobufTestReader.HAS_Z, 0));
        assertEquals(0, r.u8(t, FlatgeobufTestReader.HAS_M, 0));
        assertEquals(0L, r.u64(t, FlatgeobufTestReader.FEATURES_COUNT, 0L));
        // The schema default is 16, 0 must be there explicitly
        assertTrue(r.field(t, FlatgeobufTestReader.INDEX_NODE_SIZE) != 0);
        assertEquals(0, r.u16(t, FlatgeobufTestReader.INDEX_NODE_SIZE, 16));

        int cols = r.ref(t, FlatgeobufTestReader.COLUMNS);
        assertEquals(COLUMNS.size(), r.length(cols));
        for (int i = 0; i < COLUMNS.size(); i++) {
            FlatgeobufColumn expected = COLUMNS.get(i);
            int c = r.table(cols, i);
            assertEquals(expected.name(), r.string(c, FlatgeobufTestReader.COLUMN_NAME));
            assertEquals(expected.type(), r.u8(c, FlatgeobufTestReader.COLUMN_TYPE, 0));
            assertEquals(expected.nullable() ? 1 : 0, r.u8(c, FlatgeobufTestReader.COLUMN_NULLABLE, 1));
            assertEquals(expected.unique() ? 1 : 0, r.u8(c, FlatgeobufTestReader.COLUMN_UNIQUE, 0));
            assertEquals(expected.primaryKey() ? 1 : 0, r.u8(c, FlatgeobufTestReader.COLUMN_PRIMARY_KEY, 0));
        }

        int crs = r.ref(t, FlatgeobufTestReader.CRS);
        assertEquals("EPSG", r.string(crs, FlatgeobufTestReader.CRS_ORG));
        assertEquals(3067, r.i32(crs, FlatgeobufTestReader.CRS_CODE, 0));
        assertNull(r.string(crs, FlatgeobufTestReader.CRS_CODE_STRING));

        assertEquals(0, r.features.size());
    }

    @Test
    public void testHeaderCountAndCodeString() throws Exception {
        FlatgeobufHeader h = new FlatgeobufHeader(null, null, null, GeometryType.Unknown, false, false,
                List.of(), 1L, new FlatgeobufCrs("OGC", 0, "CRS84"));
        FlatgeobufTestReader r = new FlatgeobufTestReader(encode(h, e -> {}));
        int t = r.header;
        assertNull(r.string(t, FlatgeobufTestReader.NAME));
        assertEquals(0, r.field(t, FlatgeobufTestReader.COLUMNS));
        assertEquals(1L, r.u64(t, FlatgeobufTestReader.FEATURES_COUNT, 0L));
        int crs = r.ref(t, FlatgeobufTestReader.CRS);
        assertEquals("OGC", r.string(crs, FlatgeobufTestReader.CRS_ORG));
        assertEquals(0, r.field(crs, FlatgeobufTestReader.CRS_CODE));
        assertEquals("CRS84", r.string(crs, FlatgeobufTestReader.CRS_CODE_STRING));
    }

    @Test
    public void testJson() throws Exception {
        byte[] json = "{\"a\":[1,2],\"b\":\"ä\"}".getBytes(StandardCharsets.UTF_8);
        List<FlatgeobufColumn> columns = List.of(
                new FlatgeobufColumn("j", ColumnType.Json, true, false, false),
                new FlatgeobufColumn("i", ColumnType.Int, true, false, false));
        FlatgeobufHeader h = new FlatgeobufHeader(null, null, null, GeometryType.Polygon, false, false, columns, 0L, null);
        FlatgeobufTestReader r = new FlatgeobufTestReader(encode(h, e -> {
            e.startFeature();
            e.writeJson(0, json);
            e.writeInt(1, 42);
            e.endFeature();
        }));
        assertEquals(ColumnType.Json, r.u8(r.table(r.ref(r.header, FlatgeobufTestReader.COLUMNS), 0), FlatgeobufTestReader.COLUMN_TYPE, -1));
        ByteBuffer props = properties(r, r.feature(0));
        assertEquals(0, props.getShort());
        assertArrayEquals(json, bytes(props));
        assertEquals(1, props.getShort());
        assertEquals(42, props.getInt());
        assertEquals(0, props.remaining());
        // Column 0 is Json, an Int does not go there
        assertThrows(IllegalArgumentException.class, () -> encode(h, e -> {
            e.startFeature();
            e.writeInt(0, 1);
        }));
    }

    @Test
    public void testHeaderIndex() throws Exception {
        FlatgeobufHeader h = new FlatgeobufHeader(null, null, null, GeometryType.Polygon, false, false, List.of(), 0L, null)
                .withIndex(7L, 16, new double[] { 1, 2, 3, 4 });
        byte[] header = encode(h, e -> {});
        // The reader expects the index, 7 leaves and the root
        FlatgeobufTestReader r = new FlatgeobufTestReader(Arrays.copyOf(header, header.length + 8 * 40));
        assertEquals(7L, r.u64(r.header, FlatgeobufTestReader.FEATURES_COUNT, 0L));
        assertTrue(r.field(r.header, FlatgeobufTestReader.INDEX_NODE_SIZE) != 0);
        assertEquals(16, r.u16(r.header, FlatgeobufTestReader.INDEX_NODE_SIZE, 0));
        assertArrayEquals(new double[] { 1, 2, 3, 4 }, r.doubles(r.header, FlatgeobufTestReader.ENVELOPE), 0.0);
    }

    @Test
    public void testBounds() throws Exception {
        assertBounds(GeometryType.Polygon, false, "POLYGON ((0 0, 10 0, 10 10, 0 0), (1 1, 2 1, 2 2, 1 1))", 0, 0, 10, 10);
        assertBounds(GeometryType.MultiPolygon, false, "MULTIPOLYGON (((0 5, 10 5, 10 10, 0 5)), ((-20 20, 30 20, 30 30, -20 20)))", -20, 5, 30, 30);
        assertBounds(GeometryType.MultiPolygon, true, "MULTIPOLYGON Z (((0 0 1, 10 0 2, 10 10 3, 0 0 1)), ((20 -2 5, 30 20 6, 30 30 7, 20 -2 5)))", 0, -2, 30, 30);
        assertBounds(GeometryType.MultiLineString, false, "MULTILINESTRING ((0 0, 1 1), (5 -5, 6 6))", 0, -5, 6, 6);
        assertBounds(GeometryType.Point, false, "POINT (3 4)", 3, 4, 3, 4);
        assertBounds(GeometryType.MultiPoint, false, "MULTIPOINT ((3 4), (-1 9))", -1, 4, 3, 9);
        assertBounds(GeometryType.Unknown, false, "GEOMETRYCOLLECTION (POINT (3 4), LINESTRING (-1 0, 2 9))", -1, 0, 3, 9);
        // From big-endian WKB too
        HakunaGeometry be = toBigEndian(geom("POLYGON ((0 0, 10 0, 10 10, 0 0))"));
        assertBounds(GeometryType.Polygon, false, be, 0, 0, 10, 10);
    }

    @Test
    public void testFeatureOffsets() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        FlatgeobufEncoder e = new FlatgeobufEncoder(baos, true);
        e.start(new FlatgeobufHeader(null, null, null, GeometryType.Polygon, false, false, List.of(), 0L, null));
        long expected = 0;
        for (int i = 0; i < 3000; i++) {
            e.startFeature();
            if (i % 10 != 0) {
                e.writeGeometry(geom("POLYGON ((0 0, " + i + " 0, 10 10, 0 0))"));
            }
            e.endFeature();
            assertEquals(expected, e.getFeatureOffset());
            expected += e.getFeatureLength();
            if (i % 10 == 0) {
                // Empty
                assertEquals(Double.POSITIVE_INFINITY, e.getMinX(), 0.0);
                assertEquals(Double.NEGATIVE_INFINITY, e.getMaxY(), 0.0);
            }
        }
        e.flush();
        // Only features, no header: start() writes nothing
        byte[] b = baos.toByteArray();
        assertEquals(expected, b.length);
        ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        int p = 0;
        int n = 0;
        while (p < b.length) {
            p += 4 + bb.getInt(p);
            n++;
        }
        assertEquals(3000, n);
    }

    @Test
    public void testPolygon() throws Exception {
        String wkt = "POLYGON ((0 0, 10 0, 10 10, 0 0), (1 1, 2 1, 2 2, 1 1))";
        FlatgeobufTestReader r = encodeGeometries(GeometryType.Polygon, false, false, geom(wkt));
        int g = r.ref(r.feature(0), FlatgeobufTestReader.FEATURE_GEOMETRY);
        assertArrayEquals(new int[] { 4, 8 }, r.ints(g, FlatgeobufTestReader.ENDS));
        assertArrayEquals(new double[] { 0, 0, 10, 0, 10, 10, 0, 0, 1, 1, 2, 1, 2, 2, 1, 1 },
                r.doubles(g, FlatgeobufTestReader.XY), 0.0);
        assertNull(r.doubles(g, FlatgeobufTestReader.Z));
        // The header says the type
        assertEquals(0, r.field(g, FlatgeobufTestReader.TYPE));

        // A single ring needs no ends
        r = encodeGeometries(GeometryType.Polygon, false, false, geom("POLYGON ((0 0, 10 0, 10 10, 0 0))"));
        g = r.ref(r.feature(0), FlatgeobufTestReader.FEATURE_GEOMETRY);
        assertNull(r.ints(g, FlatgeobufTestReader.ENDS));
        assertArrayEquals(new double[] { 0, 0, 10, 0, 10, 10, 0, 0 }, r.doubles(g, FlatgeobufTestReader.XY), 0.0);
    }

    @Test
    public void testBigEndianWKB() throws Exception {
        String wkt = "POLYGON ((0 0, 10 0, 10 10, 0 0), (1 1, 2 1, 2 2, 1 1))";
        byte[] le = encode(GeometryType.Polygon, false, false, geom(wkt));
        byte[] be = encode(GeometryType.Polygon, false, false, toBigEndian(geom(wkt)));
        assertArrayEquals(le, be);

        wkt = "MULTIPOLYGON Z (((0 0 1, 10 0 2, 10 10 3, 0 0 1)), ((20 20 5, 30 20 6, 30 30 7, 20 20 5)))";
        le = encode(GeometryType.MultiPolygon, true, false, geom(wkt));
        be = encode(GeometryType.MultiPolygon, true, false, toBigEndian(geom(wkt)));
        assertArrayEquals(le, be);
    }

    @Test
    public void testMultiPolygon() throws Exception {
        String wkt = "MULTIPOLYGON (((0 0, 10 0, 10 10, 0 0)), ((20 20, 30 20, 30 30, 20 20), (21 21, 22 21, 22 22, 21 21)))";
        FlatgeobufTestReader r = encodeGeometries(GeometryType.MultiPolygon, false, false, geom(wkt));
        int g = r.ref(r.feature(0), FlatgeobufTestReader.FEATURE_GEOMETRY);
        assertNull(r.doubles(g, FlatgeobufTestReader.XY));
        int parts = r.ref(g, FlatgeobufTestReader.PARTS);
        assertEquals(2, r.length(parts));
        int p0 = r.table(parts, 0);
        assertNull(r.ints(p0, FlatgeobufTestReader.ENDS));
        assertArrayEquals(new double[] { 0, 0, 10, 0, 10, 10, 0, 0 }, r.doubles(p0, FlatgeobufTestReader.XY), 0.0);
        int p1 = r.table(parts, 1);
        assertArrayEquals(new int[] { 4, 8 }, r.ints(p1, FlatgeobufTestReader.ENDS));
        assertArrayEquals(new double[] { 20, 20, 30, 20, 30, 30, 20, 20, 21, 21, 22, 21, 22, 22, 21, 21 },
                r.doubles(p1, FlatgeobufTestReader.XY), 0.0);
    }

    @Test
    public void testPolygonInMultiPolygonLayer() throws Exception {
        FlatgeobufTestReader r = encodeGeometries(GeometryType.MultiPolygon, false, false, geom("POLYGON ((0 0, 10 0, 10 10, 0 0))"));
        int g = r.ref(r.feature(0), FlatgeobufTestReader.FEATURE_GEOMETRY);
        int parts = r.ref(g, FlatgeobufTestReader.PARTS);
        assertEquals(1, r.length(parts));
        assertArrayEquals(new double[] { 0, 0, 10, 0, 10, 10, 0, 0 },
                r.doubles(r.table(parts, 0), FlatgeobufTestReader.XY), 0.0);

        // Same encoding as a one-part multi
        assertArrayEquals(
                encode(GeometryType.MultiLineString, false, false, geom("MULTILINESTRING ((0 0, 1 1, 2 0))")),
                encode(GeometryType.MultiLineString, false, false, geom("LINESTRING (0 0, 1 1, 2 0)")));
        r = encodeGeometries(GeometryType.MultiLineString, false, false, geom("LINESTRING (0 0, 1 1, 2 0)"));
        g = r.ref(r.feature(0), FlatgeobufTestReader.FEATURE_GEOMETRY);
        // GDAL requires ends for a MultiLineString even of one part
        assertArrayEquals(new int[] { 3 }, r.ints(g, FlatgeobufTestReader.ENDS));
        assertArrayEquals(
                encode(GeometryType.MultiPoint, false, false, geom("MULTIPOINT ((5 6))")),
                encode(GeometryType.MultiPoint, false, false, geom("POINT (5 6)")));
    }

    @Test
    public void testGeometryTypeMismatch() throws Exception {
        FlatgeobufEncoder e = new FlatgeobufEncoder(new ByteArrayOutputStream());
        e.writeHeader(new FlatgeobufHeader(null, null, null, GeometryType.Polygon, false, false, List.of(), 0L, null));
        e.startFeature();
        assertThrows(IllegalArgumentException.class, () -> e.writeGeometry(geom("POINT (1 2)")));
    }

    @Test
    public void testLinesAndPoints() throws Exception {
        FlatgeobufTestReader r = encodeGeometries(GeometryType.MultiLineString, false, false,
                geom("MULTILINESTRING ((0 0, 1 1), (2 2, 3 3, 4 4))"));
        int g = r.ref(r.feature(0), FlatgeobufTestReader.FEATURE_GEOMETRY);
        assertArrayEquals(new int[] { 2, 5 }, r.ints(g, FlatgeobufTestReader.ENDS));
        assertArrayEquals(new double[] { 0, 0, 1, 1, 2, 2, 3, 3, 4, 4 }, r.doubles(g, FlatgeobufTestReader.XY), 0.0);

        r = encodeGeometries(GeometryType.MultiPoint, false, false, geom("MULTIPOINT ((1 2), (3 4))"));
        g = r.ref(r.feature(0), FlatgeobufTestReader.FEATURE_GEOMETRY);
        assertNull(r.ints(g, FlatgeobufTestReader.ENDS));
        assertArrayEquals(new double[] { 1, 2, 3, 4 }, r.doubles(g, FlatgeobufTestReader.XY), 0.0);

        r = encodeGeometries(GeometryType.Point, false, false, geom("POINT (1 2)"));
        g = r.ref(r.feature(0), FlatgeobufTestReader.FEATURE_GEOMETRY);
        assertArrayEquals(new double[] { 1, 2 }, r.doubles(g, FlatgeobufTestReader.XY), 0.0);
    }

    @Test
    public void testZ() throws Exception {
        FlatgeobufTestReader r = encodeGeometries(GeometryType.LineString, true, false,
                geom("LINESTRING Z (0 0 5, 1 1 6, 2 0 7)"));
        int g = r.ref(r.feature(0), FlatgeobufTestReader.FEATURE_GEOMETRY);
        assertArrayEquals(new double[] { 0, 0, 1, 1, 2, 0 }, r.doubles(g, FlatgeobufTestReader.XY), 0.0);
        assertArrayEquals(new double[] { 5, 6, 7 }, r.doubles(g, FlatgeobufTestReader.Z), 0.0);

        // The header has no Z, the data's Z is dropped
        r = encodeGeometries(GeometryType.LineString, false, false, geom("LINESTRING Z (0 0 5, 1 1 6, 2 0 7)"));
        g = r.ref(r.feature(0), FlatgeobufTestReader.FEATURE_GEOMETRY);
        assertArrayEquals(new double[] { 0, 0, 1, 1, 2, 0 }, r.doubles(g, FlatgeobufTestReader.XY), 0.0);
        assertNull(r.doubles(g, FlatgeobufTestReader.Z));

        // The header has Z, the data does not
        r = encodeGeometries(GeometryType.Point, true, false, geom("POINT (1 2)"));
        g = r.ref(r.feature(0), FlatgeobufTestReader.FEATURE_GEOMETRY);
        assertArrayEquals(new double[] { 1, 2 }, r.doubles(g, FlatgeobufTestReader.XY), 0.0);
        assertArrayEquals(new double[] { Double.NaN }, r.doubles(g, FlatgeobufTestReader.Z), 0.0);
    }

    /**
     * Every feature starts from the same copied tables, see FlatgeobufEncoder: with and
     * without ends, with Z, and after a feature that left its geometry field out
     */
    @Test
    public void testStampedFeatures() throws Exception {
        FlatgeobufHeader h = new FlatgeobufHeader(null, null, null, GeometryType.Polygon, true, false, List.of(), 0L, null);
        FlatgeobufTestReader r = new FlatgeobufTestReader(encode(h, e -> {
            e.startFeature();
            e.writeGeometry(geom("POLYGON Z ((0 0 1, 10 0 2, 10 10 3, 0 0 1), (1 1 4, 2 1 4, 2 2 4, 1 1 4))"));
            e.endFeature();
            e.startFeature();
            e.endFeature();
            e.startFeature();
            e.writeGeometry(geom("POLYGON Z ((5 5 9, 6 5 9, 6 6 9, 5 5 9))"));
            e.endFeature();
        }));
        int g = r.ref(r.feature(0), FlatgeobufTestReader.FEATURE_GEOMETRY);
        assertArrayEquals(new int[] { 4, 8 }, r.ints(g, FlatgeobufTestReader.ENDS));
        assertArrayEquals(new double[] { 0, 0, 10, 0, 10, 10, 0, 0, 1, 1, 2, 1, 2, 2, 1, 1 },
                r.doubles(g, FlatgeobufTestReader.XY), 0.0);
        assertArrayEquals(new double[] { 1, 2, 3, 1, 4, 4, 4, 4 }, r.doubles(g, FlatgeobufTestReader.Z), 0.0);

        assertEquals(0, r.ref(r.feature(1), FlatgeobufTestReader.FEATURE_GEOMETRY));

        g = r.ref(r.feature(2), FlatgeobufTestReader.FEATURE_GEOMETRY);
        assertNull(r.ints(g, FlatgeobufTestReader.ENDS));
        assertArrayEquals(new double[] { 5, 5, 6, 5, 6, 6, 5, 5 }, r.doubles(g, FlatgeobufTestReader.XY), 0.0);
        assertArrayEquals(new double[] { 9, 9, 9, 9 }, r.doubles(g, FlatgeobufTestReader.Z), 0.0);
        assertEquals(0, r.field(g, FlatgeobufTestReader.TYPE));
    }

    @Test
    public void testUnknownAndGeometryCollection() throws Exception {
        FlatgeobufTestReader r = encodeGeometries(GeometryType.Unknown, false, false,
                geom("POINT (1 2)"),
                geom("GEOMETRYCOLLECTION (POINT (1 2), LINESTRING (0 0, 1 1), MULTIPOLYGON (((0 0, 1 0, 1 1, 0 0))))"));
        int g = r.ref(r.feature(0), FlatgeobufTestReader.FEATURE_GEOMETRY);
        assertEquals(GeometryType.Point, r.u8(g, FlatgeobufTestReader.TYPE, 0));

        g = r.ref(r.feature(1), FlatgeobufTestReader.FEATURE_GEOMETRY);
        assertEquals(GeometryType.GeometryCollection, r.u8(g, FlatgeobufTestReader.TYPE, 0));
        int parts = r.ref(g, FlatgeobufTestReader.PARTS);
        assertEquals(3, r.length(parts));
        int p = r.table(parts, 0);
        assertEquals(GeometryType.Point, r.u8(p, FlatgeobufTestReader.TYPE, 0));
        assertArrayEquals(new double[] { 1, 2 }, r.doubles(p, FlatgeobufTestReader.XY), 0.0);
        p = r.table(parts, 1);
        assertEquals(GeometryType.LineString, r.u8(p, FlatgeobufTestReader.TYPE, 0));
        assertArrayEquals(new double[] { 0, 0, 1, 1 }, r.doubles(p, FlatgeobufTestReader.XY), 0.0);
        p = r.table(parts, 2);
        assertEquals(GeometryType.MultiPolygon, r.u8(p, FlatgeobufTestReader.TYPE, 0));
        int polygons = r.ref(p, FlatgeobufTestReader.PARTS);
        assertArrayEquals(new double[] { 0, 0, 1, 0, 1, 1, 0, 0 },
                r.doubles(r.table(polygons, 0), FlatgeobufTestReader.XY), 0.0);
    }

    @Test
    public void testProperties() throws Exception {
        String s = "aä€😀\uD800x";
        FlatgeobufHeader h = new FlatgeobufHeader(null, null, null, GeometryType.Point, false, false,
                COLUMNS, 0L, null);
        FlatgeobufTestReader r = new FlatgeobufTestReader(encode(h, e -> {
            e.startFeature();
            e.writeLong(0, 1L << 40);
            e.writeDouble(4, 1.5);
            e.writeBoolean(1, true);
            e.writeInt(2, -7);
            e.writeFloat(3, 0.25f);
            e.writeString(5, s);
            e.writeDateTime(6, 2024, 2, 29, 23, 59, 1, 500_000_000, true);
            e.endFeature();

            // Nulls are left out, no geometry, no properties
            e.startFeature();
            e.endFeature();

            e.startFeature();
            e.writeDate(6, 2024, 1, 2);
            e.endFeature();

            e.startFeature();
            e.writeDateTime(6, 2024, 1, 2, 3, 4, 5, 0, false);
            e.endFeature();
        }));
        assertEquals(4, r.features.size());

        int f = r.feature(0);
        assertEquals(0, r.field(f, FlatgeobufTestReader.FEATURE_GEOMETRY));
        ByteBuffer props = properties(r, f);
        assertEquals(0, props.getShort());
        assertEquals(1L << 40, props.getLong());
        assertEquals(4, props.getShort());
        assertEquals(1.5, props.getDouble(), 0.0);
        assertEquals(1, props.getShort());
        assertEquals(1, props.get());
        assertEquals(2, props.getShort());
        assertEquals(-7, props.getInt());
        assertEquals(3, props.getShort());
        assertEquals(0.25f, props.getFloat(), 0.0f);
        assertEquals(5, props.getShort());
        // An unpaired surrogate becomes '?' like with getBytes
        assertArrayEquals(s.getBytes(StandardCharsets.UTF_8), bytes(props));
        assertEquals(6, props.getShort());
        assertEquals("2024-02-29T23:59:01.500000000Z", new String(bytes(props), StandardCharsets.UTF_8));
        assertEquals(0, props.remaining());

        f = r.feature(1);
        assertEquals(0, r.field(f, FlatgeobufTestReader.FEATURE_GEOMETRY));
        assertEquals(0, r.field(f, FlatgeobufTestReader.FEATURE_PROPERTIES));

        props = properties(r, r.feature(2));
        assertEquals(6, props.getShort());
        assertEquals("2024-01-02", new String(bytes(props), StandardCharsets.UTF_8));

        props = properties(r, r.feature(3));
        assertEquals(6, props.getShort());
        assertEquals("2024-01-02T03:04:05", new String(bytes(props), StandardCharsets.UTF_8));
    }

    @Test
    public void testPropertyTypeMismatch() throws Exception {
        FlatgeobufEncoder e = new FlatgeobufEncoder(new ByteArrayOutputStream());
        e.writeHeader(new FlatgeobufHeader(null, null, null, GeometryType.Point, false, false, COLUMNS, 0L, null));
        e.startFeature();
        assertThrows(IllegalArgumentException.class, () -> e.writeInt(0, 1));
    }

    @Test
    public void testManyAndLargeFeatures() throws Exception {
        // Larger than the buffer, and enough features for several flushes
        StringBuilder sb = new StringBuilder("POLYGON ((0 0");
        for (int i = 1; i < 20_000; i++) {
            sb.append(", ").append(i).append(' ').append(i % 7);
        }
        sb.append(", 0 0))");
        HakunaGeometry large = geom(sb.toString());
        HakunaGeometry small = geom("POLYGON ((0 0, 10 0, 10 10, 0 0))");

        FlatgeobufHeader h = new FlatgeobufHeader(null, null, null, GeometryType.Polygon, false, false,
                COLUMNS, 0L, null);
        int n = 5000;
        FlatgeobufTestReader r = new FlatgeobufTestReader(encode(h, e -> {
            for (int i = 0; i < n; i++) {
                e.startFeature();
                e.writeLong(0, i);
                e.writeGeometry(i == 1000 ? large : small);
                e.writeString(5, "feature " + i);
                e.endFeature();
            }
        }));
        assertEquals(n, r.features.size());
        for (int i = 0; i < n; i++) {
            int f = r.feature(i);
            ByteBuffer props = properties(r, f);
            assertEquals(0, props.getShort());
            assertEquals(i, props.getLong());
            assertEquals(5, props.getShort());
            assertEquals("feature " + i, new String(bytes(props), StandardCharsets.UTF_8));
            double[] xy = r.doubles(r.ref(f, FlatgeobufTestReader.FEATURE_GEOMETRY), FlatgeobufTestReader.XY);
            assertEquals(i == 1000 ? 2 * 20_001 : 8, xy.length);
        }
    }

    @Test
    public void testEncodeUTF8() throws Exception {
        String[] strings = { "", "abc", "äöå", "€uro", "😀", "a\uDC00b", "x\uD800" };
        for (String s : strings) {
            byte[] b = new byte[3 * s.length()];
            int n = FlatgeobufEncoder.encodeUTF8(s, b, 0);
            assertArrayEquals(s.getBytes(StandardCharsets.UTF_8), Arrays.copyOf(b, n));
        }
    }

    @FunctionalInterface
    private interface Body {
        void write(FlatgeobufEncoder e) throws Exception;
    }

    private static byte[] encode(FlatgeobufHeader header, Body body) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        FlatgeobufEncoder e = new FlatgeobufEncoder(baos);
        e.writeHeader(header);
        body.write(e);
        e.flush();
        return baos.toByteArray();
    }

    private static byte[] encode(byte geometryType, boolean hasZ, boolean hasM, HakunaGeometry... geometries) throws Exception {
        FlatgeobufHeader h = new FlatgeobufHeader(null, null, null, geometryType, hasZ, hasM, List.of(), 0L, null);
        return encode(h, e -> {
            for (HakunaGeometry g : geometries) {
                e.startFeature();
                e.writeGeometry(g);
                e.endFeature();
            }
        });
    }

    private static void assertBounds(byte geometryType, boolean hasZ, String wkt, double minX, double minY, double maxX, double maxY) throws Exception {
        assertBounds(geometryType, hasZ, geom(wkt), minX, minY, maxX, maxY);
    }

    private static void assertBounds(byte geometryType, boolean hasZ, HakunaGeometry g, double minX, double minY, double maxX, double maxY) throws Exception {
        FlatgeobufEncoder e = new FlatgeobufEncoder(new ByteArrayOutputStream(), true);
        e.start(new FlatgeobufHeader(null, null, null, geometryType, hasZ, false, List.of(), 0L, null));
        e.startFeature();
        e.writeGeometry(g);
        e.endFeature();
        assertArrayEquals(new double[] { minX, minY, maxX, maxY }, new double[] { e.getMinX(), e.getMinY(), e.getMaxX(), e.getMaxY() }, 0.0);
    }

    private static FlatgeobufTestReader encodeGeometries(byte geometryType, boolean hasZ, boolean hasM, HakunaGeometry... geometries) throws Exception {
        return new FlatgeobufTestReader(encode(geometryType, hasZ, hasM, geometries));
    }

    private static HakunaGeometry geom(String wkt) throws Exception {
        Geometry g = new WKTReader().read(wkt);
        return new HakunaGeometryJTS(g);
    }

    private static ByteBuffer properties(FlatgeobufTestReader r, int feature) {
        int v = r.ref(feature, FlatgeobufTestReader.FEATURE_PROPERTIES);
        int n = r.bb.getInt(v);
        return ByteBuffer.wrap(r.bb.array(), v + 4, n).slice().order(ByteOrder.LITTLE_ENDIAN);
    }

    private static byte[] bytes(ByteBuffer props) {
        byte[] b = new byte[props.getInt()];
        props.get(b);
        return b;
    }

    /**
     * The same geometry as big-endian ISO WKB, rewritten from the little-endian WKB
     */
    private static HakunaGeometry toBigEndian(HakunaGeometry g) {
        ByteBuffer src = ByteBuffer.wrap(g.toWKB()).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer dst = ByteBuffer.allocate(src.capacity()).order(ByteOrder.BIG_ENDIAN);
        swap(src, dst);
        byte[] wkb = dst.array();
        return new HakunaGeometry() {
            @Override
            public int getWKBLength() {
                return wkb.length;
            }

            @Override
            public void toWKB(byte[] buf, int off) {
                System.arraycopy(wkb, 0, buf, off, wkb.length);
            }

            @Override
            public byte[] toEWKB() {
                throw new UnsupportedOperationException();
            }

            @Override
            public Geometry toJTSGeometry() {
                throw new UnsupportedOperationException();
            }

            @Override
            public void write(GeometryWriter writer) throws Exception {
                throw new UnsupportedOperationException();
            }

            @Override
            public Envelope boundedBy() {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static void swap(ByteBuffer src, ByteBuffer dst) {
        src.get();
        dst.put((byte) 0);
        int type = src.getInt();
        dst.putInt(type);
        int dim = 2 + ((type / 1000) == 1 || (type / 1000) == 2 ? 1 : (type / 1000) == 3 ? 2 : 0);
        switch (type % 1000) {
        case 1:
            copyDoubles(src, dst, dim);
            break;
        case 2:
            copyPoints(src, dst, dim);
            break;
        case 3:
            int rings = src.getInt();
            dst.putInt(rings);
            for (int i = 0; i < rings; i++) {
                copyPoints(src, dst, dim);
            }
            break;
        default:
            int n = src.getInt();
            dst.putInt(n);
            for (int i = 0; i < n; i++) {
                swap(src, dst);
            }
        }
    }

    private static void copyPoints(ByteBuffer src, ByteBuffer dst, int dim) {
        int n = src.getInt();
        dst.putInt(n);
        copyDoubles(src, dst, n * dim);
    }

    private static void copyDoubles(ByteBuffer src, ByteBuffer dst, int n) {
        for (int i = 0; i < n; i++) {
            dst.putDouble(src.getDouble());
        }
    }

}
