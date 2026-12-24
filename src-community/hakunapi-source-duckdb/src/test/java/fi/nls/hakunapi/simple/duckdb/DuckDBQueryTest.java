package fi.nls.hakunapi.simple.duckdb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.sql.SQLTransientException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import java.util.stream.IntStream;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;

import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.OrderBy;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.projection.NOPProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformerFactory;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBConnection;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBDatabase;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBLibrary;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBPreparedStatement;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBTestLibrary;

/**
 * Runs real queries through {@link SimpleDuckDB} against a GeoParquet file written by DuckDB.
 * Properties are read by their position: id, geometry, name, f.
 */
public class DuckDBQueryTest {

    private static final int MANY = 5000;

    private static DuckDBSimpleSource source;
    private static FeatureType ft;
    private static FeatureType types;
    private static FeatureType many;
    private static DuckDBLibrary lib;

    @BeforeClass
    public static void setup() throws Exception {
        lib = DuckDBTestLibrary.loadOrSkip();
        Path dir = Files.createTempDirectory("duckdb-query");
        Path parquet = dir.resolve("roads.parquet");
        Path typesParquet = dir.resolve("types.parquet");
        Path manyParquet = dir.resolve("many.parquet");
        parquet.toFile().deleteOnExit();
        typesParquet.toFile().deleteOnExit();
        manyParquet.toFile().deleteOnExit();
        dir.toFile().deleteOnExit();
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of());
                DuckDBConnection c = db.connect()) {
            c.execute("COPY (SELECT id, name, f, g AS geom,"
                    + " {'xmin': ST_XMin(g), 'ymin': ST_YMin(g), 'xmax': ST_XMax(g), 'ymax': ST_YMax(g)} AS bbox"
                    + " FROM (VALUES"
                    + "  (1::BIGINT, 'road_1', 0.1::FLOAT, ST_Point(24.9, 60.2)),"
                    + "  (2::BIGINT, 'roadX1', 0.2::FLOAT, ST_Point(25.5, 60.5)),"
                    + "  (3::BIGINT, 'road%2', 0.3::FLOAT, ST_Point(27.0, 62.0))"
                    + ") AS t(id, name, f, g)) TO '" + parquet.toString().replace('\\', '/') + "' (FORMAT parquet)");
            c.execute("COPY (SELECT * FROM (VALUES"
                    + "  (1::BIGINT, 1::TINYINT, 2::SMALLINT, 3::UTINYINT, 40000::USMALLINT, 4000000000::UINTEGER,"
                    + "   1.5::DOUBLE, 12.34::DECIMAL(10,2), 123456789012345678901234.567::DECIMAL(38,3), 0.25::FLOAT,"
                    + "   'short', 'a string longer than twelve bytes äö', DATE '2024-02-29',"
                    + "   TIMESTAMP '2024-02-29 12:34:56.789', '2024-02-29 12:34:56.789'::TIMESTAMP_MS,"
                    + "   '2024-02-29 12:34:56.789+00'::TIMESTAMPTZ, 'f47ac10b-58cc-4372-a567-0e02b2c3d479'::UUID, true,"
                    + "   ST_Point(1, 2)),"
                    + "  (2::BIGINT, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL,"
                    + "   NULL, NULL, NULL, NULL)"
                    + ") AS t(id, ti, si, uti, usi, ui, d, dec, hdec, f, s, ls, dt, ts, tsms, tstz, u, b, geom))"
                    + " TO '" + typesParquet.toString().replace('\\', '/') + "' (FORMAT parquet)");
            c.execute("COPY (SELECT i::BIGINT AS id, ST_Point(i, -i) AS geom FROM range(" + MANY + ") t(i))"
                    + " TO '" + manyParquet.toString().replace('\\', '/') + "' (FORMAT parquet)");
        }

        Properties props = new Properties();
        props.put("srid", "4326");
        props.put("collections.roads.srid", "4326");
        props.put("collections.roads.table", parquet.toString().replace('\\', '/'));
        props.put("collections.roads.id.mapping", "id");
        props.put("collections.roads.geometry.mapping", "geom");
        props.put("collections.roads.geometry.type", "POINT");
        props.put("collections.roads.srid.storage", "4326");
        props.put("collections.roads.properties", "name,f");
        props.put("collections", "roads,types,many");
        for (String collection : new String[] { "types", "many" }) {
            String p = "collections." + collection + ".";
            props.put(p + "srid", "4326");
            props.put(p + "table", (collection.equals("types") ? typesParquet : manyParquet).toString().replace('\\', '/'));
            props.put(p + "id.mapping", "id");
            props.put(p + "geometry.mapping", "geom");
            props.put(p + "geometry.type", "POINT");
            props.put(p + "srid.storage", "4326");
            props.put(p + "properties", "*");
        }
        source = new DuckDBSimpleSource();
        HakunaConfigParser cfg = new HakunaConfigParser(props);
        ft = readCollection(source, cfg, "roads");
        types = readCollection(source, cfg, "types");
        many = readCollection(source, cfg, "many");
    }

    private static FeatureType readCollection(DuckDBSimpleSource source, HakunaConfigParser cfg, String collection)
            throws Exception {
        FeatureType ft = cfg.readCollection(null, Map.of(source.getType(), source), collection);
        // Storage and request are both 4326
        ((SimpleFeatureType) ft).setProjectionTransformerFactory(new ProjectionTransformerFactory() {
            @Override
            public ProjectionTransformer getTransformer(int fromSRID, int toSRID) {
                return NOPProjectionTransformer.INSTANCE;
            }

            @Override
            public ProjectionTransformer toCRS84(int fromSRID) {
                return NOPProjectionTransformer.INSTANCE;
            }

            @Override
            public ProjectionTransformer fromCRS84(int toSRID) {
                return NOPProjectionTransformer.INSTANCE;
            }

            @Override
            public String getWKT(int srid) {
                throw new UnsupportedOperationException();
            }
        });
        return ft;
    }

    @AfterClass
    public static void teardown() throws Exception {
        if (source != null) {
            source.close();
        }
    }

    @Test
    public void testReadAll() throws Exception {
        List<Object[]> rows = query();
        assertEquals(3, rows.size());
        assertEquals(1L, rows.get(0)[0]);
        assertEquals(24.9, (double) rows.get(0)[1], 0.0);
        assertEquals(60.2, (double) rows.get(0)[2], 0.0);
        assertEquals("road_1", rows.get(0)[3]);
    }

    @Test
    public void testFloatIsNotWidened() throws Exception {
        assertEquals(HakunaPropertyType.FLOAT, ft.getProperties().get(1).getType());
        assertEquals(0.1f, (float) query().get(0)[4], 0.0f);
    }

    @Test
    public void testBbox() throws Exception {
        GeometryFactory gf = new GeometryFactory();
        Geometry bbox = gf.toGeometry(new Envelope(24.0, 26.0, 60.0, 61.0));
        List<Object[]> rows = query(Filter.intersectsIndex(ft.getGeom(), bbox));
        assertEquals(2, rows.size());
        assertEquals(1L, rows.get(0)[0]);
        assertEquals(2L, rows.get(1)[0]);

        Geometry point = gf.createPoint(new Coordinate(27.0, 62.0));
        rows = query(Filter.intersects(ft.getGeom(), point));
        assertEquals(1, rows.size());
        assertEquals(3L, rows.get(0)[0]);
    }

    @Test
    public void testLikeTreatsUnderscoreAndPercentLiterally() throws Exception {
        HakunaProperty name = ft.getProperties().get(0);

        // non-default wildcards: '_' in the value is a literal, not "any char"
        List<Object[]> rows = query(Filter.like(name, "road_*", '*', '?', '\\', false));
        assertEquals(1, rows.size());
        assertEquals("road_1", rows.get(0)[3]);

        // default wildcards with an escaped '%'
        rows = query(Filter.like(name, "road\\%%", '%', '_', '\\', false));
        assertEquals(1, rows.size());
        assertEquals("road%2", rows.get(0)[3]);
    }

    @Test
    public void testTypes() throws Exception {
        List<HakunaProperty> props = types.getProperties();
        HakunaPropertyType[] expected = {
                HakunaPropertyType.INT, HakunaPropertyType.INT, HakunaPropertyType.INT, HakunaPropertyType.INT,
                HakunaPropertyType.LONG, HakunaPropertyType.DOUBLE, HakunaPropertyType.DOUBLE, HakunaPropertyType.DOUBLE,
                HakunaPropertyType.FLOAT, HakunaPropertyType.STRING, HakunaPropertyType.STRING, HakunaPropertyType.DATE,
                HakunaPropertyType.TIMESTAMP, HakunaPropertyType.TIMESTAMP, HakunaPropertyType.TIMESTAMPTZ,
                HakunaPropertyType.UUID, HakunaPropertyType.BOOLEAN
        };
        assertEquals(expected.length, props.size());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(props.get(i).getName(), expected[i], props.get(i).getType());
        }

        GetFeatureCollection col = new GetFeatureCollection(types);
        try (FeatureStream fs = types.getFeatureProducer().getFeatures(request(10), col)) {
            assertTrue(fs.hasNext());
            // id, geometry, then the properties in file order
            ValueProvider vp = fs.next();
            assertEquals(1L, (long) vp.getLong(0));
            assertEquals(1, (int) vp.getInt(2));
            assertEquals(2, (int) vp.getInt(3));
            assertEquals(3, (int) vp.getInt(4));
            assertEquals(40000, (int) vp.getInt(5));
            assertEquals(4000000000L, (long) vp.getLong(6));
            assertEquals(1.5, vp.getDouble(7), 0.0);
            assertEquals(12.34, vp.getDouble(8), 1e-9);
            assertEquals(123456789012345678901234.567, vp.getDouble(9), 1e8);
            assertEquals(0.25f, vp.getFloat(10), 0.0f);
            assertEquals("short", vp.getString(11));
            assertEquals("a string longer than twelve bytes äö", vp.getString(12));
            assertEquals(LocalDate.of(2024, 2, 29), vp.getLocalDate(13));
            assertEquals(LocalDateTime.parse("2024-02-29T12:34:56.789"), vp.getLocalDateTime(14));
            assertEquals(LocalDateTime.parse("2024-02-29T12:34:56.789"), vp.getLocalDateTime(15));
            assertEquals(Instant.parse("2024-02-29T12:34:56.789Z"), vp.getInstant(16));
            assertEquals(UUID.fromString("f47ac10b-58cc-4372-a567-0e02b2c3d479"), vp.getUUID(17));
            assertEquals(Boolean.TRUE, vp.getBoolean(18));

            assertTrue(fs.hasNext());
            vp = fs.next();
            assertEquals(2L, (long) vp.getLong(0));
            for (int i = 1; i < vp.size(); i++) {
                assertTrue("column " + i, vp.isNull(i));
            }
            assertNull(vp.getString(12));

            assertTrue(!fs.hasNext());
        }
    }

    @Test
    public void testFilterTypes() throws Exception {
        List<HakunaProperty> props = types.getProperties();
        assertEquals(1, ids(types, Filter.equalTo(props.get(11), "2024-02-29")).size());
        assertEquals(1, ids(types, Filter.greaterThan(props.get(12), "2024-02-29T12:00:00Z")).size());
        assertEquals(0, ids(types, Filter.greaterThan(props.get(12), "2024-02-29T13:00:00Z")).size());
        assertEquals(1, ids(types, Filter.greaterThan(props.get(14), "2024-02-29T12:00:00Z")).size());
        assertEquals(0, ids(types, Filter.greaterThan(props.get(14), "2024-02-29T13:00:00Z")).size());
        assertEquals(1, ids(types, Filter.equalTo(props.get(15), "f47ac10b-58cc-4372-a567-0e02b2c3d479")).size());
        assertEquals(1, ids(types, Filter.equalTo(props.get(16), "true")).size());
        assertEquals(1, ids(types, Filter.greaterThan(props.get(7), "12.3")).size());
    }

    /**
     * More rows than fit in one chunk: the stream crosses chunk boundaries, and the one reused
     * geometry view must follow the row it is read from.
     */
    @Test
    public void testManyChunks() throws Exception {
        GetFeatureCollection col = new GetFeatureCollection(many);
        long expected = 0;
        try (FeatureStream fs = many.getFeatureProducer().getFeatures(request(LimitParam.UNLIMITED), col)) {
            while (fs.hasNext()) {
                ValueProvider vp = fs.next();
                assertEquals(expected, (long) vp.getLong(0));
                Geometry g = vp.getHakunaGeometry(1).toJTSGeometry();
                assertEquals(expected, g.getCoordinate().x, 0.0);
                assertEquals(-expected, g.getCoordinate().y, 0.0);
                expected++;
            }
        }
        assertEquals(MANY, expected);
    }

    @Test
    public void testNumberMatched() throws Exception {
        GetFeatureRequest request = request(10);
        assertEquals(MANY, many.getFeatureProducer().getNumberMatched(request, new GetFeatureCollection(many)));

        GetFeatureCollection col = new GetFeatureCollection(ft);
        col.addFilter(Filter.like(ft.getProperties().get(0), "road*", '*', '?', '\\', false));
        assertEquals(3, ft.getFeatureProducer().getNumberMatched(request, col));
    }

    /** Column names come from the files: whatever they are called, they are names and never SQL */
    @Test
    public void testColumnNamesAreNeverSql() throws Exception {
        Path parquet = Files.createTempDirectory("duckdb-names").resolve("names.parquet");
        parquet.toFile().getParentFile().deleteOnExit();
        parquet.toFile().deleteOnExit();
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of());
                DuckDBConnection c = db.connect()) {
            c.execute("COPY (SELECT id AS \"i\"\"d\", a AS \"fid||(SELECT 'x')\", b AS \"a\"\"b\", s AS \"*\","
                    + " m AS \"Pituus (m)\", q AS \"'q'\", g AS \"ge\"\"om\","
                    + " {'xmin': ST_XMin(g), 'ymin': ST_YMin(g), 'xmax': ST_XMax(g), 'ymax': ST_YMax(g)} AS \"b\"\"box\""
                    + " FROM (VALUES"
                    + "  (1::BIGINT, 'a1', 'b1', 's1', 'm1', 'q1', ST_Point(1, 1)),"
                    + "  (2::BIGINT, 'a2', 'b2', 's2', 'm2', 'q2', ST_Point(2, 2))"
                    + ") AS t(id, a, b, s, m, q, g)) TO '" + parquet.toString().replace('\\', '/') + "' (FORMAT parquet)");
        }

        Properties props = new Properties();
        String p = "collections.names.";
        props.put(p + "srid", "4326");
        props.put(p + "table", parquet.toString().replace('\\', '/'));
        props.put(p + "relation", "r\"r");
        props.put(p + "id.mapping", "i\"d");
        props.put(p + "geometry.mapping", "\"ge\"om\"");
        props.put(p + "geometry.bbox", "b\"box");
        props.put(p + "geometry.type", "POINT");
        props.put(p + "srid.storage", "4326");
        props.put(p + "properties", "*");
        try (DuckDBSimpleSource names = new DuckDBSimpleSource()) {
            FeatureType ft = readCollection(names, new HakunaConfigParser(props), "names");
            List<HakunaProperty> properties = ft.getProperties();
            assertEquals(List.of("fid||(SELECT 'x')", "a\"b", "*", "Pituus (m)", "'q'"),
                    properties.stream().map(HakunaProperty::getName).toList());

            String[] second = { "a2", "b2", "s2", "m2", "q2" };
            GeometryFactory gf = new GeometryFactory();
            Geometry bbox = gf.toGeometry(new Envelope(1.5, 2.5, 1.5, 2.5));
            for (int i = 0; i < second.length; i++) {
                HakunaProperty property = properties.get(i);
                assertEquals(List.of(2L), ids(ft, Filter.equalTo(property, second[i])));

                GetFeatureCollection col = new GetFeatureCollection(ft);
                col.addFilter(Filter.isNotNull(property));
                col.addFilter(Filter.intersectsIndex(ft.getGeom(), bbox));
                col.addFilter(Filter.intersects(ft.getGeom(), bbox));
                col.setOrderBy(List.of(new OrderBy(property, false)));
                try (FeatureStream fs = ft.getFeatureProducer().getFeatures(request(10), col)) {
                    assertTrue(fs.hasNext());
                    // id, geometry, then the properties
                    assertEquals(second[i], fs.next().getString(i + 2));
                }
            }
        }
    }

    /** Each file in a directory of its own, so each needs to be allowed; the column order is free */
    @Test
    public void testSeveralFilesAreOneCollection() throws Exception {
        Path first = write("SELECT * FROM (VALUES (1::BIGINT, 'b', 1), (3::BIGINT, 'd', 3)) t(id, name, n)");
        Path second = write("SELECT * FROM (VALUES ('a', 2::BIGINT, 2), ('c', 4::BIGINT, NULL)) t(name, id, n)");
        try (DuckDBSimpleSource files = new DuckDBSimpleSource()) {
            FeatureType ft = readCollection(files, filesConfig(first + " , " + second), "files");
            HakunaProperty name = ft.getProperties().get(0);
            // Not null only when it is so in every file
            assertTrue(!name.nullable());
            assertTrue(ft.getProperties().get(1).nullable());

            GetFeatureCollection col = new GetFeatureCollection(ft);
            col.addFilter(Filter.greaterThan(name, "a"));
            col.setOrderBy(List.of(new OrderBy(name, true)));
            List<Long> ids = new ArrayList<>();
            try (FeatureStream fs = ft.getFeatureProducer().getFeatures(request(10), col)) {
                while (fs.hasNext()) {
                    ids.add(fs.next().getLong(0));
                }
            }
            assertEquals(List.of(1L, 4L, 3L), ids);
        }
    }

    /** DuckDB would cast 2.7 to 3, or leave the extra column out, without a word */
    @Test
    public void testFilesWithDifferingColumnsFail() throws Exception {
        Path first = write("SELECT 1::BIGINT AS id, 1 AS n");
        String[] differing = {
                "SELECT 2::BIGINT AS id, 2.7::DOUBLE AS n",
                "SELECT 2::BIGINT AS id, 2 AS n, 3 AS extra",
                "SELECT 2::BIGINT AS id, 2 AS \"N\""
        };
        for (String select : differing) {
            Path second = write(select);
            try (DuckDBSimpleSource files = new DuckDBSimpleSource()) {
                HakunaConfigParser cfg = filesConfig(first + "," + second);
                IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                        () -> readCollection(files, cfg, "files"));
                assertTrue(e.getMessage(), e.getMessage().startsWith("Columns of " + second));
            }
        }
        // A file whose name is a pattern matching another one must not be compared as that other one
        Path pattern = Files.copy(write(differing[0]), first.resolveSibling("par[t].parquet"));
        pattern.toFile().deleteOnExit();
        try (DuckDBSimpleSource files = new DuckDBSimpleSource()) {
            HakunaConfigParser cfg = filesConfig(first.getParent() + "/*.parquet");
            assertThrows(IllegalArgumentException.class, () -> readCollection(files, cfg, "files"));
        }
    }

    private static Path write(String select) throws Exception {
        Path parquet = Files.createTempDirectory("duckdb-files").resolve("part.parquet");
        parquet.toFile().getParentFile().deleteOnExit();
        parquet.toFile().deleteOnExit();
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of());
                DuckDBConnection c = db.connect()) {
            c.execute("COPY (" + select + ") TO '" + parquet.toString().replace('\\', '/') + "' (FORMAT parquet)");
        }
        return parquet;
    }

    private static HakunaConfigParser filesConfig(String table) {
        Properties props = new Properties();
        props.put("collections.files.table", table.replace('\\', '/'));
        props.put("collections.files.id.mapping", "id");
        props.put("collections.files.properties", "*");
        return new HakunaConfigParser(props);
    }

    @Test
    public void testRunningQueryIsInterrupted() throws Exception {
        // Rows at first, so executing returns, then a fetch that never finds another one
        String endless = "SELECT i FROM range(1000000000000) t(i) WHERE i < 1000000 OR hash(i) = 0";
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of());
                QueryTimeout timeout = new QueryTimeout(1)) {
            DuckDBConnection c = db.connect();
            QueryTimeout.Deadline deadline = timeout.start(c);
            DuckDBPreparedStatement ps = c.prepare(endless);
            long start = System.nanoTime();
            try (FeatureStream fs = new DuckDBFeatureStream(c, ps, ps.executeStreaming(), List.of(), deadline)) {
                assertThrows(IllegalStateException.class, () -> {
                    while (fs.hasNext()) {
                        fs.next();
                    }
                });
            }
            assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(3));
            assertEquals(0, timeout.getPendingCount());
            try (DuckDBConnection next = db.connect()) {
                assertEquals("1", next.queryStrings("SELECT '1'").get(0)[0]);
            }
        }
    }

    /** A slow reader does not run out of time, and nothing is left scheduled while it reads or after closing */
    @Test
    public void testTimeoutCountsOnlyTheTimeInDuckDB() throws Exception {
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of());
                QueryTimeout timeout = new QueryTimeout(1)) {
            SimpleDuckDB producer = new SimpleDuckDB(db, timeout);
            GetFeatureCollection col = new GetFeatureCollection(many);
            producer.getFeatures(request(LimitParam.UNLIMITED), col).close();
            assertEquals(0, timeout.getPendingCount());

            try (FeatureStream fs = producer.getFeatures(request(LimitParam.UNLIMITED), col)) {
                assertTrue(fs.hasNext());
                assertEquals(0, timeout.getPendingCount());
                Thread.sleep(1100);
                int n = 0;
                while (fs.hasNext()) {
                    fs.next();
                    n++;
                }
                assertEquals(MANY, n);
            }
            assertEquals(0, timeout.getPendingCount());
        }
    }

    @Test
    public void testFailureInTheMiddleIsThrown() throws Exception {
        String failing = "SELECT CASE WHEN i < 3000000 THEN i ELSE error('broken') END FROM range(100000000) t(i)";
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of());
                QueryTimeout timeout = new QueryTimeout(0)) {
            DuckDBConnection c = db.connect();
            QueryTimeout.Deadline deadline = timeout.start(c);
            DuckDBPreparedStatement ps = c.prepare(failing);
            try (FeatureStream fs = new DuckDBFeatureStream(c, ps, ps.executeStreaming(), List.of(), deadline)) {
                assertTrue(fs.hasNext());
                IllegalStateException e = assertThrows(IllegalStateException.class, () -> {
                    while (fs.hasNext()) {
                        fs.next();
                    }
                });
                assertTrue(e.getCause().getMessage(), e.getCause().getMessage().contains("broken"));
            }
        }
    }

    /** Every parallel query gives all of its rows or an error, and the error tells that trying again may help */
    @Test
    public void testOutOfMemoryIsNotAnEmptyResult() throws Exception {
        // Text that has to be sorted and cannot go to the disk
        String large = "SELECT repeat(md5(i::VARCHAR), 20) AS s FROM range(" + MANY + ") t(i) ORDER BY s";
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of("memory_limit", "8MB", "temp_directory", "", "threads", "1"));
                QueryTimeout timeout = new QueryTimeout(0)) {
            IntFunction<Object> query = __ -> {
                int n = 0;
                try {
                    DuckDBConnection c = db.connect();
                    QueryTimeout.Deadline deadline = timeout.start(c);
                    DuckDBPreparedStatement ps = c.prepare(large);
                    try (FeatureStream fs = new DuckDBFeatureStream(c, ps, ps.executeStreaming(), List.of(), deadline)) {
                        for (; fs.hasNext(); n++) {
                            fs.next();
                        }
                    }
                } catch (Exception e) {
                    return e instanceof IllegalStateException ? e.getCause() : QueryErrors.typed(e);
                }
                return n;
            };
            List<Object> results = IntStream.range(0, 12).parallel().mapToObj(query).toList();
            assertTrue(results.toString(), results.stream().anyMatch(it -> it instanceof SQLTransientException));
            for (Object result : results) {
                assertTrue(result.toString(), result instanceof SQLTransientException || result.equals(MANY));
            }
        }
    }

    private static GetFeatureRequest request(int limit) {
        GetFeatureRequest request = new GetFeatureRequest();
        request.setSRID(4326);
        request.setLimit(limit);
        return request;
    }

    private static List<Long> ids(FeatureType ft, Filter filter) throws Exception {
        GetFeatureCollection col = new GetFeatureCollection(ft);
        col.addFilter(filter);
        List<Long> ids = new ArrayList<>();
        try (FeatureStream fs = ft.getFeatureProducer().getFeatures(request(10), col)) {
            while (fs.hasNext()) {
                ids.add(fs.next().getLong(0));
            }
        }
        return ids;
    }

    private static List<Object[]> query(Filter... filters) throws Exception {
        GetFeatureRequest request = new GetFeatureRequest();
        request.setSRID(4326);
        request.setLimit(10);
        GetFeatureCollection col = new GetFeatureCollection(ft);
        for (Filter f : filters) {
            col.addFilter(f);
        }
        List<Object[]> rows = new ArrayList<>();
        try (FeatureStream fs = ft.getFeatureProducer().getFeatures(request, col)) {
            while (fs.hasNext()) {
                // The container is reused, copy the values out before the next row
                ValueProvider vp = fs.next();
                Geometry geom = vp.getHakunaGeometry(1).toJTSGeometry();
                rows.add(new Object[] {
                        vp.getLong(0),
                        geom.getCoordinate().x,
                        geom.getCoordinate().y,
                        vp.getString(2),
                        vp.getFloat(3)
                });
            }
        }
        return rows;
    }

}
