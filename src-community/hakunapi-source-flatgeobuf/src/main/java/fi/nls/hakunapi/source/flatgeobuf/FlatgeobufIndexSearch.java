package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;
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
 *
 * The siblings a frame tests are contiguous in the file, so pushing a frame reads
 * them all at once into that level's slot of a node buffer, unless the file is
 * mapped. A buffer, not a cache: it holds only the frames of the current path.
 */
public class FlatgeobufIndexSearch {

    /**
     * Set on a hit whose bbox is inside the query envelope. Feature offsets are
     * file positions, a signed long, so the top bit is free.
     */
    public static final long CONTAINED = Long.MIN_VALUE;

    private static final int NODE_ITEM_LEN = FlatgeobufGeometryIndex.NODE_ITEM_LEN;
    private static final int NODE_OFFSET = 32;

    private final FlatgeobufReader reader;
    private final long indexStart;
    private final int nodeSize;
    private final long featuresStart;
    private final int[] levelBounds;
    private final NodeFilter filter;
    private final boolean mapped;
    // The whole file when mapped, else one slot of nodeSize items per level
    private final MemorySegment nodes;
    // Copy path only, a single child offset read by contain()
    private final MemorySegment scratch;

    // One frame per level: the nodes [framePos, frameEnd) of one parent at frameLevel
    private final int[] framePos;
    private final int[] frameEnd;
    private final int[] frameLevel;
    // Position in nodes of the item at index 0, so item pos is at frameBase + pos * NODE_ITEM_LEN
    private final long[] frameBase;
    private int depth;

    // Leaves [leafPos, leafEnd) of a node that is inside the query
    private int leafPos;
    private int leafEnd;

    public FlatgeobufIndexSearch(FlatgeobufReader reader, long indexStart, int numItems, int nodeSize, long featuresStart, Envelope rect) throws IOException {
        this.reader = reader;
        this.indexStart = indexStart;
        this.nodeSize = nodeSize;
        this.featuresStart = featuresStart;
        this.levelBounds = FlatgeobufGeometryIndex.generateLevelBounds(numItems, nodeSize);
        this.filter = new NodeFilter(rect);
        int levels = levelBounds.length;
        this.mapped = reader.file() != null;
        if (mapped) {
            this.nodes = reader.file();
            this.scratch = null;
        } else {
            this.nodes = reader.allocate((long) levels * nodeSize * NODE_ITEM_LEN);
            this.scratch = reader.allocate(Long.BYTES);
        }
        this.framePos = new int[levels];
        this.frameEnd = new int[levels];
        this.frameLevel = new int[levels];
        this.frameBase = new long[levels];
        push(0, levels - 1);
    }

    /**
     * @param buf receives feature offsets, CONTAINED set on hits inside the query
     * @param n maximum number of hits to write
     * @param stopAtContained return as soon as the search is inside a contained
     *        range, so that the caller can skipContained() it
     * @return number of hits written, 0 when done or stopped at a contained range
     */
    public int fill(long[] buf, int n, boolean stopAtContained) throws IOException {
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
            long item = frameBase[d] + (long) pos * NODE_ITEM_LEN;
            int test = filter.test(nodes, item);
            if (test == NodeFilter.DISJOINT) {
                continue;
            }
            long offset = nodes.get(FlatBuffers.LONG, item + NODE_OFFSET);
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

    private void push(int pos, int level) throws IOException {
        int end = Math.min(pos + nodeSize, levelBounds[level]);
        if (mapped) {
            frameBase[depth] = indexStart;
        } else {
            long slot = (long) depth * nodeSize * NODE_ITEM_LEN;
            reader.read(indexStart + (long) pos * NODE_ITEM_LEN, nodes, slot, (end - pos) * NODE_ITEM_LEN);
            frameBase[depth] = slot - (long) pos * NODE_ITEM_LEN;
        }
        framePos[depth] = pos;
        frameEnd[depth] = end;
        frameLevel[depth] = level;
        depth++;
    }

    /**
     * The leaves under a node are contiguous: follow the first child down for the
     * start and the last child down for the end, one node read per level each.
     */
    private void contain(int pos, int level) throws IOException {
        int first = pos;
        int last = pos;
        for (int l = level; l > 0; l--) {
            first = (int) childOffset(first);
            last = Math.min((int) childOffset(last) + nodeSize, levelBounds[l - 1]) - 1;
        }
        leafPos = first;
        leafEnd = last + 1;
    }

    private long childOffset(int pos) throws IOException {
        long off = indexStart + (long) pos * NODE_ITEM_LEN + NODE_OFFSET;
        if (mapped) {
            return nodes.get(FlatBuffers.LONG, off);
        }
        reader.read(off, scratch, 0L, Long.BYTES);
        return scratch.get(FlatBuffers.LONG, 0L);
    }

}
