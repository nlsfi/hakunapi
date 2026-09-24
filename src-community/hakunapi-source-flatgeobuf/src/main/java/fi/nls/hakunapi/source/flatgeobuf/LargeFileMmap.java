package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.channels.FileChannel;
import java.nio.channels.FileChannel.MapMode;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The whole file mapped as one segment, 64-bit offsets. The shared arena lets
 * concurrent requests read it; a read after close() fails with IllegalStateException.
 */
public class LargeFileMmap implements LargeFile {

    private static final Logger LOG = LoggerFactory.getLogger(LargeFileMmap.class);

    private final Arena arena;
    private final MemorySegment segment;
    private boolean closed;

    public LargeFileMmap(Path path) throws IOException {
        Arena arena = Arena.ofShared();
        try (FileChannel fc = FileChannel.open(path, StandardOpenOption.READ)) {
            // The mapping stays valid after the channel is closed
            this.segment = fc.map(MapMode.READ_ONLY, 0L, fc.size(), arena).asReadOnly();
        } catch (IOException | RuntimeException e) {
            arena.close();
            throw e;
        }
        this.arena = arena;
    }

    @Override
    public MemorySegment getBytes(long offset, int len, MutableLong posOut) {
        posOut.v = offset;
        return segment;
    }

    @Override
    public int getInt(long offset) {
        return segment.get(FlatBuffers.INT, offset);
    }

    @Override
    public long getLong(long offset) {
        return segment.get(FlatBuffers.LONG, offset);
    }

    @Override
    public double getDouble(long offset) {
        return segment.get(FlatBuffers.DOUBLE, offset);
    }

    @Override
    public synchronized void close() {
        // Arena.close() throws on a second call
        if (closed) {
            return;
        }
        try {
            arena.close();
            closed = true;
        } catch (IllegalStateException e) {
            // Older JDKs refuse to close a shared arena while another thread is accessing it
            LOG.warn("Failed to unmap FlatGeobuf file, still in use", e);
        }
    }

    @Override
    public long getSize() {
        return segment.byteSize();
    }

}
