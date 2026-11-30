package fi.nls.hakunapi.tiles.mvt;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** Rewrites a vector tile layer name while leaving its encoded features untouched. */
public final class MvtLayerRename {

    private static final int TILE_LAYERS = 3;
    private static final int LAYER_NAME = 1;

    private MvtLayerRename() {}

    /** Renames every layer whose name exactly matches {@code fromName}. */
    public static byte[] rename(byte[] tile, String fromName, String toName) {
        if (tile == null || fromName == null || toName == null) {
            throw new IllegalArgumentException("tile and layer names are required");
        }
        if (fromName.equals(toName)) {
            return tile;
        }

        byte[] from = fromName.getBytes(StandardCharsets.UTF_8);
        byte[] to = toName.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream(tile.length);
        boolean renamed = false;
        int pos = 0;
        while (pos < tile.length) {
            long tag = Protobuf.varint(tile, pos);
            int afterTag = Protobuf.end(tag);
            if (Protobuf.field(Protobuf.value(tag)) != TILE_LAYERS
                    || Protobuf.wire(Protobuf.value(tag)) != Protobuf.WIRE_LEN) {
                int next = Protobuf.skip(tile, afterTag, Protobuf.wire(Protobuf.value(tag)));
                out.write(tile, pos, next - pos);
                pos = next;
                continue;
            }

            long length = Protobuf.varint(tile, afterTag);
            int body = Protobuf.end(length);
            int end = body + Protobuf.value(length);
            LayerResult result = renameLayer(tile, body, end, from, to);
            if (result.renamed()) {
                out.write(tile, pos, afterTag - pos);
                writeVarint(out, result.bytes().length);
                out.write(result.bytes(), 0, result.bytes().length);
                renamed = true;
            } else {
                out.write(tile, pos, end - pos);
            }
            pos = end;
        }
        return renamed ? out.toByteArray() : tile;
    }

    private static LayerResult renameLayer(byte[] tile, int start, int end, byte[] from, byte[] to) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(end - start);
        boolean renamed = false;
        int pos = start;
        while (pos < end) {
            long tag = Protobuf.varint(tile, pos);
            int tagValue = Protobuf.value(tag);
            int afterTag = Protobuf.end(tag);
            int wire = Protobuf.wire(tagValue);
            if (Protobuf.field(tagValue) == LAYER_NAME && wire == Protobuf.WIRE_LEN) {
                long length = Protobuf.varint(tile, afterTag);
                int nameStart = Protobuf.end(length);
                int nameLength = Protobuf.value(length);
                int next = nameStart + nameLength;
                if (matches(tile, nameStart, nameLength, from)) {
                    out.write(tile, pos, afterTag - pos);
                    writeVarint(out, to.length);
                    out.write(to, 0, to.length);
                    renamed = true;
                } else {
                    out.write(tile, pos, next - pos);
                }
                pos = next;
            } else {
                int next = Protobuf.skip(tile, afterTag, wire);
                out.write(tile, pos, next - pos);
                pos = next;
            }
        }
        return new LayerResult(renamed ? out.toByteArray() : null, renamed);
    }

    private static boolean matches(byte[] tile, int start, int length, byte[] name) {
        if (length != name.length) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            if (tile[start + i] != name[i]) {
                return false;
            }
        }
        return true;
    }

    private static void writeVarint(ByteArrayOutputStream out, long value) {
        long remaining = value;
        while ((remaining & ~0x7fL) != 0) {
            out.write((int) ((remaining & 0x7f) | 0x80));
            remaining >>>= 7;
        }
        out.write((int) remaining);
    }

    private record LayerResult(byte[] bytes, boolean renamed) {}

}