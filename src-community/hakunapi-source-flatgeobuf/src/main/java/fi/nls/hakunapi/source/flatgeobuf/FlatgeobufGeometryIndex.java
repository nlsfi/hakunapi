package fi.nls.hakunapi.source.flatgeobuf;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Spliterator;
import java.util.function.LongConsumer;
import java.util.stream.LongStream;
import java.util.stream.StreamSupport;

import org.locationtech.jts.geom.Envelope;

public class FlatgeobufGeometryIndex {

    // minX, minY, maxX, maxY, offset
    public static final int NODE_ITEM_LEN = 8 * 4 + 8;

    private static final boolean VECTOR = isVectorAvailable();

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

    /**
     * The Vector API is an incubator module, present only when the JVM runs with
     * --add-modules jdk.incubator.vector. VectorNodeFilter must not be touched
     * before this check, loading it without the module fails.
     */
    private static boolean isVectorAvailable() {
        return ModuleLayer.boot().findModule("jdk.incubator.vector").isPresent()
                && VectorNodeFilter.isSupported();
    }

    protected static NodeFilter getNodeFilter(Envelope rect) {
        return VECTOR ? new VectorNodeFilter(rect) : new ScalarNodeFilter(rect);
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
    
    public static LongStream bboxStream(LargeFile file, long start, int numItems, int nodeSize, Envelope rect) {
        NodeFilter filter = getNodeFilter(rect);
        MutableLong nodePos = new MutableLong();
        int[] levelBounds = generateLevelBounds(numItems, nodeSize);
        int numNodes = levelBounds[0];

        IntPairStack queue = new IntPairStack();
        queue.add(0,  levelBounds.length - 1);
        
        LongQueue buf = new LongQueue();
        
        Spliterator.OfLong spliterator = new Spliterator.OfLong() {

            @Override
            public long estimateSize() {
                return Long.MAX_VALUE;
            }

            @Override
            public int characteristics() {
                return DISTINCT | IMMUTABLE | NONNULL;
            }

            @Override
            public OfLong trySplit() {
                return null;
            }

            @Override
            public boolean tryAdvance(LongConsumer action) {
                if (!buf.isEmpty()) {
                    action.accept(buf.pop());
                    return true;
                }
                buf.clear();
                if (queue.isEmpty()) {
                    return false;
                }
                int level = queue.pop();
                int nodeIndex = queue.pop();
                boolean isLeafNode = nodeIndex >= numNodes - numItems;
                // find the end index of the node
                int levelEnd = levelBounds[level];
                int end = Math.min(nodeIndex + nodeSize, levelEnd);
                // search through child nodes
                for (int pos = nodeIndex; pos < end; pos++) {
                    long offset = start + (long) pos * NODE_ITEM_LEN;
                    MemorySegment seg = file.getBytes(offset, NODE_ITEM_LEN, nodePos);
                    int test = filter.test(seg, nodePos.v);
                    if (test == NodeFilter.DISJOINT) {
                        continue;
                    }
                    long indexOffset = seg.get(FlatBuffers.LONG, nodePos.v + 32);
                    if (isLeafNode) {
                        buf.add(indexOffset);
                    } else if (test == NodeFilter.WITHIN) {
                        all(file, start, numItems, nodeSize, levelBounds, (int) indexOffset, level - 1, buf::add);
                    } else {
                        queue.add((int) indexOffset, level - 1);
                    }
                }
                return tryAdvance(action);
            }
            
            @Override
            public void forEachRemaining(LongConsumer action) {
                if (!buf.isEmpty()) {
                    action.accept(buf.pop());
                }
                while (!queue.isEmpty()) {
                    int level = queue.pop();
                    int nodeIndex = queue.pop();
                    boolean isLeafNode = nodeIndex >= numNodes - numItems;
                    // find the end index of the node
                    int levelEnd = levelBounds[level];
                    int end = Math.min(nodeIndex + nodeSize, levelEnd);
                    // search through child nodes
                    for (int pos = nodeIndex; pos < end; pos++) {
                        long offset = start + (long) pos * NODE_ITEM_LEN;
                        MemorySegment seg = file.getBytes(offset, NODE_ITEM_LEN, nodePos);
                        int test = filter.test(seg, nodePos.v);
                        if (test == NodeFilter.DISJOINT) {
                            continue;
                        }
                        long indexOffset = seg.get(FlatBuffers.LONG, nodePos.v + 32);
                        if (isLeafNode) {
                            action.accept(indexOffset);
                        } else if (test == NodeFilter.WITHIN) {
                            all(file, start, numItems, nodeSize, levelBounds, (int) indexOffset, level - 1, action);
                        } else {
                            queue.add((int) indexOffset, level - 1);
                        }
                    }
                }
            }
            
        };
        return StreamSupport.longStream(spliterator, false);
    }

    private static void all(LargeFile file, long start, int numItems, int nodeSize, int[] levelBounds, int nodeIndex, int level, LongConsumer consumer) {
        int numNodes = levelBounds[0];
        
        IntPairStack queue = new IntPairStack();
        queue.add(nodeIndex, level);

        while (!queue.isEmpty()) {
            level = queue.pop();
            nodeIndex = queue.pop();
            boolean isLeafNode = nodeIndex >= numNodes - numItems;
            int levelEnd = levelBounds[level];
            int end = Math.min(nodeIndex + nodeSize, levelEnd);
            for (int pos = nodeIndex; pos < end; pos++) {
                long offset = start + (long) pos * NODE_ITEM_LEN;
                long indexOffset = file.getLong(offset + 32);
                if (isLeafNode) {
                    consumer.accept(indexOffset);
                } else {
                    queue.add((int) indexOffset, level - 1);
                }
            }
        }
    }
    
    protected interface NodeFilter {

        public static final int DISJOINT = 0;
        public static final int INTERSECTS = 1;
        public static final int WITHIN = 2;

        /**
         * @param pos position of the node's minX in seg
         * @return DISJOINT, INTERSECTS, or WITHIN when the node's bbox is inside the query
         */
        public int test(MemorySegment seg, long pos);

    }

    protected static class ScalarNodeFilter implements NodeFilter {

        private final double minX;
        private final double minY;
        private final double maxX;
        private final double maxY;

        public ScalarNodeFilter(Envelope rect) {
            this.minX = rect.getMinX();
            this.minY = rect.getMinY();
            this.maxX = rect.getMaxX();
            this.maxY = rect.getMaxY();
        }

        @Override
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

    private static class LongQueue {
        
        private int read;
        private int write;
        private long[] arr = new long[16];
        
        public void add(long v) {
            if (write == arr.length) {
                arr = Arrays.copyOf(arr, write * 2);
            }
            arr[write++] = v;
        }
        
        public boolean isEmpty() {
            return read == write;
        }
        
        public long pop() {
            return arr[read++];
        }
        
        public void clear() {
            read = write = 0;
        }
        
    }
    
    private static class IntPairStack {
        
        private int n;
        private int[] arr = new int[16];
        
        public void add(int a, int b) {
            if (n == arr.length) {
                arr = Arrays.copyOf(arr, n * 2);
            }
            arr[n++] = a;
            arr[n++] = b;
        }
        
        public boolean isEmpty() {
            return n == 0;
        }
        
        public int pop() {
            return arr[--n];
        }
        
    }

}
