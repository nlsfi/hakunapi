package fi.nls.hakunapi.flatgeobuf;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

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

    private final OutputFormat format = new OutputFormatFactoryFlatgeobuf().create(Collections.emptyMap());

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
