package fi.nls.hakunapi.flatgeobuf;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PackedRTreeTest {

    @Test
    public void testHilbert() throws Exception {
        // x, y, hilbert(x, y) of the reference (GDAL 3.7.2 packedrtree.cpp, compiled)
        int[][] expected = {
            { 0, 0, 0x00000000 },
            { 0, 256, 0x0003AAAA },
            { 0, 65534, 0x55555554 },
            { 1, 32767, 0x3FFFFFFE },
            { 1, 0, 0x00000001 },
            { 1, 256, 0x0003AAA9 },
            { 2, 2, 0x00000008 },
            { 2, 32767, 0x3FFFFFF1 },
            { 2, 0, 0x0000000E },
            { 3, 43981, 0x4EC5505C },
            { 3, 2, 0x0000000B },
            { 3, 32767, 0x3FFFFFF0 },
            { 255, 255, 0x0000AAAA },
            { 255, 43981, 0x4EC5AFAC },
            { 255, 2, 0x0000FFFB },
            { 256, 65535, 0x55565555 },
            { 256, 255, 0x0001FFFF },
            { 256, 43981, 0x4EC65053 },
            { 4660, 4660, 0x02080A20 },
            { 4660, 65535, 0x56595A65 },
            { 4660, 255, 0x01045A65 },
            { 32767, 1, 0x15555556 },
            { 32767, 4660, 0x16595A65 },
            { 32767, 65535, 0x6AAAAAAA },
            { 32768, 32768, 0x80000000 },
            { 32768, 1, 0xEAAAAAA9 },
            { 32768, 4660, 0xE9A6A59A },
            { 43981, 3, 0xEC4FF0F6 },
            { 43981, 32768, 0x84EFFAFB },
            { 43981, 1, 0xEC4FF0F2 },
            { 65534, 65534, 0xAAAAAAA8 },
            { 65534, 3, 0xFFFFFFF9 },
            { 65534, 32768, 0xBFFFFFFC },
            { 65535, 256, 0xFFFC5555 },
            { 65535, 65534, 0xAAAAAAAB },
            { 65535, 3, 0xFFFFFFFA },
        };
        for (int[] e : expected) {
            assertEquals(e[2], PackedRTree.hilbert(e[0], e[1]));
        }
    }

    @Test
    public void testHilbertOfBbox() throws Exception {
        // The centre on the 65535 x 65535 grid of the extent [0, 100] x [0, 200]
        assertEquals(PackedRTree.hilbert(0, 0), PackedRTree.hilbert(0, 0, 0, 0, 0, 0, 100, 200));
        assertEquals(PackedRTree.hilbert(65535, 65535), PackedRTree.hilbert(100, 200, 100, 200, 0, 0, 100, 200));
        assertEquals(PackedRTree.hilbert(32767, 16383), PackedRTree.hilbert(0, 0, 100, 100, 0, 0, 100, 200));
        // A zero width extent puts everything at 0
        assertEquals(PackedRTree.hilbert(0, 32767), PackedRTree.hilbert(5, 0, 5, 200, 5, 0, 0, 200));
        // The empty bbox
        double inf = Double.POSITIVE_INFINITY;
        assertEquals(0, PackedRTree.hilbert(inf, inf, -inf, -inf, 0, 0, 100, 200));
    }

    @Test
    public void testLevels() throws Exception {
        assertArrayEquals(new long[] { 1, 1 }, PackedRTree.levelNumNodes(1, 16));
        assertArrayEquals(new long[] { 16, 1 }, PackedRTree.levelNumNodes(16, 16));
        assertArrayEquals(new long[] { 17, 2, 1 }, PackedRTree.levelNumNodes(17, 16));
        assertArrayEquals(new long[] { 150_500, 9407, 588, 37, 3, 1 }, PackedRTree.levelNumNodes(150_500, 16));
        assertArrayEquals(new long[] { 5_000_000_000L, 312_500_000, 19_531_250, 1_220_704, 76_294, 4769, 299, 19, 2, 1 },
                PackedRTree.levelNumNodes(5_000_000_000L, 16));

        long[] numNodes = PackedRTree.levelNumNodes(17, 16);
        assertArrayEquals(new long[] { 3, 1, 0 }, PackedRTree.levelStarts(numNodes));
        assertEquals(20, PackedRTree.numNodes(numNodes));
    }

}
