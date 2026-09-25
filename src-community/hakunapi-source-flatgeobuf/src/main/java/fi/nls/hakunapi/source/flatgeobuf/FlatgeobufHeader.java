package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.List;

import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.bytes.ByteReader;
import fi.nls.hakunapi.bytes.ByteSource;
import fi.nls.hakunapi.bytes.ByteWindow;

/**
 * The Header table fields of header.fbs this module uses, see
 * https://github.com/flatgeobuf/flatgeobuf/blob/master/src/fbs/header.fbs
 *
 * @param envelope null unless the header has an envelope of exactly four values
 * @param srid Crs.code, 0 if unknown
 * @param offset file offset of the first byte after the header
 */
public record FlatgeobufHeader(
        String name,
        Envelope envelope,
        byte geometryType,
        List<FlatgeobufColumn> columns,
        long featuresCount,
        int indexNodeSize,
        int srid,
        long offset) {

    private static final byte[] MAGIC = { 'f', 'g', 'b', 3 };
    // 8 magic bytes + uint32 header size
    private static final int PREAMBLE_LEN = 12;
    private static final int HEADER_READ = 16 * 1024;

    // Header vtable slots
    private static final int NAME = 4;
    private static final int ENVELOPE = 6;
    private static final int GEOMETRY_TYPE = 8;
    private static final int COLUMNS = 18;
    private static final int FEATURES_COUNT = 20;
    private static final int INDEX_NODE_SIZE = 22;
    private static final int CRS = 24;
    private static final int DEFAULT_INDEX_NODE_SIZE = 16;

    // Crs vtable slots
    private static final int CRS_CODE = 6;

    // Column vtable slots
    private static final int COLUMN_NAME = 4;
    private static final int COLUMN_TYPE = 6;
    private static final int COLUMN_NULLABLE = 18;
    private static final int COLUMN_UNIQUE = 20;

    public static FlatgeobufHeader read(ByteSource src) throws IOException {
        if (src.size() < PREAMBLE_LEN) {
            throw new IOException("This is not a flatgeobuf!");
        }
        try (ByteReader reader = src.open(); Arena arena = Arena.ofConfined()) {
            // Most headers are read with the preamble
            ByteWindow w = new ByteWindow(reader, arena, HEADER_READ, HEADER_READ);
            long p = w.get(0L, PREAMBLE_LEN);
            MemorySegment seg = w.segment();
            for (int i = 0; i < MAGIC.length; i++) {
                if (seg.get(ValueLayout.JAVA_BYTE, p + i) != MAGIC[i]) {
                    throw new IOException("This is not a flatgeobuf!");
                }
            }
            long headerSize = Integer.toUnsignedLong(seg.get(FlatBuffers.INT, p + 8));
            if (headerSize > Integer.MAX_VALUE - PREAMBLE_LEN || PREAMBLE_LEN + headerSize > src.size()) {
                throw new IOException("Invalid header size " + headerSize);
            }
            p = w.get(0L, (int) (PREAMBLE_LEN + headerSize));
            return read(w.segment(), p, headerSize);
        }
    }

    /**
     * The file's first bytes at start in seg
     */
    private static FlatgeobufHeader read(MemorySegment seg, long start, long headerSize) {
        long header = FlatBuffers.root(seg, start + PREAMBLE_LEN);

        String name = FlatBuffers.stringField(seg, header, NAME);
        Envelope envelope = readEnvelope(seg, header);
        byte geometryType = FlatBuffers.byteField(seg, header, GEOMETRY_TYPE, GeometryType.Unknown);
        List<FlatgeobufColumn> columns = readColumns(seg, header);

        long p = FlatBuffers.field(seg, header, FEATURES_COUNT);
        long featuresCount = p == 0 ? 0L : seg.get(FlatBuffers.LONG, p);

        p = FlatBuffers.field(seg, header, INDEX_NODE_SIZE);
        int indexNodeSize = p == 0 ? DEFAULT_INDEX_NODE_SIZE : Short.toUnsignedInt(seg.get(FlatBuffers.SHORT, p));

        int srid = 0;
        p = FlatBuffers.field(seg, header, CRS);
        if (p != 0) {
            long crs = FlatBuffers.indirect(seg, p);
            p = FlatBuffers.field(seg, crs, CRS_CODE);
            srid = p == 0 ? 0 : seg.get(FlatBuffers.INT, p);
        }

        long offset = PREAMBLE_LEN + headerSize;
        return new FlatgeobufHeader(name, envelope, geometryType, columns, featuresCount, indexNodeSize, srid, offset);
    }

    private static Envelope readEnvelope(MemorySegment seg, long header) {
        long p = FlatBuffers.field(seg, header, ENVELOPE);
        if (p == 0) {
            return null;
        }
        long vec = FlatBuffers.indirect(seg, p);
        if (FlatBuffers.length(seg, vec) != 4) {
            return null;
        }
        double minX = seg.get(FlatBuffers.DOUBLE, vec + 4);
        double minY = seg.get(FlatBuffers.DOUBLE, vec + 12);
        double maxX = seg.get(FlatBuffers.DOUBLE, vec + 20);
        double maxY = seg.get(FlatBuffers.DOUBLE, vec + 28);
        return new Envelope(minX, maxX, minY, maxY);
    }

    private static List<FlatgeobufColumn> readColumns(MemorySegment seg, long header) {
        long p = FlatBuffers.field(seg, header, COLUMNS);
        if (p == 0) {
            return new ArrayList<>();
        }
        long vec = FlatBuffers.indirect(seg, p);
        int n = FlatBuffers.length(seg, vec);
        List<FlatgeobufColumn> columns = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            long column = FlatBuffers.indirect(seg, vec + 4 + 4L * i);
            String name = FlatBuffers.stringField(seg, column, COLUMN_NAME);
            byte type = FlatBuffers.byteField(seg, column, COLUMN_TYPE, ColumnType.Byte);
            boolean nullable = FlatBuffers.boolField(seg, column, COLUMN_NULLABLE, true);
            boolean unique = FlatBuffers.boolField(seg, column, COLUMN_UNIQUE, false);
            columns.add(new FlatgeobufColumn(name, type, nullable, unique));
        }
        return columns;
    }

}
