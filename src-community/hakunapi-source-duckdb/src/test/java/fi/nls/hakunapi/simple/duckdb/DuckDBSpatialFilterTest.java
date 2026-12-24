package fi.nls.hakunapi.simple.duckdb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import java.util.function.BiFunction;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.io.WKTReader;

import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.filter.FilterOp;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBConnection;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBDatabase;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBLibrary;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBTestLibrary;

/**
 * The covering bbox column only makes a spatial filter faster: the same rows with it and without it
 * must give the same answers.
 */
public class DuckDBSpatialFilterTest {

    private static final Map<String, BiFunction<HakunaPropertyGeometry, Geometry, Filter>> OPS = new LinkedHashMap<>();
    static {
        OPS.put("index", Filter::intersectsIndex);
        OPS.put("intersects", Filter::intersects);
        OPS.put("equals", Filter::equals);
        OPS.put("disjoint", Filter::disjoint);
        OPS.put("touches", Filter::touches);
        OPS.put("within", Filter::within);
        OPS.put("overlaps", Filter::overlaps);
        OPS.put("crosses", Filter::crosses);
        OPS.put("contains", Filter::contains);
    }

    private static final GeometryFactory GF = new GeometryFactory();

    private static DuckDBSimpleSource source;
    private static FeatureType covered;
    private static FeatureType plain;

    @BeforeClass
    public static void setup() throws Exception {
        DuckDBLibrary lib = DuckDBTestLibrary.loadOrSkip();
        Path dir = Files.createTempDirectory("duckdb-spatial");
        dir.toFile().deleteOnExit();
        String box = "{'xmin': ST_XMin(geom)::FLOAT - 0.5::FLOAT, 'ymin': ST_YMin(geom)::FLOAT - 0.5::FLOAT,"
                + " 'xmax': ST_XMax(geom)::FLOAT + 0.5::FLOAT, 'ymax': ST_YMax(geom)::FLOAT + 0.5::FLOAT}";
        String rows = "SELECT i::BIGINT AS id, CASE i % 4"
                + " WHEN 0 THEN ST_Point(i % 50, i // 50)"
                + " WHEN 1 THEN ST_MakeLine(ST_Point(i % 50, i // 50), ST_Point(i % 50 + 3, i // 50 + 2))"
                + " WHEN 2 THEN ST_MakeEnvelope(i % 50, i // 50, i % 50 + 2, i // 50 + 2)"
                // An L, whose envelope is larger than itself
                + " ELSE ST_GeomFromText(format('POLYGON(({0} {1},{2} {1},{2} {3},{4} {3},{4} {5},{0} {5},{0} {1}))',"
                + "   i % 50, i // 50, i % 50 + 6, i // 50 + 1, i % 50 + 1, i // 50 + 6)) END AS geom"
                + " FROM range(2000) t(i)"
                + " UNION ALL SELECT 5000, NULL"
                + " UNION ALL SELECT 5001, ST_GeomFromText('POLYGON EMPTY')"
                + " UNION ALL SELECT 5002, ST_GeomFromText('POINT EMPTY')"
                + " UNION ALL SELECT 5003, ST_GeomFromText('POINT Z (10 10 5)')"
                + " UNION ALL SELECT 5004, ST_GeomFromText('POLYGON Z ((10 10 1, 12 10 1, 12 12 1, 10 10 1))')"
                + " UNION ALL SELECT 5005, ST_GeomFromText('GEOMETRYCOLLECTION (POINT (10 10), LINESTRING (20 20, 25 25))')";
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of()); DuckDBConnection c = db.connect()) {
            c.execute("COPY (SELECT id, geom, " + box + " AS bbox FROM (" + rows + ")) TO '" + path(dir, "covered")
                    + "' (FORMAT parquet, ROW_GROUP_SIZE 2048)");
            c.execute("COPY (" + rows + ") TO '" + path(dir, "plain") + "' (FORMAT parquet, ROW_GROUP_SIZE 2048)");
        }
        Properties props = new Properties();
        for (String name : List.of("covered", "plain")) {
            dir.resolve(name + ".parquet").toFile().deleteOnExit();
            String p = "collections." + name + ".";
            props.put(p + "srid", "4326");
            props.put(p + "table", path(dir, name));
            props.put(p + "id.mapping", "id");
            props.put(p + "geometry.mapping", "geom");
            props.put(p + "geometry.type", "GEOMETRY");
            props.put(p + "srid.storage", "4326");
        }
        source = new DuckDBSimpleSource();
        HakunaConfigParser cfg = new HakunaConfigParser(props);
        covered = cfg.readCollection(null, Map.of(source.getType(), source), "covered");
        plain = cfg.readCollection(null, Map.of(source.getType(), source), "plain");
        assertEquals("bbox", ((SQLFeatureType) covered).getBboxColumn());
        assertEquals(null, ((SQLFeatureType) plain).getBboxColumn());
    }

    @AfterClass
    public static void teardown() throws Exception {
        if (source != null) {
            source.close();
        }
    }

    @Test
    public void testSameFeaturesWithAndWithoutCovering() throws Exception {
        for (Geometry g : geometries()) {
            for (Map.Entry<String, BiFunction<HakunaPropertyGeometry, Geometry, Filter>> op : OPS.entrySet()) {
                String what = op.getKey() + " " + g;
                List<Long> expected = ids(plain, op.getValue().apply(plain.getGeom(), g));
                assertEquals(what, expected, ids(covered, op.getValue().apply(covered.getGeom(), g)));
                assertEquals(what, expected.size(), count(covered, op.getValue().apply(covered.getGeom(), g)));

                expected = ids(plain, new Filter(FilterOp.NOT, null, op.getValue().apply(plain.getGeom(), g)));
                assertEquals("not " + what, expected,
                        ids(covered, new Filter(FilterOp.NOT, null, op.getValue().apply(covered.getGeom(), g))));
            }
        }
    }

    private static List<Geometry> geometries() throws Exception {
        List<Geometry> list = new ArrayList<>();
        WKTReader wkt = new WKTReader();
        for (String s : new String[] {
                // Everything, nothing, a point of the grid, an edge shared with the boxes of the grid
                "POLYGON ((-10 -10, 100 -10, 100 100, -10 100, -10 -10))",
                "POLYGON ((200 200, 201 200, 201 201, 200 201, 200 200))",
                "POINT (10 10)",
                "POLYGON ((10 10, 12 10, 12 12, 10 12, 10 10))",
                "LINESTRING (0 0, 50 40)",
                "POLYGON ((5 5, 40 2, 45 30, 8 33, 5 5))",
                "MULTIPOLYGON (((0 0, 5 0, 5 5, 0 5, 0 0)), ((40 30, 45 30, 45 35, 40 35, 40 30)))",
                "POLYGON EMPTY" }) {
            list.add(wkt.read(s));
        }
        Random r = new Random(1);
        for (int i = 0; i < 5; i++) {
            double x = r.nextDouble() * 50;
            double y = r.nextDouble() * 40;
            list.add(GF.toGeometry(new Envelope(x, x + r.nextDouble() * 20, y, y + r.nextDouble() * 20)));
        }
        return list;
    }

    /** What the pruning is for: the comparison with the covering column is in the SQL */
    @Test
    public void testCoveringIsUsed() throws Exception {
        Geometry g = GF.toGeometry(new Envelope(1, 2, 1, 2));
        for (Map.Entry<String, BiFunction<HakunaPropertyGeometry, Geometry, Filter>> op : OPS.entrySet()) {
            // Disjoint is true for the rows whose envelope is elsewhere
            boolean expected = !"disjoint".equals(op.getKey());
            assertEquals(op.getKey(), expected, where(op.getValue().apply(covered.getGeom(), g)).contains("\"bbox\".xmin"));
            assertFalse(op.getKey(), where(op.getValue().apply(plain.getGeom(), g)).contains("xmin"));
        }
        assertTrue(ids(covered, Filter.intersects(covered.getGeom(), g)).size() > 1);
    }

    private static String where(Filter f) {
        StringBuilder q = new StringBuilder();
        DuckDBUtil.where(q, List.of(f));
        return q.toString();
    }

    private static String path(Path dir, String name) {
        return dir.resolve(name + ".parquet").toString().replace('\\', '/');
    }

    private static int count(FeatureType ft, Filter filter) throws Exception {
        GetFeatureCollection col = new GetFeatureCollection(ft);
        col.addFilter(filter);
        return ft.getFeatureProducer().getNumberMatched(new GetFeatureRequest(), col);
    }

    private static List<Long> ids(FeatureType ft, Filter filter) throws Exception {
        GetFeatureCollection col = new GetFeatureCollection(ft);
        col.setProperties(List.of(ft.getId()));
        col.addFilter(filter);
        GetFeatureRequest request = new GetFeatureRequest();
        request.setSRID(4326);
        request.setLimit(LimitParam.UNLIMITED);
        List<Long> ids = new ArrayList<>();
        try (FeatureStream fs = ft.getFeatureProducer().getFeatures(request, col)) {
            while (fs.hasNext()) {
                ids.add(fs.next().getLong(0));
            }
        }
        ids.sort(null);
        return ids;
    }

}
