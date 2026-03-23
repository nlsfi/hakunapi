package fi.nls.hakunapi.flatgeobuf;

import static org.junit.Assert.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.BeforeClass;
import org.junit.Test;

import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;

public class FlatgeobufMosaicFeatureProducerTest {

    private static FlatgeobufMosaicFeatureType mosaicFt;
    private static FlatgeobufMosaicFeatureProducer mosaicProducer;

    @BeforeClass
    public static void setup() throws Exception {
        // Create a temporary directory and copy test files
        Path testDir = Files.createTempDirectory("mosaic-test");

        Path africaSource = FlatgeobufTestUtil.getTestFile("africa.fgb");
        Path europeSource = FlatgeobufTestUtil.getTestFile("europe.fgb");
        Path africaDest = testDir.resolve("africa.fgb");
        Path europeDest = testDir.resolve("europe.fgb");

        Files.copy(africaSource, africaDest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files.copy(europeSource, europeDest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);

        // Use FlatgeobufSource to parse the mosaic directory
        FlatgeobufSource source = new FlatgeobufSource();
        MockConfigParser cfg = new MockConfigParser(testDir);
        mosaicFt = (FlatgeobufMosaicFeatureType) source.parse(cfg, testDir, "countries", new int[]{4326});

        mosaicProducer = new FlatgeobufMosaicFeatureProducer();
    }

    private static class MockConfigParser extends fi.nls.hakunapi.core.config.HakunaConfigParser {
        private final Path testDir;

        public MockConfigParser(Path testDir) {
            this.testDir = testDir;
        }

        @Override
        public String get(String key, String defaultValue) {
            if (key.equals("collections.countries.srid.storage")) {
                return "4326";
            }
            return defaultValue;
        }

        @Override
        public String getRequired(String key) {
            if (key.equals("collections.countries.id.mapping")) {
                return "id";
            }
            throw new IllegalArgumentException("Unknown config key: " + key);
        }

        @Override
        public String get(String key) {
            if (key.equals("collections.countries.db")) {
                return testDir.toAbsolutePath().toString();
            }
            return null;
        }
    }

    @Test
    public void testMosaicGetNumberMatched() throws Exception {
        GetFeatureRequest request = new GetFeatureRequest();
        GetFeatureCollection collection = new GetFeatureCollection(mosaicFt);

        int count = mosaicProducer.getNumberMatched(request, collection);

        // Africa has ~54 countries, Europe has ~44 countries
        // Together they should be ~98 out of 179 total countries
        assertEquals(98, count);
    }

    @Test
    public void testMosaicGetFeatures() throws Exception {
        GetFeatureRequest request = new GetFeatureRequest();
        request.setSRID(4326);
        GetFeatureCollection collection = new GetFeatureCollection(mosaicFt);

        FeatureStream stream = mosaicProducer.getFeatures(request, collection);

        int count = 0;
        try {
            while (stream.hasNext()) {
                stream.next();
                count++;
            }
        } finally {
            stream.close();
        }

        assertEquals(98, count);
    }

}
