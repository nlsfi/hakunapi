package fi.nls.hakunapi.source.gpkg;

import static org.junit.Assert.assertEquals;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.locationtech.jts.io.WKTReader;
import org.sqlite.SQLiteConnection;

import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.OrderBy;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.filter.FilterOp;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.gpkg.function.ST_IsEmpty;
import fi.nls.hakunapi.gpkg.function.ST_MaxX;
import fi.nls.hakunapi.gpkg.function.ST_MaxY;
import fi.nls.hakunapi.gpkg.function.ST_MinX;
import fi.nls.hakunapi.gpkg.function.ST_MinY;

public class GpkgIdentifierQuotingTest {

    private static final String PITUUS = "Pituus (m)";
    private static final String QUOTE = "a\"b";
    private static final String EXPR = "fid||(SELECT 'x')";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void testSelectReturnsColumnValuesOfAwkwardNames() throws Exception {
        FeatureType ft = readCollection(awkwardGpkg());
        GetFeatureCollection col = new GetFeatureCollection(ft);

        assertEquals(Arrays.asList(
                Arrays.asList(42, "quoted", "expr"),
                Arrays.asList(7, "other", "other-expr")),
                tails(features(ft, col, LimitParam.UNLIMITED)));
    }

    @Test
    public void testFilterAndOrderByUseColumnNames() throws Exception {
        FeatureType ft = readCollection(awkwardGpkg());

        GetFeatureCollection filtered = new GetFeatureCollection(ft);
        filtered.addFilter(Filter.equalTo(property(ft, QUOTE), "other"));
        filtered.addFilter(new Filter(FilterOp.INTERSECTS, ft.getGeom(), new WKTReader().read("POINT (500000 6770000)")));
        assertEquals(Arrays.asList(Arrays.asList(7, "other", "other-expr")),
                tails(features(ft, filtered, LimitParam.UNLIMITED)));

        GetFeatureCollection ordered = new GetFeatureCollection(ft);
        ordered.setOrderBy(Arrays.asList(new OrderBy(property(ft, PITUUS), false)));
        assertEquals(Arrays.asList(
                Arrays.asList(42, "quoted", "expr"),
                Arrays.asList(7, "other", "other-expr")),
                tails(features(ft, ordered, 10)));
    }

    /**
     * Copy of the sample GeoPackage with three awkward columns: values on row 1 (id 1) and a copy of
     * its geometry as row 2, so filters and ordering have something to tell apart.
     */
    private Path awkwardGpkg() throws Exception {
        Path gpkg = tmp.newFile("awkward.gpkg").toPath();
        try (InputStream in = GpkgIdentifierQuotingTest.class.getClassLoader().getResourceAsStream("sample_feature_table.gpkg")) {
            Files.copy(in, gpkg, StandardCopyOption.REPLACE_EXISTING);
        }
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + gpkg); Statement st = c.createStatement()) {
            // The rtree triggers call these, so they must be registered as in GpkgSimpleSource.getDataSource
            SQLiteConnection sqlite = c.unwrap(SQLiteConnection.class);
            new ST_IsEmpty().create(sqlite);
            new ST_MinX().create(sqlite);
            new ST_MinY().create(sqlite);
            new ST_MaxX().create(sqlite);
            new ST_MaxY().create(sqlite);
            st.executeUpdate("ALTER TABLE \"sample_feature_table\" ADD COLUMN \"Pituus (m)\" INTEGER");
            st.executeUpdate("ALTER TABLE \"sample_feature_table\" ADD COLUMN \"a\"\"b\" TEXT");
            st.executeUpdate("ALTER TABLE \"sample_feature_table\" ADD COLUMN \"fid||(SELECT 'x')\" TEXT");
            st.executeUpdate("UPDATE \"sample_feature_table\" SET \"Pituus (m)\" = 42, \"a\"\"b\" = 'quoted', \"fid||(SELECT 'x')\" = 'expr' WHERE \"id\" = 1");
            st.executeUpdate("INSERT INTO \"sample_feature_table\" (\"geometry\", \"Pituus (m)\", \"a\"\"b\", \"fid||(SELECT 'x')\") "
                    + "SELECT \"geometry\", 7, 'other', 'other-expr' FROM \"sample_feature_table\" WHERE \"id\" = 1");
        }
        return gpkg;
    }

    private static FeatureType readCollection(Path gpkg) throws Exception {
        Properties prop = new Properties();
        try (InputStream in = GpkgIdentifierQuotingTest.class.getClassLoader().getResourceAsStream("sample_feature_table.properties");
                Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            prop.load(r);
        }
        prop.setProperty("collections.sample_feature_table.db", gpkg.toString());
        prop.setProperty("collections.sample_feature_table.properties", "\"text_attribute\"," + PITUUS + "," + QUOTE + "," + EXPR);

        HakunaConfigParser cfg = new HakunaConfigParser(prop);
        GpkgSimpleSource source = new GpkgSimpleSource();
        return cfg.readCollection(null, Map.of(source.getType(), source), "sample_feature_table");
    }

    private static HakunaProperty property(FeatureType ft, String name) {
        return ft.getProperties().stream().filter(x -> x.getName().equals(name)).findAny().get();
    }

    private static List<List<Object>> features(FeatureType ft, GetFeatureCollection col, int limit) throws Exception {
        GetFeatureRequest request = new GetFeatureRequest();
        request.setSRID(3067);
        request.setLimit(limit);
        InMemoryFeatureWriter writer = new InMemoryFeatureWriter();
        List<HakunaProperty> properties = col.getProperties();
        try (FeatureStream fs = ft.getFeatureProducer().getFeatures(request, col)) {
            writer.startFeatureCollection(ft, "test");
            while (fs.hasNext()) {
                ValueProvider vp = fs.next();
                int i = 0;
                for (HakunaProperty property : properties) {
                    property.write(vp, i++, writer);
                }
                writer.endFeature();
            }
            writer.endFeatureCollection();
        }
        return writer.written;
    }

    /** The three awkward properties are the last ones written, in configuration order. */
    private static List<List<Object>> tails(List<List<Object>> features) {
        return features.stream()
                .map(f -> f.subList(f.size() - 3, f.size()))
                .collect(Collectors.toList());
    }

}
