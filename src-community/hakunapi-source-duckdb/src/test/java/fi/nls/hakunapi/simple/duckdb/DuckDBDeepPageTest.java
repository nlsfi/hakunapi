package fi.nls.hakunapi.simple.duckdb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.GeometryFactory;

import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.OrderBy;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBConnection;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBDatabase;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBLibrary;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBTestLibrary;

/**
 * A page at an offset is the same rows in the same order whichever way it is found: one file finds
 * its deep pages by row number, the same file under a glob or with a column of that name does not.
 */
public class DuckDBDeepPageTest {

    private static final int ROWS = 20000;

    private static DuckDBSimpleSource source;
    private static FeatureType numbered;
    private static FeatureType glob;
    private static FeatureType named;

    @BeforeClass
    public static void setup() throws Exception {
        DuckDBLibrary lib = DuckDBTestLibrary.loadOrSkip();
        Path dir = Files.createTempDirectory("duckdb-page");
        Path a = Files.createDirectory(dir.resolve("a")).resolve("a.parquet");
        Path b = Files.createDirectory(dir.resolve("b")).resolve("b.parquet");
        // In the file the ids are in no order
        String rows = "SELECT (i * 7919) % " + ROWS + " AS id, 'n' || i % 10 AS name,"
                + " ST_Point(i % 100, i // 100) AS geom FROM range(" + ROWS + ") t(i)";
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of()); DuckDBConnection c = db.connect()) {
            c.execute("COPY (" + rows + ") TO '" + a + "' (FORMAT parquet, ROW_GROUP_SIZE 2048)");
            c.execute("COPY (SELECT *, 1 AS File_Row_Number FROM (" + rows + ")) TO '" + b + "' (FORMAT parquet)");
        }
        Properties props = new Properties();
        source = new DuckDBSimpleSource();
        configure(props, "numbered", a.toString());
        configure(props, "glob", dir.resolve("a") + "/*.parquet");
        configure(props, "named", b.toString());
        HakunaConfigParser cfg = new HakunaConfigParser(props);
        numbered = cfg.readCollection(null, Map.of(source.getType(), source), "numbered");
        glob = cfg.readCollection(null, Map.of(source.getType(), source), "glob");
        named = cfg.readCollection(null, Map.of(source.getType(), source), "named");
    }

    private static void configure(Properties props, String name, String table) {
        String p = "collections." + name + ".";
        props.put(p + "srid", "4326");
        props.put(p + "table", table);
        props.put(p + "id.mapping", "id");
        props.put(p + "geometry.mapping", "geom");
        props.put(p + "geometry.type", "POINT");
        props.put(p + "srid.storage", "4326");
        props.put(p + "properties", "name");
    }

    @AfterClass
    public static void teardown() throws Exception {
        if (source != null) {
            source.close();
        }
    }

    @Test
    public void testRowNumbersNeedOneFileWithoutTheColumn() {
        assertTrue(((SQLFeatureType) numbered).isRowNumbered());
        assertFalse(((SQLFeatureType) glob).isRowNumbered());
        assertFalse(((SQLFeatureType) named).isRowNumbered());
    }

    @Test
    public void testPages() throws Exception {
        int deep = SimpleDuckDB.DEEP_OFFSET;
        for (boolean asc : new boolean[] { true, false }) {
            for (int offset : new int[] { 0, deep - 1, deep, 12345, ROWS - 5, ROWS, ROWS + 1 }) {
                List<String> page = page(numbered, null, asc, offset, 100);
                // One more than the limit, to know of the next page
                assertEquals(Math.max(0, Math.min(101, ROWS - offset)), page.size());
                for (int i = 0; i < page.size(); i++) {
                    int id = asc ? offset + i : ROWS - 1 - offset - i;
                    assertTrue(page.get(i), page.get(i).startsWith(id + " "));
                }
                assertEquals(page, page(glob, null, asc, offset, 100));
                assertEquals(page, page(named, null, asc, offset, 100));
            }
        }
    }

    @Test
    public void testFilteredPages() throws Exception {
        for (int offset : new int[] { 100, SimpleDuckDB.DEEP_OFFSET + 10 }) {
            assertEquals(101, page(numbered, "n3", true, 100, 100).size());
            assertEquals(page(glob, "n3", true, offset, 100), page(numbered, "n3", true, offset, 100));
            assertEquals(page(glob, "", true, offset, 100), page(numbered, "", true, offset, 100));
            assertEquals(101, page(numbered, "", true, offset, 100).size());
        }
    }

    /** @param name null for every row, empty for a bbox, else that name and the bbox */
    private static List<String> page(FeatureType ft, String name, boolean asc, int offset, int limit) throws Exception {
        GetFeatureCollection col = new GetFeatureCollection(ft);
        col.setProperties(List.of(ft.getId(), ft.getProperties().get(0)));
        col.setOrderBy(List.of(new OrderBy(ft.getId(), asc)));
        if (name != null) {
            col.addFilter(Filter.intersects(ft.getGeom(), new GeometryFactory().toGeometry(new Envelope(0, 70, 0, 150))));
            if (!name.isEmpty()) {
                col.addFilter(Filter.equalTo(ft.getProperties().get(0), name));
            }
        }
        GetFeatureRequest request = new GetFeatureRequest();
        request.setSRID(4326);
        request.setLimit(limit);
        request.setOffset(offset);
        List<String> rows = new ArrayList<>();
        try (FeatureStream fs = ft.getFeatureProducer().getFeatures(request, col)) {
            while (fs.hasNext()) {
                ValueProvider v = fs.next();
                rows.add(v.getObject(0) + " " + v.getString(1));
            }
        }
        return rows;
    }

}
