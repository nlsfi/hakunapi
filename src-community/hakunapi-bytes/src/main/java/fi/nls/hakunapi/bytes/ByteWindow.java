package fi.nls.hakunapi.bytes;

import java.io.EOFException;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

/**
 * Ranges of a file as one segment, so a consumer parses them in place as if the file
 * were mapped: long p = w.get(off, len), then read segment() from p.
 *
 * When the reader maps the file, segment() is the whole file and get returns off.
 * Otherwise a range is read into a buffer of this window's own, which segment()
 * returns, valid until the next get. A range inside the bytes last read is served
 * from there; a miss reads at least minRead bytes, twice as many as the previous
 * read (up to maxRead) when it continues forward from it. A range can be read only
 * once it has been named, so over a source that does not map the file, access is
 * mmap-like only within one get.
 *
 * Several windows can share one reader and one arena. Not thread-safe.
 */
public class ByteWindow {

    private final ByteReader reader;
    private final MemorySegment file;
    private final Arena arena;
    private final int minRead;
    private final int maxRead;

    // bufLen bytes of the file from bufStart
    private MemorySegment buf;
    private long bufStart;
    private int bufLen;
    // Bytes the next miss reads ahead
    private int next;

    /**
     * @param arena the buffer is allocated from it on the first miss, and grown in it
     * @param minRead bytes a miss reads at least
     * @param maxRead most bytes a miss reads ahead; a longer range is still read whole
     */
    public ByteWindow(ByteReader reader, Arena arena, int minRead, int maxRead) throws IllegalArgumentException {
        if (minRead <= 0 || maxRead < minRead) {
            throw new IllegalArgumentException("Need 0 < minRead <= maxRead, got " + minRead + ", " + maxRead);
        }
        this.reader = reader;
        // fetch returns the whole file or nothing
        this.file = reader.fetch(0L, 0);
        this.arena = arena;
        this.minRead = minRead;
        this.maxRead = maxRead;
        this.next = minRead;
    }

    /**
     * Makes [off, off + len) readable in segment().
     * @return the position of off in segment()
     * @throws EOFException when the range ends past the end of the file
     */
    public long get(long off, int len) throws IOException {
        if (file != null) {
            if (off < 0 || len < 0 || off + len > file.byteSize()) {
                throw pastTheEnd(off, len, file.byteSize() - off);
            }
            return off;
        }
        long rel = off - bufStart;
        if (rel >= 0 && rel + len <= bufLen) {
            return rel;
        }
        // A miss that starts in the last read, or in the gap that reading next more
        // bytes would have covered, continues forward: read ahead further
        next = bufLen > 0 && rel >= 0 && rel - bufLen < next ? (int) Math.min(2L * next, maxRead) : minRead;
        fill(off, len, Math.max(len, next));
        return 0;
    }

    /**
     * The whole file, or the buffer; valid until the next get
     */
    public MemorySegment segment() {
        return file != null ? file : buf;
    }

    /**
     * Apart from get, which a consumer calls per record, so that it stays small enough
     * to inline
     */
    private static EOFException pastTheEnd(long off, int len, long available) {
        return new EOFException("Range " + off + "+" + len + " past the end of the file, " + available + " bytes there");
    }

    private void fill(long off, int need, int len) throws IOException {
        if (buf == null || buf.byteSize() < len) {
            long cap = buf == null ? minRead : buf.byteSize();
            while (cap < len) {
                cap *= 2;
            }
            // The old buffer is freed with the arena
            buf = arena.allocate(cap);
        }
        // Invalidated first, so that a failed read cannot leave a stale window
        bufLen = 0;
        int n = reader.read(off, buf, 0L, len);
        if (n < need) {
            throw pastTheEnd(off, need, n);
        }
        bufStart = off;
        bufLen = n;
    }

}
