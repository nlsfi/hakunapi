package fi.nls.hakunapi.encoding.zstd;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

/**
 * A native compression context with its buffers, used by one response at a time.
 */
final class ZstdContext {

    private static final int IN_SIZE = 32 * 1024;
    private static final int OUT_SIZE = 16 * 1024;

    private static final long PTR = 0;
    private static final long SIZE = 8;
    private static final long POS = 16;

    private final ZstdLibrary lib;
    // Shared: the next response is written by another thread
    private final Arena arena = Arena.ofShared();
    private final MemorySegment ctx;
    private final MemorySegment in;
    private final MemorySegment out;
    private final MemorySegment inBuffer;
    private final MemorySegment outBuffer;
    private final byte[] heapOut = new byte[OUT_SIZE];
    private int pending;
    private long sent;

    ZstdContext(ZstdLibrary lib, ZstdSettings settings) throws IOException {
        this.lib = lib;
        MemorySegment created = MemorySegment.NULL;
        try {
            in = arena.allocate(IN_SIZE);
            out = arena.allocate(OUT_SIZE);
            inBuffer = arena.allocate(ZstdLibrary.BUFFER);
            outBuffer = arena.allocate(ZstdLibrary.BUFFER);
            inBuffer.set(ValueLayout.ADDRESS, PTR, in);
            outBuffer.set(ValueLayout.ADDRESS, PTR, out);
            outBuffer.set(ValueLayout.JAVA_LONG, SIZE, OUT_SIZE);

            created = (MemorySegment) lib.createCCtx.invokeExact();
            if (created.equals(MemorySegment.NULL)) {
                throw new IOException("zstd: out of memory");
            }
            set(created, ZstdLibrary.C_COMPRESSION_LEVEL, settings.level());
            set(created, ZstdLibrary.C_WINDOW_LOG, settings.windowLog());
            ctx = created;
        } catch (Throwable t) {
            free(created);
            throw ZstdLibrary.rethrow(t);
        }
    }

    private void set(MemorySegment ctx, int parameter, int value) throws Throwable {
        lib.check((long) lib.setParameter.invokeExact(ctx, parameter, value));
    }

    void write(byte[] b, int off, int len, OutputStream sink) throws IOException {
        while (len > 0) {
            int n = Math.min(len, IN_SIZE - pending);
            MemorySegment.copy(b, off, in, ValueLayout.JAVA_BYTE, pending, n);
            pending += n;
            off += n;
            len -= n;
            if (pending == IN_SIZE) {
                compress(ZstdLibrary.E_CONTINUE, sink);
            }
        }
    }

    /** Everything written so far can be decoded from what the sink has got */
    void flush(OutputStream sink) throws IOException {
        compress(ZstdLibrary.E_FLUSH, sink);
    }

    /** Ends the frame: only this makes the response a whole one */
    void end(OutputStream sink) throws IOException {
        compress(ZstdLibrary.E_END, sink);
    }

    private void compress(int directive, OutputStream sink) throws IOException {
        inBuffer.set(ValueLayout.JAVA_LONG, SIZE, pending);
        inBuffer.set(ValueLayout.JAVA_LONG, POS, 0);
        boolean done;
        do {
            outBuffer.set(ValueLayout.JAVA_LONG, POS, 0);
            long left;
            try {
                left = lib.check((long) lib.compressStream2.invokeExact(ctx, outBuffer, inBuffer, directive));
            } catch (Throwable t) {
                throw ZstdLibrary.rethrow(t);
            }
            int n = (int) outBuffer.get(ValueLayout.JAVA_LONG, POS);
            if (n > 0) {
                MemorySegment.copy(out, ValueLayout.JAVA_BYTE, 0, heapOut, 0, n);
                sent += n;
                sink.write(heapOut, 0, n);
            }
            // Of a continue, what is left is a hint of the next input's size: all of the input being read is enough
            done = directive == ZstdLibrary.E_CONTINUE
                    ? inBuffer.get(ValueLayout.JAVA_LONG, POS) == pending
                    : left == 0;
        } while (!done);
        pending = 0;
    }

    /** Forgets an unfinished frame, so that the next response begins its own */
    void reset() throws IOException {
        pending = 0;
        sent = 0;
        try {
            lib.check((long) lib.reset.invokeExact(ctx, ZstdLibrary.RESET_SESSION_ONLY));
        } catch (Throwable t) {
            throw ZstdLibrary.rethrow(t);
        }
    }

    /** Compressed bytes of this frame given to the sink */
    long sent() {
        return sent;
    }

    /** Native bytes of the context, without our buffers */
    long size() throws IOException {
        try {
            return (long) lib.sizeofCCtx.invokeExact(ctx);
        } catch (Throwable t) {
            throw ZstdLibrary.rethrow(t);
        }
    }

    void free() {
        free(ctx);
    }

    private void free(MemorySegment ctx) {
        arena.close(); // throws on a second call, before the native free
        try {
            long ignored = (long) lib.freeCCtx.invokeExact(ctx); // NULL is fine
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

}
