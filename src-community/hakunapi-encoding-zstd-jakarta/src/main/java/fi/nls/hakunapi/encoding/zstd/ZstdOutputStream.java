package fi.nls.hakunapi.encoding.zstd;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Compresses into one zstd frame as it is written to, by one thread at a time.
 *
 * The frame is ended by {@link #finish()} only. A stream closed before it leaves the frame without its end, so that a
 * response cut short by a failure is not a whole one. Either gives the native context back; without either it leaks.
 *
 * The first bytes are held back until there are enough of them to be worth compressing, also when flushed.
 */
public final class ZstdOutputStream extends OutputStream {

    /** Block_Header, 3 bytes, little-endian: Last_Block 0, Block_Type 3, Block_Size 0 */
    private static final byte[] RESERVED_BLOCK = { 3 << 1, 0, 0 };

    private final OutputStream out;
    private final Zstd zstd;
    private final Runnable small;
    /** The first bytes, null when the context has them */
    private byte[] first;
    private int count;
    private ZstdContext ctx;
    private boolean finishOnClose;
    private boolean finished;
    private boolean closed;

    ZstdOutputStream(OutputStream out, Zstd zstd, int minSize, Runnable small) {
        this.out = out;
        this.zstd = zstd;
        this.first = new byte[minSize];
        this.small = small;
    }

    @Override
    public void write(int b) throws IOException {
        write(new byte[] { (byte) b }, 0, 1);
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
        if (finished || closed) {
            throw new IOException("Stream closed");
        }
        if (first != null) {
            if (count + len < first.length) {
                System.arraycopy(b, off, first, count, len);
                count += len;
                return;
            }
            ctx = zstd.acquire();
            ctx.write(first, 0, count, out);
            first = null;
        }
        ctx.write(b, off, len, out);
    }

    /** What has been written goes to the client as far as it can be decoded there, unless it is still too little to compress */
    @Override
    public void flush() throws IOException {
        if (ctx != null) {
            ctx.flush(out);
            out.flush();
        }
    }

    /** Everything was written: ends the frame, without closing the stream below. */
    public void finish() throws IOException {
        if (finished) {
            return;
        }
        if (closed) {
            throw new IOException("Stream closed");
        }
        if (first != null) {
            finished = true;
            small.run();
            out.write(first, 0, count);
            first = null;
            return;
        }
        try {
            ctx.end(out);
            finished = true;
        } finally {
            release();
        }
    }

    /** Everything was written by us, but a stream on top of this one still has something: {@link #close()} finishes */
    void finishOnClose() {
        finishOnClose = true;
    }

    /**
     * Writes a block of the reserved type, which every decoder must reject (RFC 8878, 3.1.1.2.2). Not all of them do reject a
     * frame that just stops: Chromium gives what there was as a whole response, if the HTTP response is ended properly.
     *
     * @param committed how many bytes the stream below holds back. With no more than that sent the response can still be
     *                  replaced by an error, and nothing is written
     */
    void reject(long committed) {
        if (ctx == null || ctx.sent() <= committed) {
            return;
        }
        try {
            ctx.flush(out); // to the end of a block
            out.write(RESERVED_BLOCK, 0, RESERVED_BLOCK.length);
        } catch (IOException e) {
            // The client is gone
        }
    }

    /** Gives the context back and leaves the frame, if not finished, without its end. The stream below stays open. */
    public void abort() {
        closed = true;
        first = null;
        release();
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        try {
            if (finishOnClose) {
                finish();
            }
            if (finished) {
                out.close();
            }
        } finally {
            abort();
        }
    }

    private void release() {
        ZstdContext c = ctx;
        ctx = null;
        if (c != null) {
            zstd.release(c);
        }
    }

}
