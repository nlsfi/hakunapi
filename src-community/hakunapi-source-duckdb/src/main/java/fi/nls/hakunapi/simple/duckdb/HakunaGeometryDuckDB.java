package fi.nls.hakunapi.simple.duckdb;

import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;

import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.WKBReader;

import fi.nls.hakunapi.core.GeometryWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometry;
import fi.nls.hakunapi.core.geom.HakunaGeometryEWKB;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBVectors;

/**
 * WKB read in place from a result chunk, as ST_AsWKB left it in the chunk's string heap.
 *
 * One wrapper per geometry column per query, pointed at each row with {@link #reset}. The memory
 * is DuckDB's and is released with the chunk, so this is only valid until the feature stream
 * advances - the same as the reused value container that holds it. Everything that has to
 * outlive that ({@link #toEWKB()}, {@link #toJTSGeometry()}) copies.
 *
 * Understands both ISO (1000 + type for Z, ...) and EWKB (high bit flags) dimension encodings.
 */
public class HakunaGeometryDuckDB implements HakunaGeometry {

    private static final ValueLayout.OfInt INT_LE = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    private static final ValueLayout.OfInt INT_BE = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
    private static final ValueLayout.OfDouble DOUBLE_LE = ValueLayout.JAVA_DOUBLE_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    private static final ValueLayout.OfDouble DOUBLE_BE = ValueLayout.JAVA_DOUBLE_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);

    protected long address;
    protected int length;
    protected int type;
    protected int dimension;
    protected long dataStart;

    // Read cursor, and the byte order of the (sub)geometry under it
    private long pos;
    private boolean littleEndian;

    public HakunaGeometryDuckDB reset(long address, int length) {
        this.address = address;
        this.length = length;
        pos = address;
        int t = readHeader();
        boolean hasZ = (t & HakunaGeometryEWKB.EWKB_HAS_Z) != 0;
        boolean hasM = (t & HakunaGeometryEWKB.EWKB_HAS_M) != 0;
        if ((t & HakunaGeometryEWKB.EWKB_HAS_SRID) != 0) {
            // Skip the SRID, it comes from config
            pos += 4;
        }
        int iso = t & 0xFFFF;
        int thousands = iso / 1000;
        hasZ |= thousands == 1 || thousands == 3;
        hasM |= thousands == 2 || thousands == 3;
        type = iso % 1000;
        dimension = 2 + (hasZ ? 1 : 0) + (hasM ? 1 : 0);
        dataStart = pos;
        return this;
    }

    @Override
    public void write(GeometryWriter writer) throws Exception {
        pos = dataStart;
        littleEndian = DuckDBVectors.ALL.get(ValueLayout.JAVA_BYTE, address) != 0;
        final int srid = getSrid();
        final int n;
        switch (type) {
        case 1:
            writer.init(HakunaGeometryType.POINT, srid, dimension);
            writePoint(writer);
            writer.end();
            return;
        case 2:
            writer.init(HakunaGeometryType.LINESTRING, srid, dimension);
            writeRing(writer);
            writer.end();
            return;
        case 3:
            writer.init(HakunaGeometryType.POLYGON, srid, dimension);
            writeRings(writer);
            writer.end();
            return;
        case 4:
            writer.init(HakunaGeometryType.MULTIPOINT, srid, dimension);
            writer.startRing();
            n = readInt();
            for (int i = 0; i < n; i++) {
                readHeader();
                writePoint(writer);
            }
            writer.endRing();
            writer.end();
            return;
        case 5:
            writer.init(HakunaGeometryType.MULTILINESTRING, srid, dimension);
            writer.startRing();
            n = readInt();
            for (int i = 0; i < n; i++) {
                readHeader();
                writeRing(writer);
            }
            writer.endRing();
            writer.end();
            return;
        case 6:
            writer.init(HakunaGeometryType.MULTIPOLYGON, srid, dimension);
            writer.startRing();
            n = readInt();
            for (int i = 0; i < n; i++) {
                readHeader();
                writeRings(writer);
            }
            writer.endRing();
            writer.end();
            return;
        default:
            // TODO handle GeometryCollection
            throw new IllegalArgumentException("Unsupported WKB geometry type " + type);
        }
    }

    private void writePoint(GeometryWriter writer) throws Exception {
        // Arguments are evaluated left to right, so the reads happen in x, y, z, m order
        switch (dimension) {
        case 2:
            writer.writeCoordinate(readDouble(), readDouble());
            break;
        case 3:
            writer.writeCoordinate(readDouble(), readDouble(), readDouble());
            break;
        case 4:
            writer.writeCoordinate(readDouble(), readDouble(), readDouble(), readDouble());
            break;
        }
    }

    private void writeRing(GeometryWriter writer) throws Exception {
        writer.startRing();
        final int n = readInt();
        for (int i = 0; i < n; i++) {
            writePoint(writer);
        }
        writer.endRing();
    }

    private void writeRings(GeometryWriter writer) throws Exception {
        writer.startRing();
        final int n = readInt();
        for (int i = 0; i < n; i++) {
            writeRing(writer);
        }
        writer.endRing();
    }

    /** Byte order + type of the (sub)geometry at the cursor, sets the order for what follows */
    private int readHeader() {
        littleEndian = DuckDBVectors.ALL.get(ValueLayout.JAVA_BYTE, pos) != 0;
        pos++;
        return readInt();
    }

    private int readInt() {
        int v = DuckDBVectors.ALL.get(littleEndian ? INT_LE : INT_BE, pos);
        pos += 4;
        return v;
    }

    private double readDouble() {
        double v = DuckDBVectors.ALL.get(littleEndian ? DOUBLE_LE : DOUBLE_BE, pos);
        pos += 8;
        return v;
    }

    /**
     * Whether changing the coordinates in place gives what a transformed {@link #toJTSGeometry()}
     * does. JTS drops points with a NaN, writes an empty polygon as one with an empty shell, and closes
     * open rings.
     */
    public boolean isTransformableInPlace() {
        if (dimension != 2 || type < 1 || type > 6) {
            return false;
        }
        pos = dataStart;
        littleEndian = DuckDBVectors.ALL.get(ValueLayout.JAVA_BYTE, address) != 0;
        if (type <= 3) {
            return isPlain(type);
        }
        final int n = readInt();
        for (int i = 0; i < n; i++) {
            readHeader();
            if (!isPlain(type - 3)) {
                return false;
            }
        }
        return n > 0;
    }

    /** Skips the part at the cursor */
    private boolean isPlain(int partType) {
        if (partType == 1) {
            return !Double.isNaN(readDouble()) && !Double.isNaN(readDouble());
        }
        if (partType == 2) {
            final int n = readInt();
            pos += 16L * n;
            return n > 1;
        }
        final int rings = readInt();
        for (int i = 0; i < rings; i++) {
            final int n = readInt();
            if (n < 4) {
                return false;
            }
            double x = readDouble();
            double y = readDouble();
            pos += 16L * (n - 2);
            if (x != readDouble() || y != readDouble()) {
                return false;
            }
        }
        return rings > 0;
    }

    /** Plain WKB, copied out: without an SRID it is valid EWKB as it is */
    @Override
    public byte[] toEWKB() {
        byte[] b = new byte[length];
        DuckDBVectors.copy(address, b, 0, length);
        return b;
    }

    @Override
    public Geometry toJTSGeometry() {
        try {
            return new WKBReader().read(toEWKB());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public int getWKBLength() {
        return length;
    }

    /** ST_AsWKB writes ISO WKB, which is what this is asked for */
    @Override
    public void toWKB(byte[] buf, int off) {
        DuckDBVectors.copy(address, buf, off, length);
    }

    @Override
    public int getWKBType() {
        return type;
    }

    @Override
    public int getDimension() {
        return dimension;
    }

    @Override
    public int getSrid() {
        return 0;
    }

    @Override
    public Envelope boundedBy() {
        return toJTSGeometry().getEnvelopeInternal();
    }

}
