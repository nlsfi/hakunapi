package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.lang.foreign.MemorySegment;

import org.junit.Test;
import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.source.flatgeobuf.FlatgeobufGeometryIndex.NodeFilter;

public class FlatgeobufGeometryIndexTest {

    @Test
    public void testVectorAndScalarNodeFiltersAgree() throws Exception {
        // Surefire runs with the incubator module, so both filters can be compared
        assertTrue(VectorNodeFilter.isSupported());
        Envelope[] queries = {
                new Envelope(-10, 40, 35, 70),
                new Envelope(24, 26, 60, 62),
                new Envelope(-180, 180, -90, 90),
                new Envelope(0, 0, 0, 0),
                new Envelope(170, 180, -90, -80),
        };
        try (LargeFileMmap file = new LargeFileMmap(FlatgeobufTestUtil.getTestFile("countries.fgb"))) {
            Flatgeobuf fgb = new Flatgeobuf(file);
            long numNodes = fgb.geometryIndexSize / FlatgeobufGeometryIndex.NODE_ITEM_LEN;
            MutableLong pos = new MutableLong();
            int[] counts = new int[3];
            for (Envelope query : queries) {
                NodeFilter scalar = new FlatgeobufGeometryIndex.ScalarNodeFilter(query);
                NodeFilter vector = new VectorNodeFilter(query);
                for (long i = 0; i < numNodes; i++) {
                    long offset = fgb.meta.offset() + i * FlatgeobufGeometryIndex.NODE_ITEM_LEN;
                    MemorySegment seg = file.getBytes(offset, FlatgeobufGeometryIndex.NODE_ITEM_LEN, pos);
                    int expected = scalar.test(seg, pos.v);
                    assertEquals(expected, vector.test(seg, pos.v));
                    counts[expected]++;
                }
            }
            // Every outcome was exercised
            assertTrue(counts[NodeFilter.DISJOINT] > 0);
            assertTrue(counts[NodeFilter.INTERSECTS] > 0);
            assertTrue(counts[NodeFilter.WITHIN] > 0);
        }
    }

}
