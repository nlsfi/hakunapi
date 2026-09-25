package fi.nls.hakunapi.source.flatgeobuf;

import java.lang.foreign.MemorySegment;

import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.source.flatgeobuf.FlatgeobufGeometryIndex.NodeFilter;

/**
 * Resumable search of the packed Hilbert R-tree: each fill() continues where the
 * previous one stopped and writes at most n hits, so the index can be walked in
 * batches that alternate with reading the features.
 *
 * The walk is a forward depth-first search, so hits come in leaf order, which is
 * the order of the features in the file.
 *
 * A node whose bbox is inside the query covers a contiguous range of leaves.
 * That range is emitted without testing its nodes, and can be skipped without
 * reading them at all, see skipContained().
 */
public class FlatgeobufIndexSearch {

    /**
     * Set on a hit whose bbox is inside the query envelope. Feature offsets are
     * file positions, a signed long, so the top bit is free.
     */
    public static final long CONTAINED = Long.MIN_VALUE;

    private static final int NODE_ITEM_LEN = FlatgeobufGeometryIndex.NODE_ITEM_LEN;
    private static final int NODE_OFFSET = 32;

    private final LargeFile file;
    private final long indexStart;
    private final int nodeSize;
    private final long featuresStart;
    private final int[] levelBounds;
    private final NodeFilter filter;
    private final MutableLong nodePos;

    // One frame per level: the nodes [framePos, frameEnd) of one parent at frameLevel
    private final int[] framePos;
    private final int[] frameEnd;
    private final int[] frameLevel;
    private int depth;

    // Leaves [leafPos, leafEnd) of a node that is inside the query
    private int leafPos;
    private int leafEnd;

    public FlatgeobufIndexSearch(LargeFile file, long indexStart, int numItems, int nodeSize, long featuresStart, Envelope rect) {
        this.file = file;
        this.indexStart = indexStart;
        this.nodeSize = nodeSize;
        this.featuresStart = featuresStart;
        this.levelBounds = FlatgeobufGeometryIndex.generateLevelBounds(numItems, nodeSize);
        this.filter = FlatgeobufGeometryIndex.getNodeFilter(rect);
        this.nodePos = new MutableLong();
        int levels = levelBounds.length;
        this.framePos = new int[levels];
        this.frameEnd = new int[levels];
        this.frameLevel = new int[levels];
        push(0, levels - 1);
    }

    /**
     * @param buf receives feature offsets, CONTAINED set on hits inside the query
     * @param n maximum number of hits to write
     * @param stopAtContained return as soon as the search is inside a contained
     *        range, so that the caller can skipContained() it
     * @return number of hits written, 0 when done or stopped at a contained range
     */
    public int fill(long[] buf, int n, boolean stopAtContained) {
        int i = 0;
        while (i < n) {
            if (leafPos < leafEnd) {
                if (stopAtContained) {
                    break;
                }
                buf[i++] = (featuresStart + childOffset(leafPos++)) | CONTAINED;
                continue;
            }
            if (depth == 0) {
                break;
            }
            int d = depth - 1;
            int pos = framePos[d];
            if (pos == frameEnd[d]) {
                depth--;
                continue;
            }
            framePos[d] = pos + 1;
            int level = frameLevel[d];
            MemorySegment seg = file.getBytes(indexStart + (long) pos * NODE_ITEM_LEN, NODE_ITEM_LEN, nodePos);
            int test = filter.test(seg, nodePos.v);
            if (test == NodeFilter.DISJOINT) {
                continue;
            }
            long offset = seg.get(FlatBuffers.LONG, nodePos.v + NODE_OFFSET);
            if (level == 0) {
                buf[i++] = test == NodeFilter.WITHIN ? (featuresStart + offset) | CONTAINED : featuresStart + offset;
            } else if (test == NodeFilter.WITHIN) {
                contain(pos, level);
            } else {
                push((int) offset, level - 1);
            }
        }
        return i;
    }

    /**
     * Drops up to max leaves of the current contained range without reading them.
     * @return number of leaves dropped, 0 when not inside a contained range
     */
    public long skipContained(long max) {
        long k = Math.min(max, leafEnd - leafPos);
        leafPos += (int) k;
        return k;
    }

    public boolean isDone() {
        return depth == 0 && leafPos == leafEnd;
    }

    private void push(int pos, int level) {
        framePos[depth] = pos;
        frameEnd[depth] = Math.min(pos + nodeSize, levelBounds[level]);
        frameLevel[depth] = level;
        depth++;
    }

    /**
     * The leaves under a node are contiguous: follow the first child down for the
     * start and the last child down for the end, one node read per level each.
     */
    private void contain(int pos, int level) {
        int first = pos;
        int last = pos;
        for (int l = level; l > 0; l--) {
            first = (int) childOffset(first);
            last = Math.min((int) childOffset(last) + nodeSize, levelBounds[l - 1]) - 1;
        }
        leafPos = first;
        leafEnd = last + 1;
    }

    private long childOffset(int pos) {
        return file.getLong(indexStart + (long) pos * NODE_ITEM_LEN + NODE_OFFSET);
    }

}
