package fi.nls.hakunapi.source.flatgeobuf;

import java.nio.ByteBuffer;

public interface LargeFile extends AutoCloseable {

    public long getSize();
    public int getInt(long offset);
    public long getLong(long offset);
    public double getDouble(long offset);
    /**
     * The returned buffer may be shared across threads (a whole mmap, a cached HTTP page).
     * Read it with absolute gets from posOut.v only, never change its position, limit or order.
     */
    public ByteBuffer getBytes(long offset, int len, MutableInt posOut);

}
