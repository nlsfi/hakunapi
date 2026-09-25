package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import fi.nls.hakunapi.bytes.ByteSource;
import fi.nls.hakunapi.bytes.MappedFile;
import fi.nls.hakunapi.bytes.PreadFile;

public class FlatgeobufHeaderTest {

    @Test
    public void testReadCountries() throws Exception {
        // Expected values from ogrinfo -so countries.fgb
        try (ByteSource pread = new PreadFile(FlatgeobufTestUtil.getTestFile("countries.fgb"));
                ByteSource mapped = new MappedFile(FlatgeobufTestUtil.getTestFile("countries.fgb"))) {
            // Copied, and read in place
            assertEquals(FlatgeobufHeader.read(mapped), FlatgeobufHeader.read(pread));
            FlatgeobufHeader header = FlatgeobufHeader.read(pread);
            assertEquals("countries", header.name());
            assertEquals(GeometryType.MultiPolygon, header.geometryType());
            assertEquals(179L, header.featuresCount());
            assertEquals(16, header.indexNodeSize());
            assertEquals(4326, header.srid());
            assertEquals(-180.0, header.envelope().getMinX(), 1e-6);
            assertEquals(-85.609038, header.envelope().getMinY(), 1e-6);
            assertEquals(180.0, header.envelope().getMaxX(), 1e-6);
            assertEquals(83.645130, header.envelope().getMaxY(), 1e-6);

            assertEquals(2, header.columns().size());
            assertEquals("id", header.columns().get(0).name());
            assertEquals(ColumnType.String, header.columns().get(0).type());
            assertEquals("name", header.columns().get(1).name());
            assertEquals(ColumnType.String, header.columns().get(1).type());
        }
    }

    @Test
    public void testCalcSize() throws Exception {
        // 179 leaves, 12 + 1 inner nodes with node size 16
        assertEquals((179 + 12 + 1) * FlatgeobufGeometryIndex.NODE_ITEM_LEN, FlatgeobufGeometryIndex.calcSize(179, 16));
        // More items than the 2^24 the library used to reject
        long n = 20_000_000;
        long numNodes = n + 1_250_000 + 78_125 + 4_883 + 306 + 20 + 2 + 1;
        assertEquals(numNodes * FlatgeobufGeometryIndex.NODE_ITEM_LEN, FlatgeobufGeometryIndex.calcSize((int) n, 16));
    }

}
