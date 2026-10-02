package fi.nls.hakunapi.flatgeobuf;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.Test;
import org.locationtech.jts.io.WKTReader;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.FeatureWriter;
import fi.nls.hakunapi.core.ObjectArrayValueContainer;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.PaginationStrategyOffset;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.SingleFeatureWriter;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.geom.HakunaGeometryDimension;
import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.core.property.HakunaPropertyWriters;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyDate;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyInt;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyLong;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyString;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyTimestamptz;
import fi.nls.hakunapi.core.request.GetFeatureCollection;

public class FlatgeobufFeatureCollectionWriterTest {

    private static final SRIDCode SRID = new SRIDCode(3067, false, false, HakunaGeometryDimension.XY);

    private final OutputFormat format = OutputFormatFlatgeobufStream.INSTANCE;

    @Test
    public void testFeatureCollection() throws Exception {
        FeatureType ft = getFeatureType();
        GetFeatureCollection c = new GetFeatureCollection(ft);
        List<Object[]> rows = Arrays.asList(
                new Object[] { 1L, geom("POLYGON ((0 0, 10 0, 10 10, 0 0))"), "eka", 7, LocalDate.of(2024, 5, 6), Instant.parse("2024-05-06T07:08:09Z") },
                new Object[] { 2L, geom("POLYGON ((1 1, 2 1, 2 2, 1 1))"), null, null, null, null });

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (FeatureCollectionWriter w = format.getFeatureCollectionWriter()) {
            w.init(baos, SRID);
            w.startFeatureCollection(ft, "jarvi");
            for (Object[] row : rows) {
                write(w, c.getProperties(), ObjectArrayValueContainer.wrap(row));
                w.endFeature();
            }
            w.endFeatureCollection();
            w.end(false, Collections.emptyList(), rows.size());
        }

        FlatgeobufTestReader r = new FlatgeobufTestReader(baos.toByteArray());
        int h = r.header;
        assertEquals("jarvi", r.string(h, FlatgeobufTestReader.NAME));
        assertEquals("Järvet", r.string(h, FlatgeobufTestReader.TITLE));
        assertEquals(GeometryType.Polygon, r.u8(h, FlatgeobufTestReader.GEOMETRY_TYPE, 0));
        assertEquals(0, r.u8(h, FlatgeobufTestReader.HAS_Z, 0));
        assertEquals(0L, r.u64(h, FlatgeobufTestReader.FEATURES_COUNT, 0L));
        assertEquals(3067, r.i32(r.ref(h, FlatgeobufTestReader.CRS), FlatgeobufTestReader.CRS_CODE, 0));

        int cols = r.ref(h, FlatgeobufTestReader.COLUMNS);
        String[] names = new String[r.length(cols)];
        int[] types = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = r.string(r.table(cols, i), FlatgeobufTestReader.COLUMN_NAME);
            types[i] = r.u8(r.table(cols, i), FlatgeobufTestReader.COLUMN_TYPE, -1);
        }
        assertArrayEquals(new String[] { "id", "nimi", "lkm", "alkupvm", "muutettu" }, names);
        assertArrayEquals(new int[] { ColumnType.Long, ColumnType.String, ColumnType.Int, ColumnType.DateTime, ColumnType.DateTime }, types);
        assertEquals(1, r.u8(r.table(cols, 0), FlatgeobufTestReader.COLUMN_PRIMARY_KEY, 0));

        assertEquals(2, r.features.size());
        int f = r.feature(0);
        int g = r.ref(f, FlatgeobufTestReader.FEATURE_GEOMETRY);
        assertArrayEquals(new double[] { 0, 0, 10, 0, 10, 10, 0, 0 }, r.doubles(g, FlatgeobufTestReader.XY), 0.0);
        ByteBuffer props = properties(r, f);
        assertEquals(0, props.getShort());
        assertEquals(1L, props.getLong());
        assertEquals(1, props.getShort());
        assertEquals("eka", string(props));
        assertEquals(2, props.getShort());
        assertEquals(7, props.getInt());
        assertEquals(3, props.getShort());
        assertEquals("2024-05-06", string(props));
        assertEquals(4, props.getShort());
        assertEquals("2024-05-06T07:08:09Z", string(props));
        assertEquals(0, props.remaining());

        // Nulls are left out
        props = properties(r, r.feature(1));
        assertEquals(0, props.getShort());
        assertEquals(2L, props.getLong());
        assertEquals(0, props.remaining());
    }

    @Test
    public void testSingleFeature() throws Exception {
        FeatureType ft = getFeatureType();
        GetFeatureCollection c = new GetFeatureCollection(ft);
        Object[] row = { 5L, geom("POLYGON ((0 0, 10 0, 10 10, 0 0))"), "yksi", null, null, null };

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (SingleFeatureWriter w = format.getSingleFeatureWriter()) {
            w.init(baos, SRID);
            write(w, c.getProperties(), ObjectArrayValueContainer.wrap(row));
            w.endFeature();
            w.end(true, Collections.emptyList(), 1);
        }

        FlatgeobufTestReader r = new FlatgeobufTestReader(baos.toByteArray());
        assertEquals(1L, r.u64(r.header, FlatgeobufTestReader.FEATURES_COUNT, 0L));
        assertEquals(1, r.features.size());
        ByteBuffer props = properties(r, r.feature(0));
        assertEquals(0, props.getShort());
        assertEquals(5L, props.getLong());
        assertEquals(1, props.getShort());
        assertEquals("yksi", string(props));
    }

    @Test
    public void testIndexed() throws Exception {
        FeatureType ft = getFeatureType();
        GetFeatureCollection c = new GetFeatureCollection(ft);
        List<Object[]> rows = new ArrayList<>();
        double[] extent = { 0, 0, 0, 0 };
        for (int i = 0; i < 40; i++) {
            int x = (i * 37) % 100;
            int y = (i * 11) % 50;
            extent[2] = Math.max(extent[2], x + 2);
            extent[3] = Math.max(extent[3], y + 3);
            String wkt = "POLYGON ((" + x + " " + y + ", " + (x + 2) + " " + y + ", " + (x + 2) + " " + (y + 3) + ", " + x + " " + y + "))";
            rows.add(new Object[] { (long) i, geom(wkt), "n" + i, i, null, null });
        }
        // Without geometry
        rows.add(new Object[] { 40L, null, "tyhja", null, null, null });

        Path dir = Files.createTempDirectory("fgb");
        try {
            byte[] stream = writeCollection(format, ft, c, rows);
            byte[] file = writeCollection(indexed(dir), ft, c, rows);
            // The temp files are gone
            try (Stream<Path> files = Files.list(dir)) {
                assertEquals(0L, files.count());
            }

            FlatgeobufTestReader r = new FlatgeobufTestReader(file);
            int h = r.header;
            assertEquals(41L, r.u64(h, FlatgeobufTestReader.FEATURES_COUNT, 0L));
            assertEquals(16, r.u16(h, FlatgeobufTestReader.INDEX_NODE_SIZE, -1));
            assertArrayEquals(extent, r.doubles(h, FlatgeobufTestReader.ENVELOPE), 0.0);
            // 41 leaves, 3 nodes above them, the root
            assertEquals(45, r.numNodes);
            assertArrayEquals(new double[] { 0, 0, extent[2], extent[3], 1 }, r.node(0), 0.0);
            assertEquals(4, r.node(1)[4], 0.0);
            assertEquals(20, r.node(2)[4], 0.0);
            assertEquals(36, r.node(3)[4], 0.0);

            // The same features as streamed, in Hilbert order, the one without geometry last
            FlatgeobufTestReader s = new FlatgeobufTestReader(stream);
            List<Long> ids = new ArrayList<>();
            for (int i = 0; i < 41; i++) {
                double[] leaf = r.node(4 + i);
                assertEquals(r.features.get(i) - 4 - r.featuresStart, (long) leaf[4]);
                int f = r.feature(i);
                long id = properties(r, f).getLong(2);
                ids.add(id);
                // The Feature buffers, from their size prefixes
                int sf = s.features.get((int) id) - 4;
                int rf = r.features.get(i) - 4;
                int len = 4 + r.bb.getInt(rf);
                assertArrayEquals(Arrays.copyOfRange(stream, sf, sf + len), Arrays.copyOfRange(file, rf, rf + len));
                if (id == 40) {
                    double inf = Double.POSITIVE_INFINITY;
                    assertArrayEquals(new double[] { inf, inf, -inf, -inf }, Arrays.copyOf(leaf, 4), 0.0);
                } else {
                    double[] xy = r.doubles(r.ref(f, FlatgeobufTestReader.FEATURE_GEOMETRY), FlatgeobufTestReader.XY);
                    assertArrayEquals(new double[] { xy[0], xy[1], xy[2], xy[5] }, Arrays.copyOf(leaf, 4), 0.0);
                }
            }
            List<Long> expected = new ArrayList<>();
            for (long i = 0; i < 41; i++) {
                expected.add(i);
            }
            expected.sort(Comparator.comparingLong((Long i) -> {
                if (i == 40) {
                    return Integer.toUnsignedLong(PackedRTree.hilbert(0, 0)) - 1;
                }
                int x = (int) ((i * 37) % 100);
                int y = (int) ((i * 11) % 50);
                return Integer.toUnsignedLong(PackedRTree.hilbert(x, y, x + 2, y + 3, 0, 0, extent[2], extent[3]));
            }).reversed());
            assertEquals(expected, ids);
        } finally {
            Files.delete(dir);
        }
    }

    @Test
    public void testIndexedEmpty() throws Exception {
        FeatureType ft = getFeatureType();
        Path dir = Files.createTempDirectory("fgb");
        try {
            byte[] file = writeCollection(indexed(dir), ft, new GetFeatureCollection(ft), List.of());
            FlatgeobufTestReader r = new FlatgeobufTestReader(file);
            assertEquals(0L, r.u64(r.header, FlatgeobufTestReader.FEATURES_COUNT, 0L));
            assertEquals(0, r.u16(r.header, FlatgeobufTestReader.INDEX_NODE_SIZE, -1));
            assertEquals(0, r.field(r.header, FlatgeobufTestReader.ENVELOPE));
            assertEquals(0, r.features.size());
        } finally {
            Files.delete(dir);
        }
    }

    @Test
    public void testIndexedSingleFeature() throws Exception {
        FeatureType ft = getFeatureType();
        GetFeatureCollection c = new GetFeatureCollection(ft);
        Object[] row = { 5L, geom("POLYGON ((0 0, 10 0, 10 10, 0 0))"), "yksi", null, null, null };
        Path dir = Files.createTempDirectory("fgb");
        try {
            OutputFormat indexed = indexed(dir);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (SingleFeatureWriter w = indexed.getSingleFeatureWriter()) {
                w.init(baos, SRID);
                write(w, c.getProperties(), ObjectArrayValueContainer.wrap(row));
                w.endFeature();
                w.end(true, Collections.emptyList(), 1);
            }
            // As a collection of one
            byte[] file = baos.toByteArray();
            assertArrayEquals(writeCollection(indexed, ft, c, List.<Object[]> of(row)), file);

            FlatgeobufTestReader r = new FlatgeobufTestReader(file);
            assertEquals(1L, r.u64(r.header, FlatgeobufTestReader.FEATURES_COUNT, 0L));
            assertEquals(2, r.numNodes);
            assertArrayEquals(new double[] { 0, 0, 10, 10, 1 }, r.node(0), 0.0);
            assertArrayEquals(new double[] { 0, 0, 10, 10, 0 }, r.node(1), 0.0);
            assertEquals(1, r.features.size());

            // Without geometry
            row = new Object[] { 5L, null, "yksi", null, null, null };
            baos = new ByteArrayOutputStream();
            try (SingleFeatureWriter w = indexed.getSingleFeatureWriter()) {
                w.init(baos, SRID);
                write(w, c.getProperties(), ObjectArrayValueContainer.wrap(row));
                w.endFeature();
            }
            r = new FlatgeobufTestReader(baos.toByteArray());
            assertEquals(0, r.field(r.header, FlatgeobufTestReader.ENVELOPE));
            assertEquals(1, r.features.size());
        } finally {
            Files.delete(dir);
        }
    }

    @Test
    public void testGetColumn() throws Exception {
        FlatgeobufFeatureCollectionWriter w = new FlatgeobufFeatureCollectionWriter();
        String a = "a";
        String b = "b";
        String c = "c";
        w.columnNames = new String[] { "id", a, b, c };
        w.nextColumn = 1;
        // In order, two features
        assertEquals(1, w.getColumn(a));
        assertEquals(2, w.getColumn(b));
        assertEquals(3, w.getColumn(c));
        assertEquals(1, w.getColumn(a));
        // A null moves the expected column on too
        w.writeNullProperty(b);
        assertEquals(3, w.getColumn(c));
        // Out of order, by an equal String that is another instance, and not a column at all
        assertEquals(2, w.getColumn(new String("b")));
        assertEquals(3, w.getColumn(c));
        assertEquals(-1, w.getColumn("x"));
        assertEquals(-1, w.getColumn("id"));
        assertEquals(1, w.getColumn(a));
        // Nested values are not columns
        w.writeStartObject("o");
        assertEquals(-1, w.getColumn(b));
        w.writeCloseObject();
        assertEquals(2, w.getColumn(b));
    }

    @Test
    public void testFormats() throws Exception {
        OutputFormatFactoryFlatgeobuf factory = new OutputFormatFactoryFlatgeobuf();
        assertTrue(factory.canCreate(Map.of("type", "fgb-stream")));
        assertEquals("fgb-stream", factory.create(Map.of("type", "fgb-stream")).getId());
        // The indexed format needs a directory for its temp files
        assertFalse(factory.canCreate(Map.of("type", "fgb")));
        assertFalse(factory.canCreate(Map.of("type", "fgb", "dir", "/does/not/exist")));
        Path dir = Files.createTempDirectory("fgb");
        try {
            Map<String, String> params = Map.of("type", "fgb", "dir", dir.toString());
            assertTrue(factory.canCreate(params));
            assertEquals("fgb", factory.create(params).getId());
            assertFalse(factory.canCreate(Map.of("type", "gpkg", "dir", dir.toString())));
        } finally {
            Files.delete(dir);
        }
    }

    private static OutputFormat indexed(Path dir) {
        return new OutputFormatFactoryFlatgeobuf().create(Map.of("type", "fgb", "dir", dir.toString()));
    }

    private static byte[] writeCollection(OutputFormat format, FeatureType ft, GetFeatureCollection c, List<Object[]> rows) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (FeatureCollectionWriter w = format.getFeatureCollectionWriter()) {
            w.init(baos, SRID);
            w.startFeatureCollection(ft, "jarvi");
            for (Object[] row : rows) {
                write(w, c.getProperties(), ObjectArrayValueContainer.wrap(row));
                w.endFeature();
            }
            w.endFeatureCollection();
            w.end(false, Collections.emptyList(), rows.size());
        }
        return baos.toByteArray();
    }

    private static void write(FeatureWriter w, List<HakunaProperty> properties, ValueProvider vp) throws Exception {
        for (int i = 0; i < properties.size(); i++) {
            properties.get(i).write(vp, i, w);
        }
    }

    private static FeatureType getFeatureType() {
        return new SimpleFeatureType() {
            {
                setName("jarvi");
                setTitle("Järvet");
                setId(new HakunaPropertyLong("id", "t", "id", false, true,
                        HakunaPropertyWriters.getIdPropertyWriter(this, getName(), "id", HakunaPropertyType.LONG)));
                setGeom(new HakunaPropertyGeometry("geom", "t", "geom", true, HakunaGeometryType.POLYGON,
                        new int[] { 3067 }, 3067, 2, HakunaPropertyWriters.getGeometryPropertyWriter("geom", true)));
                setProperties(Arrays.asList(
                        new HakunaPropertyString("nimi", "t", "nimi", true, false,
                                HakunaPropertyWriters.getSimplePropertyWriter("nimi", HakunaPropertyType.STRING)),
                        new HakunaPropertyInt("lkm", "t", "lkm", true, false,
                                HakunaPropertyWriters.getSimplePropertyWriter("lkm", HakunaPropertyType.INT)),
                        new HakunaPropertyDate("alkupvm", "t", "alkupvm", true, false,
                                HakunaPropertyWriters.getSimplePropertyWriter("alkupvm", HakunaPropertyType.DATE)),
                        new HakunaPropertyTimestamptz("muutettu", "t", "muutettu", true, false,
                                HakunaPropertyWriters.getSimplePropertyWriter("muutettu", HakunaPropertyType.TIMESTAMPTZ))));
                setPaginationStrategy(PaginationStrategyOffset.INSTANCE);
                setStaticFilters(Arrays.asList());
            }

            @Override
            public FeatureProducer getFeatureProducer() {
                return null;
            }
        };
    }

    private static HakunaGeometryJTS geom(String wkt) throws Exception {
        return new HakunaGeometryJTS(new WKTReader().read(wkt));
    }

    private static ByteBuffer properties(FlatgeobufTestReader r, int feature) {
        int v = r.ref(feature, FlatgeobufTestReader.FEATURE_PROPERTIES);
        return ByteBuffer.wrap(r.bb.array(), v + 4, r.bb.getInt(v)).slice().order(ByteOrder.LITTLE_ENDIAN);
    }

    private static String string(ByteBuffer props) {
        byte[] b = new byte[props.getInt()];
        props.get(b);
        return new String(b, StandardCharsets.UTF_8);
    }

}
