package fi.nls.hakunapi.flatgeobuf;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Reads back what FlatgeobufEncoder writes, independently of it: plain
 * flatbuffers table walking over a ByteBuffer, and alignment checks like those
 * of the flatbuffers verifier GDAL runs.
 */
public class FlatgeobufTestReader {

    // Header
    static final int NAME = 4;
    static final int ENVELOPE = 6;
    static final int GEOMETRY_TYPE = 8;
    static final int HAS_Z = 10;
    static final int HAS_M = 12;
    static final int COLUMNS = 18;
    static final int FEATURES_COUNT = 20;
    static final int INDEX_NODE_SIZE = 22;
    static final int CRS = 24;
    static final int TITLE = 26;
    static final int DESCRIPTION = 28;
    // Column
    static final int COLUMN_NAME = 4;
    static final int COLUMN_TYPE = 6;
    static final int COLUMN_NULLABLE = 18;
    static final int COLUMN_UNIQUE = 20;
    static final int COLUMN_PRIMARY_KEY = 22;
    // Crs
    static final int CRS_ORG = 4;
    static final int CRS_CODE = 6;
    static final int CRS_CODE_STRING = 14;
    // Feature
    static final int FEATURE_GEOMETRY = 4;
    static final int FEATURE_PROPERTIES = 6;
    // Geometry
    static final int ENDS = 4;
    static final int XY = 6;
    static final int Z = 8;
    static final int M = 10;
    static final int TYPE = 16;
    static final int PARTS = 18;

    final ByteBuffer bb;
    // Start of the buffer being read, alignment is relative to it
    int base;
    final int header;
    // Start of the index and number of nodes, 0 without an index
    final int indexStart;
    final int numNodes;
    final int featuresStart;
    final List<Integer> features = new ArrayList<>();

    public FlatgeobufTestReader(byte[] file) {
        this.bb = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        assertArrayEquals(FlatgeobufEncoder.MAGIC, Arrays.copyOf(file, 8));
        int headerLen = bb.getInt(8);
        base = 12;
        header = root(base);
        int p = 12 + headerLen;
        long count = u64(header, FEATURES_COUNT, 0L);
        int nodeSize = u16(header, INDEX_NODE_SIZE, 16);
        if (count > 0 && nodeSize > 0) {
            // As in the spec: levels of ceil(n / nodeSize) nodes up to a single root
            long n = count;
            long total = n;
            do {
                n = (n + nodeSize - 1) / nodeSize;
                total += n;
            } while (n != 1);
            indexStart = p;
            numNodes = (int) total;
            p += 40 * numNodes;
        } else {
            indexStart = 0;
            numNodes = 0;
        }
        featuresStart = p;
        while (p < file.length) {
            int len = bb.getInt(p);
            features.add(p + 4);
            p += 4 + len;
        }
        assertEquals(file.length, p);
    }

    /**
     * @return the root table of the feature, and makes it the buffer alignment is checked against
     */
    int feature(int i) {
        base = features.get(i);
        return root(base);
    }

    int root(int pos) {
        return pos + bb.getInt(pos);
    }

    int field(int table, int slot) {
        int vtable = table - bb.getInt(table);
        assertEquals(0, (vtable - base) & 1);
        assertEquals(0, (table - base) & 3);
        int vtableLen = Short.toUnsignedInt(bb.getShort(vtable));
        if (slot >= vtableLen) {
            return 0;
        }
        int off = Short.toUnsignedInt(bb.getShort(vtable + slot));
        return off == 0 ? 0 : table + off;
    }

    int indirect(int pos) {
        assertEquals(0, (pos - base) & 3);
        return pos + bb.getInt(pos);
    }

    /**
     * @return the table, vector or string the uoffset field points at, 0 if absent
     */
    int ref(int table, int slot) {
        int p = field(table, slot);
        return p == 0 ? 0 : indirect(p);
    }

    String string(int table, int slot) {
        int s = ref(table, slot);
        if (s == 0) {
            return null;
        }
        int n = bb.getInt(s);
        assertEquals(0, bb.get(s + 4 + n));
        return new String(bb.array(), s + 4, n, StandardCharsets.UTF_8);
    }

    int u8(int table, int slot, int defaultValue) {
        int p = field(table, slot);
        return p == 0 ? defaultValue : Byte.toUnsignedInt(bb.get(p));
    }

    int u16(int table, int slot, int defaultValue) {
        int p = field(table, slot);
        if (p == 0) {
            return defaultValue;
        }
        assertEquals(0, (p - base) & 1);
        return Short.toUnsignedInt(bb.getShort(p));
    }

    int i32(int table, int slot, int defaultValue) {
        int p = field(table, slot);
        if (p == 0) {
            return defaultValue;
        }
        assertEquals(0, (p - base) & 3);
        return bb.getInt(p);
    }

    long u64(int table, int slot, long defaultValue) {
        int p = field(table, slot);
        if (p == 0) {
            return defaultValue;
        }
        assertEquals(0, (p - base) & 7);
        return bb.getLong(p);
    }

    int length(int vector) {
        return vector == 0 ? 0 : bb.getInt(vector);
    }

    double[] doubles(int table, int slot) {
        int v = ref(table, slot);
        if (v == 0) {
            return null;
        }
        assertEquals(0, (v + 4 - base) & 7);
        double[] d = new double[bb.getInt(v)];
        for (int i = 0; i < d.length; i++) {
            d[i] = bb.getDouble(v + 4 + 8 * i);
        }
        return d;
    }

    int[] ints(int table, int slot) {
        int v = ref(table, slot);
        if (v == 0) {
            return null;
        }
        int[] a = new int[bb.getInt(v)];
        for (int i = 0; i < a.length; i++) {
            a[i] = bb.getInt(v + 4 + 4 * i);
        }
        return a;
    }

    /**
     * @return minX, minY, maxX, maxY, offset of node i of the index
     */
    double[] node(int i) {
        int p = indexStart + 40 * i;
        return new double[] { bb.getDouble(p), bb.getDouble(p + 8), bb.getDouble(p + 16), bb.getDouble(p + 24), bb.getLong(p + 32) };
    }

    /**
     * @return the i-th table of a vector of tables
     */
    int table(int vector, int i) {
        return indirect(vector + 4 + 4 * i);
    }

}
