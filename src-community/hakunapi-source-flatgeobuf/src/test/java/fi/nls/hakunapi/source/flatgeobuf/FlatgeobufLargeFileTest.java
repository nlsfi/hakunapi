package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;

import org.junit.Assume;
import org.junit.Test;
import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.projection.NOPProjectionTransformer;

/**
 * Reads past 2 GB and 4 GB file offsets. The file is far too large to commit, so the
 * test runs only where it exists: suo.fgb (8.6 GB, 1 421 671 features), the suo layer
 * of the NLS MTK topographic database GeoPackage, built with
 * ogr2ogr -f FlatGeobuf -dim XY -nlt POLYGON -lco SPATIAL_INDEX=YES suo.fgb mtkmaasto.gpkg suo
 * Looked up in ~/data/fgb, overridable with -Dfgb.testdata.dir.
 */
public class FlatgeobufLargeFileTest {

    private static final long FOUR_GB = 1L << 32;

    @Test
    public void testReadPastFourGigabytes() throws Exception {
        File dir = new File(System.getProperty("fgb.testdata.dir", System.getProperty("user.home") + "/data/fgb"));
        File suo = new File(dir, "suo.fgb");
        Assume.assumeTrue(suo.isFile());

        try (LargeFileMmap file = new LargeFileMmap(suo.toPath())) {
            Flatgeobuf fgb = new Flatgeobuf(file);
            assertTrue(fgb.fileSize > 2 * FOUR_GB);
            assertEquals(1_421_671L, fgb.meta.featuresCount());
            assertEquals(GeometryType.Polygon, fgb.meta.geometryType());
            assertEquals(3067, fgb.meta.srid());

            // Every feature through the index, the one furthest into the file is the last one
            long last = fgb.boundingBoxStream(fgb.meta.envelope()).max().getAsLong();
            assertTrue(last > 2 * FOUR_GB);
            // ... and its size prefix must end it exactly at EOF
            assertEquals(fgb.fileSize, last + 4 + Integer.toUnsignedLong(file.getInt(last)));

            // Read it through the value provider and find it again with its own bbox
            int[] indexMap = { 0 };
            FlatgeobufFeatureValueProvider provider = new FlatgeobufFeatureValueProvider(
                    fgb.meta.geometryType(), fgb.meta.srid(), fgb.meta.columns(), 3067, NOPProjectionTransformer.INSTANCE);
            MutableLong pos = new MutableLong();
            provider.setFeature(file.getBytes(last + 4, file.getInt(last), pos), pos.v);
            Envelope lastEnvelope = provider.getHakunaGeometry(0).toJTSGeometry().getEnvelopeInternal();
            assertTrue(fgb.meta.envelope().contains(lastEnvelope));

            int count = 0;
            try (FlatgeobufIndexedFeatureStream stream = new FlatgeobufIndexedFeatureStream(
                    fgb, lastEnvelope, 0, vp -> true, indexMap, 3067, NOPProjectionTransformer.INSTANCE)) {
                while (stream.hasNext()) {
                    ValueProvider vp = stream.next();
                    // The index only returns features whose bbox intersects the query
                    assertTrue(lastEnvelope.intersects(vp.getHakunaGeometry(0).toJTSGeometry().getEnvelopeInternal()));
                    count++;
                }
            }
            assertTrue(count >= 1);
        }
    }

}
