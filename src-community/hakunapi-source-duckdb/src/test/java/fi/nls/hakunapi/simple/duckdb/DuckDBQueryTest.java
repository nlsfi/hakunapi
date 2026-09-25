package fi.nls.hakunapi.simple.duckdb;

import static org.junit.Assert.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;

import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.projection.NOPProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformerFactory;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;

/**
 * Runs real queries through {@link SimpleDuckDB} against a GeoParquet file written by DuckDB.
 * Properties are read by their position: id, geometry, name, f.
 */
public class DuckDBQueryTest {

    private static DuckDBSimpleSource source;
    private static FeatureType ft;

    @BeforeClass
    public static void setup() throws Exception {
        Path dir = Files.createTempDirectory("duckdb-query");
        Path parquet = dir.resolve("roads.parquet");
        parquet.toFile().deleteOnExit();
        dir.toFile().deleteOnExit();
        try (Connection c = DriverManager.getConnection("jdbc:duckdb:");
                Statement st = c.createStatement()) {
            st.execute("INSTALL spatial");
            st.execute("LOAD spatial");
            st.execute("COPY (SELECT id, name, f, g AS geom,"
                    + " {'xmin': ST_XMin(g), 'ymin': ST_YMin(g), 'xmax': ST_XMax(g), 'ymax': ST_YMax(g)} AS bbox"
                    + " FROM (VALUES"
                    + "  (1::BIGINT, 'road_1', 0.1::FLOAT, ST_Point(24.9, 60.2)),"
                    + "  (2::BIGINT, 'roadX1', 0.2::FLOAT, ST_Point(25.5, 60.5)),"
                    + "  (3::BIGINT, 'road%2', 0.3::FLOAT, ST_Point(27.0, 62.0))"
                    + ") AS t(id, name, f, g)) TO '" + parquet.toString().replace('\\', '/') + "' (FORMAT parquet)");
        }

        Properties props = new Properties();
        props.put("srid", "4326");
        props.put("collections", "roads");
        props.put("collections.roads.srid", "4326");
        props.put("collections.roads.table", parquet.toString().replace('\\', '/'));
        props.put("collections.roads.id.mapping", "id");
        props.put("collections.roads.geometry.mapping", "geom");
        props.put("collections.roads.geometry.type", "POINT");
        props.put("collections.roads.srid.storage", "4326");
        props.put("collections.roads.properties", "name,f");
        source = new DuckDBSimpleSource();
        ft = new HakunaConfigParser(props).readCollection(null, Map.of(source.getType(), source), "roads");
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
    }

    @AfterClass
    public static void teardown() throws Exception {
        source.close();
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
