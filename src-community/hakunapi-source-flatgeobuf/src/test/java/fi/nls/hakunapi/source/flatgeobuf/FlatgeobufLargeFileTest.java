package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import org.junit.Assume;
import org.junit.Test;
import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.bytes.ByteReader;
import fi.nls.hakunapi.bytes.ByteSource;
import fi.nls.hakunapi.bytes.ByteSources;
import fi.nls.hakunapi.bytes.ByteSources.Mode;
import fi.nls.hakunapi.bytes.ByteWindow;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.param.LimitParam;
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

        // Past 4 GB in place, and copied
        for (Mode mode : new Mode[] { Mode.MMAP, Mode.PREAD }) {
            readPastFourGigabytes(suo, mode);
        }
    }

    private static void readPastFourGigabytes(File suo, Mode mode) throws Exception {
        try (ByteSource file = ByteSources.open(suo.getPath(), 0, mode);
                ByteReader reader = file.open();
                Arena arena = Arena.ofConfined()) {
            Flatgeobuf fgb = new Flatgeobuf(file);
            assertTrue(fgb.fileSize > 2 * FOUR_GB);
            assertEquals(1_421_671L, fgb.header.featuresCount());
            assertEquals(GeometryType.Polygon, fgb.header.geometryType());
            assertEquals(3067, fgb.header.srid());

            // Every feature through the index, the one furthest into the file is the last one
            long last = 0;
            long lastEnd = 0;
            FlatgeobufIndexSearch search = fgb.search(reader, arena, fgb.header.envelope());
            long[] buf = new long[1024];
            long[] ends = new long[1024];
            for (int n; (n = search.fill(buf, ends, buf.length, false)) > 0;) {
                for (int i = 0; i < n; i++) {
                    long start = buf[i] & ~FlatgeobufIndexSearch.CONTAINED;
                    if (start > last) {
                        last = start;
                        lastEnd = ends[i];
                    }
                }
            }
            assertTrue(last > 2 * FOUR_GB);
            assertEquals(fgb.fileSize, lastEnd);
            // ... and its size prefix must end it exactly at EOF
            ByteWindow w = new ByteWindow(reader, arena, 4096, 4096);
            long pos = fgb.feature(w, last, 0L);
            MemorySegment seg = w.segment();
            assertEquals(fgb.fileSize, last + 4 + Integer.toUnsignedLong(seg.get(FlatBuffers.INT, pos - 4)));

            // Read it through the value provider and find it again with its own bbox
            int[] indexMap = { 0 };
            FlatgeobufFeatureValueProvider provider = new FlatgeobufFeatureValueProvider(
                    fgb.header.geometryType(), fgb.header.srid(), fgb.header.columns(), 3067, NOPProjectionTransformer.INSTANCE);
            provider.setFeature(seg, pos);
            Envelope lastEnvelope = provider.getHakunaGeometry(0).toJTSGeometry().getEnvelopeInternal();
            assertTrue(fgb.header.envelope().contains(lastEnvelope));

            int count = 0;
            try (FlatgeobufIndexedFeatureStream stream = new FlatgeobufIndexedFeatureStream(
                    fgb, lastEnvelope, 0, LimitParam.UNLIMITED, null, null, indexMap, 3067, NOPProjectionTransformer.INSTANCE)) {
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

    @Test
    public void testSameHitsAsBeforeBatching() throws Exception {
        File dir = new File(System.getProperty("fgb.testdata.dir", System.getProperty("user.home") + "/data/fgb"));
        File rakennus = new File(dir, "rakennus.fgb");
        Assume.assumeTrue(rakennus.isFile());

        try (ByteSource file = ByteSources.open(rakennus.getPath(), 0, Mode.PREAD);
                ByteReader reader = file.open();
                Arena arena = Arena.ofConfined()) {
            Flatgeobuf fgb = new Flatgeobuf(file);
            // 100 km square around Helsinki, pinned from the one-hit-at-a-time search (6271716)
            FlatgeobufIndexSearch search = fgb.search(reader, arena, new Envelope(335000, 435000, 6622000, 6722000));
            long[] buf = new long[1000];
            long[] ends = new long[1000];
            long count = 0;
            long sum = 0;
            long xor = 0;
            long prev = -1;
            for (int n; (n = search.fill(buf, ends, buf.length, false)) > 0;) {
                for (int i = 0; i < n; i++) {
                    long off = buf[i] & ~FlatgeobufIndexSearch.CONTAINED;
                    // Leaf order is file order
                    assertTrue(off > prev);
                    prev = off;
                    count++;
                    sum += off;
                    xor ^= off * 0x9E3779B97F4A7C15L;
                }
            }
            assertEquals(455760L, count);
            assertEquals(511701932822480L, sum);
            assertEquals(0xfe15537033e49020L, xor);
        }
    }

}
