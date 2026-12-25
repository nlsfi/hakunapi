package fi.nls.hakunapi.lohko;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.ServiceLoader;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import org.junit.Test;
import org.locationtech.jts.io.WKTReader;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.FeatureWriter;
import fi.nls.hakunapi.core.ObjectArrayValueContainer;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.OutputFormatFactorySpi;
import fi.nls.hakunapi.core.PaginationStrategyOffset;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.SingleFeatureWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometryDimension;
import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyArray;
import fi.nls.hakunapi.core.property.HakunaPropertyHidden;
import fi.nls.hakunapi.core.property.HakunaPropertyJSON;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.core.property.HakunaPropertyWriters;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyBoolean;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyDate;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyDouble;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyFloat;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyInt;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyLong;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyString;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyTimestamp;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyTimestamptz;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyUUID;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.geojson.hakuna.OutputFormatGeoJSON;

public class LohkoWriterTest {

    private static final SRIDCode TM35 = new SRIDCode(3067, false, false, HakunaGeometryDimension.XY);

    private final OutputFormat format = new OutputFormatFactoryLohko().create(Map.of("type", "lohko"));

    private static final List<HakunaPropertyType> TYPES = List.of(HakunaPropertyType.BOOLEAN, HakunaPropertyType.INT, HakunaPropertyType.LONG,
            HakunaPropertyType.FLOAT, HakunaPropertyType.DOUBLE, HakunaPropertyType.STRING, HakunaPropertyType.UUID, HakunaPropertyType.DATE,
            HakunaPropertyType.TIMESTAMP, HakunaPropertyType.TIMESTAMPTZ, HakunaPropertyType.JSON, HakunaPropertyType.ARRAY);

    // ---- the same as GeoJSON ----

    @Test
    public void everyGeometryIsTheSameAsInGeoJSON() throws Exception {
        List<Object[]> rows = new ArrayList<>();
        for (String wkt : List.of("POINT (24.9384 60.1699)", "LINESTRING (0 0, 1.5 -2.25, 1.5 -2.25, 1e6 7e6)",
                "POLYGON ((0 0, 10 0, 10 10, 0 0))", "POLYGON ((0 0, 9 0, 9 9, 0 0), (1 1, 2 1, 2 2, 1 1), (3 3, 4 3, 4 4, 3 3))",
                "MULTIPOINT ((1 2), (3 4))", "MULTILINESTRING ((0 0, 1 1), (5 5, 6 6, 7 8))",
                "MULTIPOLYGON (((0 0, 9 0, 9 9, 0 0), (1 1, 2 1, 2 2, 1 1)), ((-5 -5, -4 -5, -4 -4, -5 -5)))",
                // The first point again in the middle of a ring, and a ring of points that are the same when rounded
                "POLYGON ((0 0, 5 0, 0 0, 5 5, 0 0))", "POLYGON ((1 1, 1.00001 1, 1 1.00001, 1 1))",
                "LINESTRING EMPTY", "POLYGON EMPTY", "MULTIPOINT EMPTY", "MULTILINESTRING EMPTY", "MULTIPOLYGON EMPTY")) {
            rows.add(new Object[] { (long) rows.size(), geom(wkt) });
        }
        rows.add(new Object[] { 100L, null });
        rows.add(new Object[] { 101L, geom("POINT (-0.0004 -3)") });
        same(type(List.of()), rows, TM35);
        same(type(List.of()), rows, SRIDCode.CRS84);
        same(type(List.of()), rows, SRIDCode.WGS84); // latitude first
    }

    @Test
    public void emptyPointHasNoGeometry() throws Exception {
        LohkoTestReader r = read(write(type(List.of()), List.of(new Object[] { 1L, geom("POINT EMPTY") },
                new Object[] { 2L, geom("MULTIPOINT ((1 1), EMPTY, (2 2))") }, new Object[] { 3L, geom("POINT (7 8)") }), TM35));
        assertNull(r.features.get(0).get("geometry"));
        assertEquals("[[1.0, 1.0], [2.0, 2.0]]", ((Map<?, ?>) r.features.get(1).get("geometry")).get("coordinates").toString());
        assertEquals("[7.0, 8.0]", ((Map<?, ?>) r.features.get(2).get("geometry")).get("coordinates").toString());
    }

    @Test
    public void zAndMAreThereWhenTheCrsHasThem() throws Exception {
        List<Object[]> rows = List.<Object[]>of(new Object[] { 1L, geom("LINESTRING Z(1 2 3, 4 5 6.5)") },
                new Object[] { 2L, geom("POLYGON Z((0 0 1, 5 0 2, 5 5 3, 0 0 1))") });
        FeatureType ft = type(List.of());
        assertEquals("xy", same(ft, rows, TM35).head.get("axes"));
        assertEquals("xyz", same(ft, rows, TM35.withDimension(HakunaGeometryDimension.XYZ)).head.get("axes"));
        assertEquals("yxz", same(ft, rows, new SRIDCode(4979, true, true, HakunaGeometryDimension.XYZ)).head.get("axes"));
        List<Object[]> measured = List.<Object[]>of(new Object[] { 1L, geom("LINESTRING ZM(1 2 3 4, 4 5 6.5 -7)") });
        assertEquals("xyzm", same(ft, measured, TM35.withDimension(HakunaGeometryDimension.XYZM)).head.get("axes"));
    }

    @Test
    public void everyTypeIsTheSameAsInGeoJSON() throws Exception {
        UUID uuid = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");
        List<Object[]> rows = new ArrayList<>();
        rows.add(row(1, true, 7, (1L << 53) + 1, 1.1f, 0.1 + 0.2, "eka", uuid, LocalDate.of(2024, 5, 6), LocalDateTime.of(2024, 5, 6, 7, 8, 9),
                Instant.parse("2024-05-06T07:08:09.120Z"), json("{\"a\":[1,null,\"ä\"]}"), new Object[] { "x", null, "\"\n" }));
        rows.add(row(2, false, Integer.MIN_VALUE, Long.MIN_VALUE, -0.000004f, -123456789.123456789, "\"\\\u0001\t/ äö€ \uD83D\uDDFA", uuid,
                LocalDate.of(-5, 1, 1), LocalDateTime.of(1900, 1, 1, 0, 0), Instant.EPOCH, json("[]"), new Object[] {}));
        rows.add(row(3, null, null, null, null, null, null, null, null, null, null, null, null));
        rows.add(row(4, true, Integer.MAX_VALUE, Long.MAX_VALUE, 16777217f, 1e300, "", uuid, LocalDate.MAX, LocalDateTime.of(9999, 12, 31, 23, 59, 59, 1),
                Instant.parse("+12024-05-06T07:08:09Z"), json("null"), new Object[] { "\uD83D\uDDFA" }));
        rows.add(row(5, false, 0, 0L, -0f, -0.0, "null", uuid, LocalDate.of(2024, 5, 6), LocalDateTime.of(2024, 5, 6, 0, 0), Instant.EPOCH,
                json("5"), new Object[] { "a" }));
        LohkoTestReader r = same(type(TYPES), rows, TM35);
        assertEquals("[bool, i32, i64, f64, f64, text, text, text, text, text, json, json]",
                columns(r).stream().map(c -> c.get("type")).toList().toString());
        // Each alone null in turn, so that a null is where it belongs
        rows.clear();
        for (int i = 0; i < 300; i++) {
            Object[] row = row(i, i % 2 == 0, i, (long) i, i / 3f, i / 7.0, "n" + i, new UUID(i, i), LocalDate.ofEpochDay(i),
                    LocalDateTime.of(2024, 1, 1, 0, 0).plusHours(i), Instant.ofEpochSecond(i), json("" + i), new Object[] { "" + i });
            row[2 + i % TYPES.size()] = null;
            rows.add(row);
        }
        same(type(TYPES), rows, TM35);
    }

    @Test
    public void numbersAreRoundedAsInGeoJSON() throws Exception {
        Random random = new Random(1);
        List<Object[]> rows = new ArrayList<>();
        for (int i = 0; i < 20_000; i++) {
            double size = Math.pow(10, random.nextInt(-9, 17));
            double v = (random.nextDouble() - 0.5) * size;
            if (i % 3 == 0) {
                v = Math.round(v * 1000) / 1000.0 + 0.0005; // halves
            }
            double x = random.nextInt(0, 1_000_000_000) / 10_000.0, y = 6_600_000 + random.nextInt(0, 1_000_000_000) / 10_000.0;
            rows.add(new Object[] { (long) i, geom("POINT (" + x + " " + -y + ")"), v, (float) v });
        }
        FeatureType ft = type(List.of(HakunaPropertyType.DOUBLE, HakunaPropertyType.FLOAT));
        same(ft, rows, TM35);
        same(ft, rows, SRIDCode.CRS84);
    }

    @Test
    public void notANumberIsNull() throws Exception {
        LohkoTestReader r = read(write(type(List.of(HakunaPropertyType.DOUBLE, HakunaPropertyType.FLOAT)),
                List.of(new Object[] { 1L, null, Double.NaN, Float.POSITIVE_INFINITY }, new Object[] { 2L, null, 1.5, 2.5f }), TM35));
        assertEquals("{DOUBLE0=null, FLOAT1=null}", r.features.get(0).get("properties").toString());
        assertEquals("{DOUBLE0=1.5, FLOAT1=2.5}", r.features.get(1).get("properties").toString());
    }

    // ---- blocks ----

    @Test
    public void theFirstBlockIsSmall() throws Exception {
        Map<Integer, List<Integer>> expected = Map.of(0, List.of(), 1, List.of(1), 100, List.of(100), 101, List.of(100, 1),
                1000, List.of(100, 900), 1001, List.of(100, 901), 1100, List.of(100, 1000), 1101, List.of(100, 1000, 1));
        for (var e : expected.entrySet()) {
            List<Object[]> rows = IntStream.range(0, e.getKey()).mapToObj(i -> new Object[] { (long) i, point(i, -i), "n" + i % 5 }).toList();
            LohkoTestReader r = same(type(List.of(HakunaPropertyType.STRING)), rows, TM35);
            assertEquals(e.getValue(), r.counts);
            assertEquals(e.getKey() == 0 ? 0 : 1, columns(r).size());
        }
    }

    @Test
    public void aBlockIsFullOfCoordinatesOrTexts() throws Exception {
        StringBuilder line = new StringBuilder("LINESTRING (");
        for (int i = 0; i < 40_000; i++) {
            line.append(i == 0 ? "" : ", ").append(i * 317 % 1000).append(' ').append(i);
        }
        HakunaGeometryJTS large = geom(line + ")");
        assertEquals(List.of(2, 2, 1), same(type(List.of()), IntStream.range(0, 5).mapToObj(i -> new Object[] { (long) i, large }).toList(), TM35).counts);
        String text = "ä".repeat(300_000);
        assertEquals(List.of(2, 2, 1), same(type(List.of(HakunaPropertyType.STRING)),
                IntStream.range(0, 5).mapToObj(i -> new Object[] { (long) i, null, text + i }).toList(), TM35).counts);
    }

    @Test
    public void repeatedTextsAreAList() throws Exception {
        FeatureType ft = type(List.of(HakunaPropertyType.STRING, HakunaPropertyType.STRING, HakunaPropertyType.STRING));
        // Few, all different, and null in half; "Aa" and "BB" have the same hash
        List<Object[]> rows = IntStream.range(0, 3000).mapToObj(i -> new Object[] { (long) i, null, List.of("Aa", "BB", "", "ä").get(i * 7 % 4),
                "n" + i, i % 2 == 0 ? null : "m" + i % 400 }).toList();
        LohkoTestReader r = same(ft, rows, TM35);
        assertEquals(List.of(100, 1000, 1000, 900), r.counts);
        assertEquals(List.of(2, 1, 0, 0), r.encodings.get(0));
        assertEquals(List.of(2, 1, 0, 1), r.encodings.get(1));
        // No bitmap for a column without nulls
        assertEquals(List.of(false, false, false, true), r.nulls.subList(4, 8));
        // Exactly half
        rows = IntStream.range(0, 100).mapToObj(i -> new Object[] { (long) i, null, "n" + i / 2, "n" + i * 51 / 100, "x" }).toList();
        assertEquals(List.of(2, 1, 0, 1), same(ft, rows, TM35).encodings.get(0));
    }

    @Test
    public void idsAreExact() throws Exception {
        List<Object[]> rows = new ArrayList<>();
        for (long id : new long[] { 5, 4, -1, 1L << 51, -(1L << 51), 0 }) {
            rows.add(new Object[] { id, null });
        }
        assertEquals(List.of(2), same(type(List.of()), rows, TM35).encodings.get(0));
        rows.add(new Object[] { Long.MIN_VALUE, null });
        rows.add(new Object[] { Long.MAX_VALUE, null });
        assertEquals(List.of(0), same(type(List.of()), rows, TM35).encodings.get(0));
        rows = List.<Object[]>of(new Object[] { "a/ä", null }, new Object[] { "b", null });
        assertEquals("text", same(type(HakunaPropertyType.STRING, List.of()), rows, TM35).head.get("id"));
    }

    // ---- columns ----

    @Test
    public void onlyTheChosenColumnsAreTold() throws Exception {
        FeatureType ft = type(List.of(HakunaPropertyType.STRING, HakunaPropertyType.INT, HakunaPropertyType.DOUBLE));
        GetFeatureCollection c = new GetFeatureCollection(ft);
        List<HakunaProperty> all = c.getProperties();
        c.setProperties(List.of(all.get(0), all.get(1), new HakunaPropertyHidden(all.get(2)), all.get(4)));
        byte[] b = write(format, ft, c, List.<Object[]>of(new Object[] { 1L, null, "secret", 2.5 }), TM35, List.of());
        assertEquals("[{name=DOUBLE2, type=f64}]", columns(read(b)).toString());
        String s = new String(b, StandardCharsets.ISO_8859_1);
        assertFalse(s.contains("STRING0") || s.contains("secret") || s.contains("INT1"));
    }

    @Test
    public void aValueMissingOrOutOfOrderDoesNotMoveTheOthers() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        FeatureType ft = type(List.of(HakunaPropertyType.STRING, HakunaPropertyType.INT, HakunaPropertyType.STRING));
        try (FeatureCollectionWriter w = format.getFeatureCollectionWriter()) {
            w.init(out, TM35);
            w.startFeatureCollection(ft, "x");
            w.startFeature(1);
            w.writeProperty("STRING2", "c1");
            w.writeProperty("STRING0", "a1");
            w.endFeature();
            w.startFeature(2);
            w.endFeature();
            w.startFeature(3);
            w.writeProperty("INT1", 3);
            w.writeProperty("INT1", 4); // the first stays
            w.writeProperty(new String("STRING2"), "c3");
            w.endFeature();
            w.startFeature(4);
            w.endFeature();
            w.endFeatureCollection();
            w.end(true, List.of(), 4);
        }
        assertEquals("[{STRING0=a1, INT1=null, STRING2=c1}, {STRING0=null, INT1=null, STRING2=null}, "
                + "{STRING0=null, INT1=3, STRING2=c3}, {STRING0=null, INT1=null, STRING2=null}]",
                read(out.toByteArray()).features.stream().map(f -> f.get("properties")).toList().toString());
    }

    @Test
    public void aValueThatDoesNotFitItsTypeIsAnError() throws Exception {
        FeatureType ft = type(List.of(HakunaPropertyType.INT));
        FeatureCollectionWriter w = format.getFeatureCollectionWriter();
        w.init(new ByteArrayOutputStream(), TM35);
        w.startFeatureCollection(ft, "x");
        w.startFeature(1);
        assertThrows(IllegalStateException.class, () -> w.writeProperty("INT0", 1L << 40));
        assertThrows(IllegalStateException.class, () -> w.writeProperty("INT0", "a"));
        assertThrows(IllegalStateException.class, () -> w.writeProperty("other", "a"));
        w.writeProperty("INT0", 5L);
    }

    @Test
    public void nestedValuesAreJSON() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream geojson = new ByteArrayOutputStream();
        FeatureType ft = type(List.of(HakunaPropertyType.JSON, HakunaPropertyType.GEOMETRY, HakunaPropertyType.INT));
        for (OutputFormat f : List.of(format, OutputFormatGeoJSON.INSTANCE)) {
            try (FeatureCollectionWriter w = f.getFeatureCollectionWriter()) {
                w.init(f == format ? out : geojson, SRIDCode.WGS84);
                w.startFeatureCollection(ft, "x");
                w.startFeature(1);
                w.writeStartObject("JSON0");
                w.writeProperty("t", "\"ä");
                w.writeProperty("d", 0.123456789012);
                w.writeNullProperty("n");
                w.writeStartArray("l");
                w.writeProperty((String) null, 1L);
                w.writeNullProperty(null);
                w.writeProperty((String) null, true);
                w.writeCloseArray();
                w.writeCloseObject();
                w.writeProperty("GEOMETRY1", geom("POINT (24.5 60.25)"));
                w.writeProperty("INT2", 1);
                w.endFeature();
                w.endFeatureCollection();
                w.end(true, List.of(), 1);
            }
        }
        same(geojson.toByteArray(), read(out.toByteArray()));
    }

    // ---- the end ----

    @Test
    public void theEndTellsTheNextPage() throws Exception {
        FeatureType ft = type(List.of());
        List<Object[]> rows = List.<Object[]>of(new Object[] { 1L, null });
        List<Link> links = List.of(new Link("https://x/self", "self", "a/b"), new Link("https://x/items?a=\"ä\"&next=1", "next", "a/b"));
        LohkoTestReader r = read(write(format, ft, new GetFeatureCollection(ft), rows, TM35, links));
        assertEquals("{numberReturned=1, next=https://x/items?a=\"ä\"&next=1}", r.end.toString());
        assertEquals("{numberReturned=1}", read(write(ft, rows, TM35)).end.toString());
    }

    @Test
    public void afterAnErrorThereIsNoEndAndBeforeTheFirstBlockNothing() throws Exception {
        FeatureType ft = type(List.of());
        for (int n : new int[] { 50, 100, 500 }) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            assertThrows(IllegalArgumentException.class, () -> {
                try (FeatureCollectionWriter w = format.getFeatureCollectionWriter()) {
                    w.init(out, TM35);
                    w.startFeatureCollection(ft, "x");
                    for (int i = 0; i < n; i++) {
                        w.startFeature(i);
                        w.endFeature();
                    }
                    throw new IllegalArgumentException("the source failed");
                }
            });
            if (n < 100) {
                assertEquals(0, out.size());
            } else {
                LohkoTestReader r = read(out.toByteArray());
                assertEquals(100, r.features.size());
                assertNull(r.end);
            }
        }
        // Closed without a feature, as for one that is not found
        format.getSingleFeatureWriter().close();
    }

    @Test
    public void oneFeature() throws Exception {
        FeatureType ft = type(List.of(HakunaPropertyType.STRING));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (SingleFeatureWriter w = format.getSingleFeatureWriter()) {
            w.init(out, TM35);
            write(w, new GetFeatureCollection(ft).getProperties(), new Object[] { 5L, point(1, 2), "a" });
            w.endFeature();
            w.end(true, List.of(), 1);
        }
        assertEquals("[{type=Feature, id=5, geometry={type=Point, coordinates=[1.0, 2.0]}, properties={STRING0=a}}]",
                read(out.toByteArray()).features.toString());
    }

    // ---- the format ----

    @Test
    public void theFormatIsFoundAndHasItsSettings() throws Exception {
        assertTrue(ServiceLoader.load(OutputFormatFactorySpi.class).stream().anyMatch(p -> p.type() == OutputFormatFactoryLohko.class));
        assertTrue(new OutputFormatFactoryLohko().canCreate(Map.of("type", "lohko")));
        assertFalse(new OutputFormatFactoryLohko().canCreate(Map.of("type", "json")));
        assertEquals("lohko", format.getId());
        assertEquals("application/vnd.hakunapi.lohko; version=1", format.getMimeType());
        OutputFormat coarse = new OutputFormatFactoryLohko().create(Map.of("type", "lohko", "formatter.meters", "0,1,0,1,0,0"));
        FeatureType ft = type(List.of(HakunaPropertyType.DOUBLE));
        LohkoTestReader r = read(write(coarse, ft, new GetFeatureCollection(ft), List.<Object[]>of(new Object[] { 1L, point(1.6, 2.4), 1.26 }), TM35, List.of()));
        assertEquals("[{type=Feature, id=1, geometry={type=Point, coordinates=[2.0, 2.0]}, properties={DOUBLE0=1.3}}]", r.features.toString());
        GetFeatureRequest request = new GetFeatureRequest();
        request.addCollection(new GetFeatureCollection(ft));
        assertEquals(Map.of("Content-Type", format.getMimeType()), format.getResponseHeaders(request, List.of()));
        request.addCollection(new GetFeatureCollection(ft));
        assertThrows(IllegalArgumentException.class, () -> format.getResponseHeaders(request, List.of()));
    }

    /** The README is what a reader is written from, so its example has to be right. */
    @Test
    public void theExampleOfTheReadme() throws Exception {
        FeatureType ft = type(List.of(HakunaPropertyType.INT));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (FeatureCollectionWriter w = format.getFeatureCollectionWriter()) {
            w.init(out, SRIDCode.CRS84);
            w.startFeatureCollection(ft, "x");
            write(w, new GetFeatureCollection(ft).getProperties(), new Object[] { 5L, point(24.5, 60.25), 3 });
            w.endFeature();
            w.end(true, List.of(), 1);
        }
        byte[] b = out.toByteArray();
        int block = 5 + b[1]; // after H
        String hex = HexFormat.ofDelimiter(" ").formatHex(Arrays.copyOfRange(b, block, b.length - 5 - "{\"numberReturned\":1}".length()));
        String readme = Files.readString(Path.of("README.md"));
        var m = Pattern.compile("in hexadecimal:\\s+```\\n(.*?)```", Pattern.DOTALL).matcher(readme);
        assertTrue(m.find());
        assertEquals(hex, m.group(1).replaceAll("(?m) *#.*$", "").trim().replaceAll("\\s+", " "));
    }

    // ---- helpers ----

    private LohkoTestReader same(FeatureType ft, List<Object[]> rows, SRIDCode srid) throws Exception {
        LohkoTestReader r = read(write(ft, rows, srid));
        same(write(OutputFormatGeoJSON.INSTANCE, ft, new GetFeatureCollection(ft), rows, srid, List.of()), r);
        assertNotNull(r.end);
        assertEquals(rows.size(), r.end.get("numberReturned"));
        return r;
    }

    /** Compares feature by feature, numbers by their value. */
    private static void same(byte[] geojson, LohkoTestReader r) {
        List<?> expected = (List<?>) LohkoTestReader.JSON.readValue(geojson, Map.class).get("features");
        assertEquals(expected.size(), r.features.size());
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(plain(expected.get(i)), plain(r.features.get(i)));
        }
    }

    private static Object plain(Object o) {
        if (o instanceof Map<?, ?> m) {
            Map<Object, Object> copy = new LinkedHashMap<>();
            m.forEach((k, v) -> copy.put(k, plain(v)));
            return copy;
        }
        if (o instanceof List<?> l) {
            return l.stream().map(LohkoWriterTest::plain).collect(ArrayList::new, List::add, List::addAll);
        }
        if (o instanceof Double d) {
            return d == Math.rint(d) && Math.abs(d) < 1L << 53 ? (Object) d.longValue() : d;
        }
        return o instanceof java.math.BigInteger b ? (Object) b.doubleValue() : o instanceof Integer n ? (Object) n.longValue() : o;
    }

    private static LohkoTestReader read(byte[] b) {
        return new LohkoTestReader(b);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, String>> columns(LohkoTestReader r) {
        return (List<Map<String, String>>) r.head.get("columns");
    }

    private byte[] write(FeatureType ft, List<Object[]> rows, SRIDCode srid) throws Exception {
        return write(format, ft, new GetFeatureCollection(ft), rows, srid, Collections.emptyList());
    }

    private static byte[] write(OutputFormat format, FeatureType ft, GetFeatureCollection c, List<Object[]> rows, SRIDCode srid, List<Link> links)
            throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (FeatureCollectionWriter w = format.getFeatureCollectionWriter()) {
            w.init(out, srid);
            w.startFeatureCollection(ft, "x");
            for (Object[] row : rows) {
                write(w, c.getProperties(), row);
                w.endFeature();
            }
            w.endFeatureCollection();
            w.end(true, links, rows.size());
        }
        return out.toByteArray();
    }

    private static void write(FeatureWriter w, List<HakunaProperty> properties, Object[] row) throws Exception {
        for (int i = 0; i < properties.size(); i++) {
            properties.get(i).write(ObjectArrayValueContainer.wrap(row), i, w);
        }
    }

    private static Object[] row(long id, Object... values) {
        Object[] row = new Object[values.length + 2];
        row[0] = id;
        System.arraycopy(values, 0, row, 2, values.length);
        return row;
    }

    private static byte[] json(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static HakunaGeometryJTS geom(String wkt) throws Exception {
        return new HakunaGeometryJTS(new WKTReader().read(wkt));
    }

    private static HakunaGeometryJTS point(double x, double y) {
        try {
            return geom("POINT (" + x + " " + y + ")");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static FeatureType type(List<HakunaPropertyType> types) {
        return type(HakunaPropertyType.LONG, types);
    }

    /** Properties named by their type and place. */
    private static FeatureType type(HakunaPropertyType id, List<HakunaPropertyType> types) {
        return new SimpleFeatureType() {
            {
                setName("x");
                var idWriter = HakunaPropertyWriters.getIdPropertyWriter(this, "x", "id", id);
                setId(id == HakunaPropertyType.LONG ? new HakunaPropertyLong("id", "t", "id", false, true, idWriter)
                        : new HakunaPropertyString("id", "t", "id", false, true, idWriter));
                setGeom(new HakunaPropertyGeometry("geom", "t", "geom", true, HakunaGeometryType.GEOMETRY,
                        new int[] { 3067 }, 3067, 2, HakunaPropertyWriters.getGeometryPropertyWriter("geom", true)));
                List<HakunaProperty> properties = new ArrayList<>();
                for (HakunaPropertyType t : types) {
                    properties.add(property(t.name() + properties.size(), t));
                }
                setProperties(properties);
                setPaginationStrategy(PaginationStrategyOffset.INSTANCE);
                setStaticFilters(List.of());
            }

            @Override
            public FeatureProducer getFeatureProducer() {
                return null;
            }
        };
    }

    private static HakunaProperty property(String n, HakunaPropertyType t) {
        var w = t == HakunaPropertyType.ARRAY || t == HakunaPropertyType.GEOMETRY ? null : HakunaPropertyWriters.getSimplePropertyWriter(n, t);
        return switch (t) {
        case BOOLEAN -> new HakunaPropertyBoolean(n, "t", n, true, false, w);
        case INT -> new HakunaPropertyInt(n, "t", n, true, false, w);
        case LONG -> new HakunaPropertyLong(n, "t", n, true, false, w);
        case FLOAT -> new HakunaPropertyFloat(n, "t", n, true, false, w);
        case DOUBLE -> new HakunaPropertyDouble(n, "t", n, true, false, w);
        case STRING -> new HakunaPropertyString(n, "t", n, true, false, w);
        case UUID -> new HakunaPropertyUUID(n, "t", n, true, false, w);
        case DATE -> new HakunaPropertyDate(n, "t", n, true, false, w);
        case TIMESTAMP -> new HakunaPropertyTimestamp(n, "t", n, true, false, w);
        case TIMESTAMPTZ -> new HakunaPropertyTimestamptz(n, "t", n, true, false, w);
        case JSON -> new HakunaPropertyJSON(n, "t", n, HakunaPropertyType.JSON, true, false, w);
        case ARRAY -> new HakunaPropertyArray(n, "t", n, List.of(HakunaPropertyType.STRING), true, false, HakunaPropertyWriters.getArrayPropertyWriter(n,
                HakunaPropertyWriters.getSimplePropertyWriter(null, HakunaPropertyType.STRING)));
        case GEOMETRY -> new HakunaPropertyGeometry(n, "t", n, true, HakunaGeometryType.POINT, new int[] { 4326 }, 4326, 2,
                HakunaPropertyWriters.getGeometryPropertyWriter(n, false));
        };
    }

}
