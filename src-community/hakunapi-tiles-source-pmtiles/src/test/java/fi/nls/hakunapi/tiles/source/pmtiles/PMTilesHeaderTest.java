package fi.nls.hakunapi.tiles.source.pmtiles;

import static org.junit.Assert.assertEquals;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

public class PMTilesHeaderTest {
    @Test
    public void readsMetadataSectionAndZoomsFromTheSpecOffsets() throws Exception {
        // Written by hand from the spec table, not with HeaderWriter, so both sides cannot drift together.
        byte[] bytes = new byte[PMTilesHeader.LENGTH];
        System.arraycopy("PMTiles".getBytes(StandardCharsets.US_ASCII), 0, bytes, 0, 7);
        bytes[7] = 3;
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        b.putLong(24, 1000L);
        b.putLong(32, 250L);
        bytes[99] = 1;
        bytes[100] = 3;
        bytes[101] = 14;

        PMTilesHeader header = PMTilesHeader.parse(bytes);
        assertEquals(1000L, header.metadataOffset());
        assertEquals(250L, header.metadataLength());
        assertEquals(3, header.minZoom());
        assertEquals(14, header.maxZoom());
    }
}
