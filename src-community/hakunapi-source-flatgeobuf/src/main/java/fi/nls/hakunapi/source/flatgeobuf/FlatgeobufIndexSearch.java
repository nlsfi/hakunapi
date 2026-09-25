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
 * Unless the file is mapped or the index is in memory, nodes are read into a
 * window per level. The walk
 * visits each level's nodes in ascending order, so one read of a window serves the
 * frames after it too. Only the deepest frame is walked and the levels below it
 * have none, so contain() can use their windows.
 */
public class FlatgeobufIndexSearch {

    /**
     * Set on a hit whose bbox is inside the query envelope. Feature offsets are
     * file positions, a signed long, so the top bit is free.
     */
    public static final long CONTAINED = Long.MIN_VALUE;

    /**
     * Bytes read at a time per level on the copy path
     */
    public static final int WINDOW = 16 * 1024;

    private static final int NODE_ITEM_LEN = FlatgeobufGeometryIndex.NODE_ITEM_LEN;
    private static final int NODE_OFFSET = 32;

    private final FlatgeobufReader reader;
    private final long indexStart;
    private final int nodeSize;
    private final long featuresStart;
    private final int[] levelBounds;
    private final NodeFilter filter;
    // nodes holds the whole index, from nodesStart: the mapped file or the copy in memory
    private final boolean inPlace;
    private final long nodesStart;
    // In place, or else one window per level
    private final MemorySegment nodes;
    // Copy path: level's window holds windowItems[level] items from windowOffset[level]
    // in nodes, currently the items [windowPos, windowEnd)
    private final int[] windowItems;
    private final long[] windowOffset;
    private final int[] windowPos;
    private final int[] windowEnd;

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

    /**
     * @param index the index in memory, or null to read it through reader
     */
    public FlatgeobufIndexSearch(FlatgeobufReader reader, FlatgeobufMemoryIndex index, long indexStart, int numItems, int nodeSize, long featuresStart, Envelope rect) throws IOException {
        this.reader = reader;
        this.indexStart = indexStart;
        this.nodeSize = nodeSize;
        this.featuresStart = featuresStart;
        this.levelBounds = FlatgeobufGeometryIndex.generateLevelBounds(numItems, nodeSize);
        this.filter = new NodeFilter(rect);
        int levels = levelBounds.length;
        this.inPlace = index != null || reader.file() != null;
        if (inPlace) {
            this.nodes = index != null ? index.nodes : reader.file();
            this.nodesStart = index != null ? 0L : indexStart;
            this.windowItems = null;
            this.windowOffset = null;
            this.windowPos = null;
            this.windowEnd = null;
        } else {
            // A frame must fit in a window; the levels near the root are smaller than one
            this.windowItems = new int[levels];
            this.windowOffset = new long[levels];
            long bytes = 0;
            for (int l = 0; l < levels; l++) {
                int levelItems = levelBounds[l] - (l == levels - 1 ? 0 : levelBounds[l + 1]);
                windowItems[l] = Math.min(levelItems, Math.max(nodeSize, WINDOW / NODE_ITEM_LEN));
                windowOffset[l] = bytes;
                bytes += (long) windowItems[l] * NODE_ITEM_LEN;
            }
            this.nodes = reader.allocate(bytes);
            this.nodesStart = 0L;
            this.windowPos = new int[levels];
            this.windowEnd = new int[levels];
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
                buf[i++] = (featuresStart + childOffset(leafPos++, 0)) | CONTAINED;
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
        frameBase[depth] = base(level, pos, end);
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
            first = (int) childOffset(first, l);
            last = Math.min((int) childOffset(last, l) + nodeSize, levelBounds[l - 1]) - 1;
        }
        leafPos = first;
        leafEnd = last + 1;
    }

    private long childOffset(int pos, int level) throws IOException {
        return nodes.get(FlatBuffers.LONG, base(level, pos, pos + 1) + (long) pos * NODE_ITEM_LEN + NODE_OFFSET);
    }

    /**
     * Makes the items [pos, end) of level readable in nodes.
     * @return position in nodes of item 0, so item pos is at base + pos * NODE_ITEM_LEN
     */
    private long base(int level, int pos, int end) throws IOException {
        if (inPlace) {
            return nodesStart;
        }
        if (pos < windowPos[level] || end > windowEnd[level]) {
            int windowEnd = Math.min(pos + windowItems[level], levelBounds[level]);
            reader.read(indexStart + (long) pos * NODE_ITEM_LEN, nodes, windowOffset[level], (windowEnd - pos) * NODE_ITEM_LEN);
            this.windowPos[level] = pos;
            this.windowEnd[level] = windowEnd;
        }
        return windowOffset[level] - (long) windowPos[level] * NODE_ITEM_LEN;
    }

}
