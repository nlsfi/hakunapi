package fi.nls.hakunapi.flatgeobuf;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/**
 * Reads the fixed-length records [from, to) of a file in order, through a
 * buffer filled with positional reads, so readers do not share the channel's
 * position and any number of them can read one file. Reusable, see reset.
 */
public class RecordReader {

    public final byte[] buf;
    // Position of the current record in buf
    public int p;

    private final ByteBuffer bb;
    private FileChannel ch;
    private final int recordLen;
    private int lim;
    // File positions of the next read and of the end
    private long next;
    private long end;

    public RecordReader(int recordLen, int bufRecords) {
        this.buf = new byte[recordLen * bufRecords];
        this.bb = ByteBuffer.wrap(buf);
        this.recordLen = recordLen;
    }

    public void reset(FileChannel ch, long from, long to) {
        this.ch = ch;
        next = from * recordLen;
        end = to * recordLen;
        p = 0;
        lim = 0;
    }

    /**
     * @return false when there are no more records, else the next one is at p in buf
     */
    public boolean next() throws IOException {
        if (p + recordLen < lim) {
            p += recordLen;
            return true;
        }
        if (next >= end) {
            return false;
        }
        int n = (int) Math.min(buf.length, end - next);
        bb.clear().limit(n);
        readFully(ch, bb, next);
        next += n;
        lim = n;
        p = 0;
        return true;
    }

    /**
     * Reads into bb from its position to its limit, the file from pos on
     */
    public static void readFully(FileChannel ch, ByteBuffer bb, long pos) throws IOException {
        int start = bb.position();
        while (bb.hasRemaining()) {
            if (ch.read(bb, pos + bb.position() - start) < 0) {
                throw new EOFException("Unexpected end of temp file at " + (pos + bb.position() - start));
            }
        }
    }

}
