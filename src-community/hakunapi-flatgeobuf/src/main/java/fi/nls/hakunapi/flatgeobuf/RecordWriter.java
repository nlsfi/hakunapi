package fi.nls.hakunapi.flatgeobuf;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/**
 * Writes fixed-length records to a file from a record index on, through a
 * buffer written with positional writes, see {@link RecordReader}.
 */
public class RecordWriter {

    public final byte[] buf;

    private final ByteBuffer bb;
    private FileChannel ch;
    private final int recordLen;
    private int p;
    private long pos;

    public RecordWriter(int recordLen, int bufRecords) {
        this.buf = new byte[recordLen * bufRecords];
        this.bb = ByteBuffer.wrap(buf);
        this.recordLen = recordLen;
    }

    /**
     * Continues in ch at record index from, what is buffered is written first
     */
    public void reset(FileChannel ch, long from) throws IOException {
        flush();
        this.ch = ch;
        pos = from * recordLen;
    }

    /**
     * @return position in buf of the next record, for the caller to fill
     */
    public int next() throws IOException {
        if (p == buf.length) {
            flush();
        }
        int r = p;
        p += recordLen;
        return r;
    }

    public void flush() throws IOException {
        if (p == 0) {
            return;
        }
        bb.clear().limit(p);
        while (bb.hasRemaining()) {
            ch.write(bb, pos + bb.position());
        }
        pos += p;
        p = 0;
    }

}
