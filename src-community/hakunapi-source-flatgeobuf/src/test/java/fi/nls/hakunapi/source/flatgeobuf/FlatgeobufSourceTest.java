package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import org.junit.Test;

import fi.nls.hakunapi.bytes.ByteReader;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.config.HakunaConfigParser;

public class FlatgeobufSourceTest {

    private static final int[] SRIDS = { 4326 };

    @Test
    public void testMissingDb() throws Exception {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> parse(null, "id"));
        assertEquals("Missing required config property 'collections.countries.db'", e.getMessage());
    }

    @Test
    public void testIdMappingMatchesNoColumn() throws Exception {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> parse("countries.fgb", "fid"));
        assertEquals("Collection countries id.mapping fid matches no column!", e.getMessage());
    }

    @Test
    public void testUnsupportedIdColumnType() throws Exception {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> parse("httpdata/real-id.fgb", "id"));
        assertEquals("Collection countries id column id has unsupported type Double, must be Int, Long or String!", e.getMessage());
    }

    @Test
    public void testRelativePathStartingWithHttp() throws Exception {
        SimpleFeatureType ft = parse("httpdata/real-id.fgb", "name");
        assertEquals("name", ft.getId().getColumn());
    }

    @Test
    public void testUnsupportedScheme() throws Exception {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> parse("s3://bucket/countries.fgb", "id"));
        assertEquals("Collection countries db has unsupported scheme s3, only http and https are supported!", e.getMessage());

        e = assertThrows(IllegalArgumentException.class,
                () -> parse("file:///data/countries.fgb", "id"));
        assertEquals("Collection countries db has unsupported scheme file, only http and https are supported!", e.getMessage());

        e = assertThrows(IllegalArgumentException.class,
                () -> parse("http://bad host/countries.fgb", "id"));
        assertTrue(e.getMessage().startsWith("Collection countries db is not a valid URI: "));
    }

    @Test
    public void testHttpSchemeIgnoresCase() throws Exception {
        byte[] content = Files.readAllBytes(FlatgeobufTestUtil.getTestFile("countries.fgb"));
        try (RangeHttpServer server = new RangeHttpServer(content)) {
            SimpleFeatureType ft = parse(server.getURL().replace("http://", "HTTP://"), "id");
            assertEquals("id", ft.getId().getColumn());
            // The header is read twice from the same block, the block cache (on by default) serves the second read
            assertEquals(1, server.gets.get());
        }
    }

    @Test
    public void testTitleFromHeader() throws Exception {
        assertEquals("countries", parse("countries.fgb", "id").getTitle());
    }

    @Test
    public void testCloseClosesFiles() throws Exception {
        // Unmapped: reading fails with IllegalStateException
        FlatgeobufSource source = new FlatgeobufSource();
        FlatgeobufFeatureType ft = (FlatgeobufFeatureType) parse(source, "countries.fgb", "id");
        FlatgeobufHeader.read(ft.fgb.source);
        source.close();
        assertThrows(IllegalStateException.class, () -> FlatgeobufHeader.read(ft.fgb.source));
        // Closing twice is fine
        source.close();

        // The channel closed: reading fails with IOException
        Properties props = new Properties();
        props.setProperty("collections.countries.io", "pread");
        FlatgeobufSource preadSource = new FlatgeobufSource();
        FlatgeobufFeatureType preadFt = (FlatgeobufFeatureType) parse(preadSource, "countries.fgb", "id", props);
        preadSource.close();
        assertThrows(IOException.class, () -> FlatgeobufHeader.read(preadFt.fgb.source));
    }

    @Test
    public void testIo() throws Exception {
        // mmap by default
        assertEquals(true, isMapped(parse("countries.fgb", "id")));

        Properties props = new Properties();
        props.setProperty("collections.countries.io", "PREAD");
        assertEquals(false, isMapped(parse(new FlatgeobufSource(), "countries.fgb", "id", props)));

        // The service-level default, and a collection overriding it
        props = new Properties();
        props.setProperty(FlatgeobufSource.PROP_IO, "memory");
        assertEquals(true, isMapped(parse(new FlatgeobufSource(), "countries.fgb", "id", props)));
        props.setProperty("collections.countries.io", "pread");
        assertEquals(false, isMapped(parse(new FlatgeobufSource(), "countries.fgb", "id", props)));

        props = new Properties();
        props.setProperty("collections.countries.io", "direct");
        Properties invalid = props;
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> parse(new FlatgeobufSource(), "countries.fgb", "id", invalid));
        assertEquals("Invalid value for collections.countries.io: direct, must be pread, mmap or memory!", e.getMessage());
    }

    @Test
    public void testIndex() throws Exception {
        // read by default
        assertNull(((FlatgeobufFeatureType) parse("countries.fgb", "id")).fgb.index);

        // The service-level default, and a collection overriding it
        Properties props = new Properties();
        props.setProperty(FlatgeobufSource.PROP_INDEX, "MEMORY");
        FlatgeobufFeatureType ft = (FlatgeobufFeatureType) parse(new FlatgeobufSource(), "countries.fgb", "id", props);
        assertEquals(ft.fgb.geometryIndexSize, ft.fgb.index.nodes.byteSize());
        props.setProperty("collections.countries.index", "read");
        assertNull(((FlatgeobufFeatureType) parse(new FlatgeobufSource(), "countries.fgb", "id", props)).fgb.index);

        // Copied whatever io is
        props = new Properties();
        props.setProperty("collections.countries.io", "memory");
        props.setProperty("collections.countries.index", "memory");
        assertNotNull(((FlatgeobufFeatureType) parse(new FlatgeobufSource(), "countries.fgb", "id", props)).fgb.index);

        props = new Properties();
        props.setProperty("collections.countries.index", "cached");
        Properties invalid = props;
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> parse(new FlatgeobufSource(), "countries.fgb", "id", invalid));
        assertEquals("Invalid value for collections.countries.index: cached, must be read or memory!", e.getMessage());
    }

    @Test
    public void testIndexCopiedPastCache() throws Exception {
        byte[] content = Files.readAllBytes(FlatgeobufTestUtil.getTestFile("countries.fgb"));
        try (RangeHttpServer server = new RangeHttpServer(content)) {
            Properties props = new Properties();
            props.setProperty("collections.countries.index", "memory");
            FlatgeobufSource source = new FlatgeobufSource();
            FlatgeobufFeatureType ft = (FlatgeobufFeatureType) parse(source, server.getURL(), "id", props);
            // The header through the block cache, then the whole index in one request
            assertEquals(2, server.gets.get());
            assertEquals(ft.fgb.geometryIndexSize, ft.fgb.index.nodes.byteSize());
            source.close();
        }
    }

    @Test
    public void testCloseFreesIndex() throws Exception {
        Properties props = new Properties();
        props.setProperty("collections.countries.index", "memory");
        FlatgeobufSource source = new FlatgeobufSource();
        FlatgeobufFeatureType ft = (FlatgeobufFeatureType) parse(source, "countries.fgb", "id", props);
        ft.fgb.index.nodes.get(ValueLayout.JAVA_BYTE, 0);
        source.close();
        assertThrows(IllegalStateException.class, () -> ft.fgb.index.nodes.get(ValueLayout.JAVA_BYTE, 0));
    }

    @Test
    public void testInvalidCacheSize() throws Exception {
        Properties props = new Properties();
        props.setProperty(FlatgeobufSource.PROP_CACHE_SIZE_MB, "64M");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> parse(new FlatgeobufSource(), "countries.fgb", "id", props));
        assertEquals("Invalid value for collections.countries.cacheSizeMB: 64M", e.getMessage());
    }

    @Test
    public void testSOZip() throws Exception {
        String zip = FlatgeobufTestUtil.getTestFile("countries.fgb.zip").toString();
        assertEquals("countries", parse("/vsizip/" + zip + "/countries.fgb", "id").getTitle());

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> parse("/vsizip/countries.fgb.zip/countries.fgb", "id"));
        assertEquals("Collection countries db: the archive path inside /vsizip/ must be absolute!", e.getMessage());

        e = assertThrows(IllegalArgumentException.class,
                () -> parse("/vsis3/bucket/countries.fgb", "id"));
        assertTrue(e.getMessage().startsWith("Collection countries db: Unsupported virtual file in /vsis3/bucket/countries.fgb"));
    }

    private static boolean isMapped(SimpleFeatureType ft) throws Exception {
        try (ByteReader reader = ((FlatgeobufFeatureType) ft).fgb.source.open()) {
            return reader.fetch(0L, 0) != null;
        }
    }

    private static SimpleFeatureType parse(String db, String idMapping) throws Exception {
        return parse(new FlatgeobufSource(), db, idMapping);
    }

    private static SimpleFeatureType parse(FlatgeobufSource source, String db, String idMapping) throws Exception {
        return parse(source, db, idMapping, new Properties());
    }

    private static SimpleFeatureType parse(FlatgeobufSource source, String db, String idMapping, Properties props) throws Exception {
        if (db != null) {
            props.setProperty("collections.countries.db", db);
        }
        props.setProperty("collections.countries.id.mapping", idMapping);
        // Relative db paths resolve against the directory of the config file
        Path cfgPath = FlatgeobufTestUtil.getTestFile("countries.fgb").resolveSibling("service.properties");
        return source.parse(new HakunaConfigParser(props), cfgPath, "countries", SRIDS);
    }

}
