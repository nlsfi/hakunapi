package fi.nls.hakunapi.source.flatgeobuf;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;

import org.locationtech.jts.geom.Envelope;

public class FlatgeobufGeometryIndex {

    // minX, minY, maxX, maxY, offset
    public static final int NODE_ITEM_LEN = 8 * 4 + 8;

    /**
     * Size of the packed Hilbert R-tree in bytes, see PackedRTree in
     * https://github.com/flatgeobuf/flatgeobuf/blob/master/src/ts/packedrtree.ts
     */
    public static long calcSize(int numItems, int nodeSize) {
        if (nodeSize < 2)
            throw new RuntimeException("Node size must be at least 2");
        if (numItems == 0)
            throw new RuntimeException("Number of items must be greater than 0");
        long n = numItems;
        long numNodes = n;
        do {
            n = (n + nodeSize - 1) / nodeSize;
            numNodes += n;
        } while (n != 1);
        return numNodes * NODE_ITEM_LEN;
    }

    static int[] generateLevelBounds(int numItems, int nodeSize) {
        if (nodeSize < 2)
            throw new RuntimeException("Node size must be at least 2");
        if (numItems == 0)
            throw new RuntimeException("Number of items must be greater than 0");

        // number of nodes per level in bottom-up order
        int n = numItems;
        int numNodes = n;
        ArrayList<Integer> levelNumNodes = new ArrayList<Integer>();
        levelNumNodes.add(n);
        do {
            n = (n + nodeSize - 1) / nodeSize;
            numNodes += n;
            levelNumNodes.add(n);
        } while (n != 1);

        // offsets per level in reversed storage order (top-down)
        ArrayList<Integer> levelOffsets = new ArrayList<Integer>();
        n = numNodes;
        for (int size : levelNumNodes)
            levelOffsets.add(n -= size);
        
        int[] levelBounds = new int[levelNumNodes.size()];
        // bounds per level in reversed storage order (top-down)
        for (int i = 0; i < levelNumNodes.size(); i++)
            levelBounds[i] = levelOffsets.get(i) + levelNumNodes.get(i);
        return levelBounds;
    }
    
    /**
     * Tests a node's bbox (minX, minY, maxX, maxY) against the query. Scalar on
     * purpose: a 4-lane Vector API compare measured slower, as most nodes are
     * rejected by the first comparison.
     */
    protected static class NodeFilter {

        public static final int DISJOINT = 0;
        public static final int INTERSECTS = 1;
        public static final int WITHIN = 2;

        private final double minX;
        private final double minY;
        private final double maxX;
        private final double maxY;

        public NodeFilter(Envelope rect) {
            this.minX = rect.getMinX();
            this.minY = rect.getMinY();
            this.maxX = rect.getMaxX();
            this.maxY = rect.getMaxY();
        }

        /**
         * @param pos position of the node's minX in seg
         * @return DISJOINT, INTERSECTS, or WITHIN when the node's bbox is inside the query
         */
        public int test(MemorySegment seg, long pos) {
            double nodeMinX = seg.get(FlatBuffers.DOUBLE, pos);
            double nodeMinY = seg.get(FlatBuffers.DOUBLE, pos + 8);
            double nodeMaxX = seg.get(FlatBuffers.DOUBLE, pos + 16);
            double nodeMaxY = seg.get(FlatBuffers.DOUBLE, pos + 24);
            if (maxX < nodeMinX || maxY < nodeMinY || minX > nodeMaxX || minY > nodeMaxY) {
                return DISJOINT;
            }
            if (minX <= nodeMinX && minY <= nodeMinY && maxX >= nodeMaxX && maxY >= nodeMaxY) {
                return WITHIN;
            }
            return INTERSECTS;
        }

    }

}
