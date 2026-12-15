package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.bytes.ByteReader;
import fi.nls.hakunapi.bytes.ByteWindow;
import fi.nls.hakunapi.source.flatgeobuf.FlatgeobufGeometryIndex.NodeFilter;

/**
 * Resumable search of the packed Hilbert R-tree: each fill() continues where the
 * previous one stopped and writes at most n hits, so the index can be walked in
 * batches that alternate with reading the features.
 *
 * The walk is a forward depth-first search, so hits come in leaf order, which is
 * the order of the features in the file. A feature ends where the next leaf's
 * begins, so each hit comes with its end.
 *
 * A node whose bbox is inside the query covers a contiguous range of leaves.
 * That range is emitted without testing its nodes, and can be skipped without
 * reading them at all, see skipContained().
 *
 * Nodes are read through a window per level (in place when the file is mapped or
 * the index is in memory). The walk visits each level's nodes in ascending order,
 * so one read of a window serves the frames after it too. Only the deepest frame
 * is walked and the levels below it have none, so contain() can use their windows.
 */
public class FlatgeobufIndexSearch {

    /**
     * Set on a hit whose bbox is inside the query envelope. Feature offsets are
     * file positions, a signed long, so the top bit is free.
     */
    public static final long CONTAINED = Long.MIN_VALUE;

    /**
     * Read-ahead of a level's window, see ByteWindow, capped at the level's size.
     * Fixed: over HTTP a growing read-ahead read more bytes than the requests it saved
     * were worth.
     */
    public static final int MIN_READ = 64 * 1024;
    public static final int MAX_READ = 64 * 1024;

    private static final int NODE_ITEM_LEN = FlatgeobufGeometryIndex.NODE_ITEM_LEN;
    private static final int NODE_OFFSET = 32;

    private final long nodesStart;
    private final int nodeSize;
    private final long featuresStart;
    private final long featuresEnd;
    private final int[] levelBounds;
    private final NodeFilter filter;
    // A window per level, null when mapped
    private final ByteWindow[] windows;
    // The whole index when the reader maps it, else null. Read directly, not through
    // the frames' segments, so that the JIT checks one segment instead of one per access
    private final MemorySegment mapped;

    // One frame per level: the nodes [framePos, frameEnd) of one parent at frameLevel
    private final int[] framePos;
    private final int[] frameEnd;
    private final int[] frameLevel;
    // The frame's segment, and the position in it of the level's item 0, so item pos
    // is at frameBase + pos * NODE_ITEM_LEN
    private final MemorySegment[] frameNodes;
    private final long[] frameBase;
    private int depth;

    // Leaves [leafPos, leafEnd) of a node that is inside the query
    private int leafPos;
    private int leafEnd;

    /**
     * @param reader reads the index, item 0 at nodesStart
     * @param arena the windows' buffers are allocated from it, null will do when the
     *        reader maps the index
     * @param featuresEnd where the last feature ends
     */
    public FlatgeobufIndexSearch(ByteReader reader, Arena arena, long nodesStart, int numItems, int nodeSize,
            long featuresStart, long featuresEnd, Envelope rect) throws IOException {
        this.nodesStart = nodesStart;
        this.nodeSize = nodeSize;
        this.featuresStart = featuresStart;
        this.featuresEnd = featuresEnd;
        this.levelBounds = FlatgeobufGeometryIndex.generateLevelBounds(numItems, nodeSize);
        this.filter = new NodeFilter(rect);
        int levels = levelBounds.length;
        this.mapped = reader.fetch(0L, 0);
        this.windows = mapped != null ? null : windows(reader, arena, levelBounds);
        this.framePos = new int[levels];
        this.frameEnd = new int[levels];
        this.frameLevel = new int[levels];
        this.frameNodes = new MemorySegment[levels];
        this.frameBase = new long[levels];
        push(0, levels - 1);
    }

    /**
     * @param starts receives where each feature starts, CONTAINED set on hits inside the query
     * @param ends receives where each feature ends, or null when not wanted
     * @param n maximum number of hits to write
     * @param stopAtContained return as soon as the search is inside a contained
     *        range, so that the caller can skipContained() it
     * @return number of hits written, 0 when done or stopped at a contained range
     */
    public int fill(long[] starts, long[] ends, int n, boolean stopAtContained) throws IOException {
        MemorySegment mapped = this.mapped;
        int i = 0;
        while (i < n) {
            if (leafPos < leafEnd) {
                if (stopAtContained) {
                    break;
                }
                int pos = leafPos++;
                MemorySegment nodes;
                long item;
                if (mapped != null) {
                    nodes = mapped;
                    item = nodesStart + (long) pos * NODE_ITEM_LEN;
                } else {
                    ByteWindow w = windows[0];
                    item = w.get(nodesStart + (long) pos * NODE_ITEM_LEN, leavesLen(pos, pos + 1));
                    nodes = w.segment();
                }
                starts[i] = (featuresStart + nodes.get(FlatBuffers.LONG, item + NODE_OFFSET)) | CONTAINED;
                if (ends != null) {
                    ends[i] = leafEnd(nodes, item, pos);
                }
                i++;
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
            MemorySegment nodes = mapped != null ? mapped : frameNodes[d];
            long item = frameBase[d] + (long) pos * NODE_ITEM_LEN;
            int test = filter.test(nodes, item);
            if (test == NodeFilter.DISJOINT) {
                continue;
            }
            long offset = nodes.get(FlatBuffers.LONG, item + NODE_OFFSET);
            if (level == 0) {
                starts[i] = test == NodeFilter.WITHIN ? (featuresStart + offset) | CONTAINED : featuresStart + offset;
                if (ends != null) {
                    ends[i] = leafEnd(nodes, item, pos);
                }
                i++;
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

    private static ByteWindow[] windows(ByteReader reader, Arena arena, int[] levelBounds) {
        int levels = levelBounds.length;
        ByteWindow[] windows = new ByteWindow[levels];
        for (int l = 0; l < levels; l++) {
            long levelBytes = (long) (levelBounds[l] - (l == levels - 1 ? 0 : levelBounds[l + 1])) * NODE_ITEM_LEN;
            int min = (int) Math.min(levelBytes, MIN_READ);
            windows[l] = new ByteWindow(reader, arena, min, (int) Math.min(levelBytes, MAX_READ));
        }
        return windows;
    }

    private void push(int pos, int level) throws IOException {
        int end = Math.min(pos + nodeSize, levelBounds[level]);
        if (mapped != null) {
            frameBase[depth] = nodesStart;
        } else {
            ByteWindow w = windows[level];
            long p = w.get(nodesStart + (long) pos * NODE_ITEM_LEN, level == 0 ? leavesLen(pos, end) : (end - pos) * NODE_ITEM_LEN);
            frameNodes[depth] = w.segment();
            frameBase[depth] = p - (long) pos * NODE_ITEM_LEN;
        }
        framePos[depth] = pos;
        frameEnd[depth] = end;
        frameLevel[depth] = level;
        depth++;
    }

    /**
     * Bytes to read for leaves [pos, end): with the leaf after them, whose feature is
     * where the last one's ends
     */
    private int leavesLen(int pos, int end) {
        return (Math.min(end + 1, levelBounds[0]) - pos) * NODE_ITEM_LEN;
    }

    /**
     * Where the feature of leaf pos, at item in nodes, ends: at the next leaf's
     * feature, which nodes holds too, or at the end of the features.
     */
    private long leafEnd(MemorySegment nodes, long item, int pos) {
        return pos + 1 < levelBounds[0] ? featuresStart + nodes.get(FlatBuffers.LONG, item + NODE_ITEM_LEN + NODE_OFFSET) : featuresEnd;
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
        if (mapped != null) {
            return mapped.get(FlatBuffers.LONG, nodesStart + (long) pos * NODE_ITEM_LEN + NODE_OFFSET);
        }
        ByteWindow w = windows[level];
        long p = w.get(nodesStart + (long) pos * NODE_ITEM_LEN + NODE_OFFSET, 8);
        return w.segment().get(FlatBuffers.LONG, p);
    }

}
