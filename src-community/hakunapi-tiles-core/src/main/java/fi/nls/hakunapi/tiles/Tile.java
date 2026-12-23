package fi.nls.hakunapi.tiles;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;

public interface Tile {

    String getTileMatrixSetId();

    String getTileMatrix();

    long getTileRow();

    long getTileCol();

    String getMediaType();

    /** HTTP Content-Encoding of the body; null when uncompressed. */
    String getContentEncoding();

    /** HTTP Cache-Control of the tile; null = the one configured for the layer or service. */
    default String getCacheControl() {
        return null;
    }

    /** HTTP ETag of the tile (quoted), used only with {@link #getCacheControl()}; null for none. */
    default String getETag() {
        return null;
    }

    /** HTTP Age in seconds, used only with {@link #getCacheControl()}; null for none. */
    default String getAge() {
        return null;
    }

    /** May be called once. */
    void writeTo(OutputStream out) throws Exception;

    /** Length in bytes, or -1 when not known until the tile has been written. */
    default int getLength() {
        return -1;
    }

    /** Whether the tile comes from a stored tileset; one rendered from live data is not cached unless configured. */
    default boolean isStored() {
        return getLength() >= 0;
    }

    default byte[] getBytes() throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        writeTo(b);
        return b.toByteArray();
    }

}
