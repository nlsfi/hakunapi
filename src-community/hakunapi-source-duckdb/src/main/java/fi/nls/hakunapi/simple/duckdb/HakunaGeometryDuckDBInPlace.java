package fi.nls.hakunapi.simple.duckdb;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.SegmentAllocator;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import fi.nls.hakunapi.core.geom.HakunaGeometryEWKB;
import fi.nls.hakunapi.core.geom.WKBBacked;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBVectors;

/**
 * A geometry that can be reprojected without going through JTS, see
 * {@link HakunaGeometryDuckDB#isTransformableInPlace()}.
 *
 * <p>{@link #getBuffer()} is for changing the coordinates. It moves the wrapper to a copy, which the
 * following rows reuse: rows of a chunk may share one value, and the chunk is DuckDB's.
 */
public class HakunaGeometryDuckDBInPlace extends HakunaGeometryDuckDB implements WKBBacked {

    private static final int MIN_COPY = 1024;

    private final SegmentAllocator allocator;

    private MemorySegment copy = MemorySegment.NULL;
    // Null when the wrapper is still on DuckDB's memory
    private ByteBuffer buffer;
    private int srid;

    /** @param allocator of the copy, to live as long as the wrapper */
    public HakunaGeometryDuckDBInPlace(SegmentAllocator allocator) {
        this.allocator = allocator;
    }

    @Override
    public HakunaGeometryDuckDB reset(long address, int length) {
        buffer = null;
        srid = 0;
        return super.reset(address, length);
    }

    @Override
    public ByteBuffer getBuffer() {
        if (buffer == null) {
            if (copy.byteSize() < length) {
                // Nothing is freed before the query ends, so grow in large steps
                copy = allocator.allocate(Math.max(MIN_COPY, 2L * length));
            }
            MemorySegment.copy(DuckDBVectors.ALL, address, copy, 0, length);
            dataStart += copy.address() - address;
            address = copy.address();
            buffer = copy.asSlice(0, length).asByteBuffer()
                    .order(copy.get(ValueLayout.JAVA_BYTE, 0) != 0 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        }
        return buffer;
    }

    @Override
    public int getDataStart() {
        return (int) (dataStart - address);
    }

    @Override
    public int getGeometryType() {
        return type;
    }

    @Override
    public int getSrid() {
        return srid;
    }

    @Override
    public void setSrid(int srid) {
        this.srid = srid;
    }

    /** With the SRID, once there is one */
    @Override
    public byte[] toEWKB() {
        if (srid == 0) {
            return super.toEWKB();
        }
        byte[] b = new byte[length + 4];
        DuckDBVectors.copy(address, b, 4, length);
        ByteBuffer bb = ByteBuffer.wrap(b).order(b[4] != 0 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        int typeInt = bb.getInt(5);
        return bb.put(0, b[4]).putInt(1, typeInt | HakunaGeometryEWKB.EWKB_HAS_SRID).putInt(5, srid).array();
    }

}
