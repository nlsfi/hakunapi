package fi.nls.hakunapi.gpkg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;

import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyInt;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyString;
import fi.nls.hakunapi.gpkg.function.ST_IsEmpty;
import fi.nls.hakunapi.gpkg.function.ST_MaxX;
import fi.nls.hakunapi.gpkg.function.ST_MaxY;
import fi.nls.hakunapi.gpkg.function.ST_MinX;
import fi.nls.hakunapi.gpkg.function.ST_MinY;

public class GPKGFeatureCollectionWriterTest {

    // Names with quotes, commas and spaces. The SQL in the test spells them out with "" by hand, not via GPKG.quote
    private static final String TABLE = "a\"b";
    private static final String GEOM = "Pituus (m)";
    private static final String TRICKY = "x\" TEXT, \"y";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void testQuotedNamesWriteExactColumnsAndValues() throws Exception {
        HakunaProperty id = new HakunaPropertyString("id\"", TABLE, "id\"", false, false);
        List<HakunaProperty> props = new ArrayList<>();
        props.add(new HakunaPropertyInt(TRICKY, TABLE, TRICKY, true, false));
        props.add(new HakunaPropertyString(TABLE, TABLE, TABLE, true, false));
        SimpleFeatureType ft = featureType(id, props);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        GPKGFeatureCollectionWriter w = new GPKGFeatureCollectionWriter(tmp.getRoot());
        w.init(out, SRIDCode.WGS84);
        w.startFeatureCollection(ft, TABLE);
        w.startFeature("first");
        w.writeGeometry(GEOM, point(10, 20));
        w.writeProperty(TRICKY, 5);
        w.writeProperty(TABLE, "one");
        w.endFeature();
        w.startFeature("second");
        w.writeGeometry(GEOM, point(30, 40));
        w.writeProperty(TRICKY, 6);
        w.writeProperty(TABLE, "two");
        w.endFeature();
        w.endFeatureCollection();
        w.end(false, Collections.emptyList(), 2);
        w.close();

        try (Connection c = open(out); Statement s = c.createStatement()) {
            // The fallback _id, then the string id, the geometry and the two properties, nothing injected
            assertEquals(Arrays.asList("_id", "id\"", GEOM, TRICKY, TABLE), tableInfo(s, "name"));
            assertEquals(Arrays.asList("INTEGER", "TEXT", "POINT", "INTEGER", "TEXT"), tableInfo(s, "type"));

            try (ResultSet rs = s.executeQuery("SELECT * FROM \"a\"\"b\" ORDER BY _id")) {
                assertTrue(rs.next());
                assertEquals("first", rs.getString(2));
                assertNotNull(rs.getBytes(3));
                assertEquals(5, rs.getInt(4));
                assertEquals("one", rs.getString(5));
                assertTrue(rs.next());
                assertEquals("second", rs.getString(2));
                assertEquals(6, rs.getInt(4));
                assertEquals("two", rs.getString(5));
                assertFalse(rs.next());
            }
        }
    }

    @Test
    public void testSpatialIndexAndTriggersFollowQuotedNames() throws Exception {
        HakunaProperty id = new HakunaPropertyInt("fid\"", TABLE, "fid\"", false, true);
        SimpleFeatureType ft = featureType(id, Collections.singletonList(new HakunaPropertyInt(TABLE, TABLE, TABLE, true, false)));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        GPKGFeatureCollectionWriter w = new GPKGFeatureCollectionWriter(tmp.getRoot());
        w.init(out, SRIDCode.WGS84);
        w.startFeatureCollection(ft, TABLE);
        w.startFeature(1);
        w.writeGeometry(GEOM, point(10, 20));
        w.writeProperty(TABLE, 7);
        w.endFeature();
        w.startFeature(2);
        w.writeGeometry(GEOM, point(30, 40));
        w.writeProperty(TABLE, 8);
        w.endFeature();
        w.endFeatureCollection();
        w.end(false, Collections.emptyList(), 2);
        w.close();

        String rtree = "\"rtree_a\"\"b_Pituus (m)\"";
        try (Connection c = open(out); Statement s = c.createStatement()) {
            assertEquals(Arrays.asList("fid\"", GEOM, TABLE), tableInfo(s, "name"));
            assertEquals(Arrays.asList(1, 2), ids(s, "SELECT id FROM " + rtree + " ORDER BY id"));
            assertEquals(Arrays.asList(1), ids(s, "SELECT id FROM " + rtree + " WHERE maxx < 20"));

            // The triggers, with quoted names, keep the index in step: insert, update, delete
            new ST_IsEmpty().create(c);
            new ST_MinX().create(c);
            new ST_MaxX().create(c);
            new ST_MinY().create(c);
            new ST_MaxY().create(c);
            s.execute("INSERT INTO \"a\"\"b\" (\"fid\"\"\", \"Pituus (m)\", \"a\"\"b\") SELECT 3, \"Pituus (m)\", 9 FROM \"a\"\"b\" WHERE \"fid\"\"\" = 1");
            assertEquals(Arrays.asList(1, 2, 3), ids(s, "SELECT id FROM " + rtree + " ORDER BY id"));
            s.execute("UPDATE \"a\"\"b\" SET \"Pituus (m)\" = (SELECT \"Pituus (m)\" FROM \"a\"\"b\" WHERE \"fid\"\"\" = 2) WHERE \"fid\"\"\" = 1");
            assertEquals(Arrays.asList(3), ids(s, "SELECT id FROM " + rtree + " WHERE maxx < 20"));
            s.execute("DELETE FROM \"a\"\"b\" WHERE \"fid\"\"\" = 2");
            assertEquals(Arrays.asList(1, 3), ids(s, "SELECT id FROM " + rtree + " ORDER BY id"));
        }
    }

    private static SimpleFeatureType featureType(HakunaProperty id, List<HakunaProperty> props) {
        SimpleFeatureType ft = new SimpleFeatureType() {
            @Override
            public FeatureProducer getFeatureProducer() {
                return null;
            }
        };
        ft.setName(TABLE);
        ft.setId(id);
        ft.setGeom(new HakunaPropertyGeometry(GEOM, TABLE, GEOM, false, HakunaGeometryType.POINT, new int[] { 4326 }, 4326, 2, true));
        ft.setProperties(props);
        return ft;
    }

    private static HakunaGeometryJTS point(double x, double y) {
        return new HakunaGeometryJTS(new GeometryFactory().createPoint(new Coordinate(x, y)));
    }

    private Connection open(ByteArrayOutputStream out) throws Exception {
        File file = tmp.newFile();
        Files.write(file.toPath(), out.toByteArray());
        return DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
    }

    private static List<String> tableInfo(Statement s, String field) throws SQLException {
        List<String> values = new ArrayList<>();
        try (ResultSet rs = s.executeQuery("PRAGMA table_info(\"a\"\"b\")")) {
            while (rs.next()) {
                values.add(rs.getString(field));
            }
        }
        return values;
    }

    private static List<Integer> ids(Statement s, String sql) throws SQLException {
        List<Integer> result = new ArrayList<>();
        try (ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                result.add(rs.getInt(1));
            }
        }
        return result;
    }

}
