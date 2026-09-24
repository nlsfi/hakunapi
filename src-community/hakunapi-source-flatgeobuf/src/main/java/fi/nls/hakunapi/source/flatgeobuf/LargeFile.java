package fi.nls.hakunapi.source.flatgeobuf;

import java.lang.foreign.MemorySegment;

public interface LargeFile extends AutoCloseable {

    public long getSize();
    public int getInt(long offset);
    public long getLong(long offset);
    public double getDouble(long offset);
    /**
     * Returns a read-only segment holding the len bytes starting at file offset, at
     * position posOut.v inside the segment. The segment may be shared across threads
     * (the whole mapped file, a cached HTTP page).
     */
    public MemorySegment getBytes(long offset, int len, MutableLong posOut);
    @Override
    public void close();

}
