package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.lang.foreign.MemorySegment;

import org.junit.Test;
import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.source.flatgeobuf.FlatgeobufGeometryIndex.NodeFilter;

public class FlatgeobufGeometryIndexTest {

    @Test
    public void testNodeFilterAgainstJTS() throws Exception {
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
                NodeFilter filter = new NodeFilter(query);
                for (long i = 0; i < numNodes; i++) {
                    long offset = fgb.meta.offset() + i * FlatgeobufGeometryIndex.NODE_ITEM_LEN;
                    MemorySegment seg = file.getBytes(offset, FlatgeobufGeometryIndex.NODE_ITEM_LEN, pos);
                    Envelope node = new Envelope(seg.get(FlatBuffers.DOUBLE, pos.v), seg.get(FlatBuffers.DOUBLE, pos.v + 16),
                            seg.get(FlatBuffers.DOUBLE, pos.v + 8), seg.get(FlatBuffers.DOUBLE, pos.v + 24));
                    int expected = !query.intersects(node) ? NodeFilter.DISJOINT
                            : query.covers(node) ? NodeFilter.WITHIN
                            : NodeFilter.INTERSECTS;
                    assertEquals(expected, filter.test(seg, pos.v));
                    counts[expected]++;
                }
            }
            // Every outcome was exercised
            assertTrue(counts[NodeFilter.DISJOINT] > 0);
            assertTrue(counts[NodeFilter.INTERSECTS] > 0);
            assertTrue(counts[NodeFilter.WITHIN] > 0);
        }
    }

    @Test
    public void testNodeFilterEdgeCases() throws Exception {
        NodeFilter filter = new NodeFilter(new Envelope(0, 10, 0, 10));
        // Touching the query's edge or corner intersects, the bbox is closed
        assertEquals(NodeFilter.INTERSECTS, test(filter, 10, 2, 12, 4));
        assertEquals(NodeFilter.INTERSECTS, test(filter, -2, -2, 0, 0));
        assertEquals(NodeFilter.DISJOINT, test(filter, 10.000001, 2, 12, 4));
        // The query itself and a node on its boundary are within
        assertEquals(NodeFilter.WITHIN, test(filter, 0, 0, 10, 10));
        assertEquals(NodeFilter.WITHIN, test(filter, 10, 0, 10, 10));
        // Zero-area nodes: a point, a line
        assertEquals(NodeFilter.WITHIN, test(filter, 5, 5, 5, 5));
        assertEquals(NodeFilter.INTERSECTS, test(filter, 5, -5, 5, 5));
        assertEquals(NodeFilter.DISJOINT, test(filter, 11, 11, 11, 11));
        // An empty bbox (min > max) meets nothing
        assertEquals(NodeFilter.DISJOINT, test(filter, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY));
        // NaN is not rejected, the node is descended into but never taken as contained
        assertEquals(NodeFilter.INTERSECTS, test(filter, Double.NaN, Double.NaN, Double.NaN, Double.NaN));
        assertEquals(NodeFilter.INTERSECTS, test(filter, 1, Double.NaN, 2, 2));

        // Zero-area query: a point
        filter = new NodeFilter(new Envelope(5, 5, 5, 5));
        assertEquals(NodeFilter.INTERSECTS, test(filter, 0, 0, 10, 10));
        assertEquals(NodeFilter.INTERSECTS, test(filter, 5, 0, 10, 5));
        assertEquals(NodeFilter.WITHIN, test(filter, 5, 5, 5, 5));
        assertEquals(NodeFilter.DISJOINT, test(filter, 6, 0, 10, 10));
    }

    private static int test(NodeFilter filter, double minX, double minY, double maxX, double maxY) {
        MemorySegment seg = MemorySegment.ofArray(new byte[8 + FlatgeobufGeometryIndex.NODE_ITEM_LEN]);
        // Not at 0, as nodes sit anywhere in a page or a mapping
        long pos = 8;
        seg.set(FlatBuffers.DOUBLE, pos, minX);
        seg.set(FlatBuffers.DOUBLE, pos + 8, minY);
        seg.set(FlatBuffers.DOUBLE, pos + 16, maxX);
        seg.set(FlatBuffers.DOUBLE, pos + 24, maxY);
        return filter.test(seg, pos);
    }

}
