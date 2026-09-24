package fi.nls.hakunapi.flatgeobuf;

import static org.junit.Assert.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.junit.BeforeClass;
import org.junit.Test;

import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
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
        Properties props = new Properties();
        props.setProperty("collections.countries.db", testDir.toAbsolutePath().toString());
        props.setProperty("collections.countries.srid.storage", "4326");
        props.setProperty("collections.countries.id.mapping", "id");
        HakunaConfigParser cfg = new HakunaConfigParser(props);
        mosaicFt = (FlatgeobufMosaicFeatureType) source.parse(cfg, testDir, "countries", new int[]{4326});

        mosaicProducer = new FlatgeobufMosaicFeatureProducer();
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
