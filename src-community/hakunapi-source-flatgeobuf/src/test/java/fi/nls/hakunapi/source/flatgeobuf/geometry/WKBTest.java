package fi.nls.hakunapi.source.flatgeobuf.geometry;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.util.Arrays;

import org.junit.Test;
import org.locationtech.jts.io.ByteOrderValues;
import org.locationtech.jts.io.WKBWriter;
import org.locationtech.jts.io.WKTReader;


/**
 * The WKB of a FlatGeobuf geometry, against JTS's WKB of its JTS geometry.
 * Not HakunaGeometryJTS.toWKB(): GeoPackageWKBWriter.length() sizes every part
 * of a multi geometry as the first one.
 */
public class WKBTest {

    @Test
    public void testWKB() throws Exception {
        assertWKB("POLYGON ((0 0, 10 0, 10 10, 0 0))");
        assertWKB("POLYGON ((0 0, 10 0, 10 10, 0 10, 0 0), (3 3, 7 3, 7 7, 3 7, 3 3), (1 1, 2 1, 2 2, 1 1))");
        assertWKB("MULTIPOLYGON (((0 0, 10 0, 10 10, 0 0)))");
        assertWKB("MULTIPOLYGON (((0 0, 10 0, 10 10, 0 0)), ((20 20, 30 20, 30 30, 20 20), (21 21, 22 21, 22 22, 21 21)))");
    }

    private static void assertWKB(String wkt) throws Exception {
        HakunaGeometryFgbBase fgb = IntersectsRectangleTest.toFgb(new WKTReader().read(wkt));
        byte[] expected = new WKBWriter(2, ByteOrderValues.LITTLE_ENDIAN).write(fgb.toJTSGeometry());
        assertEquals(expected.length, fgb.getWKBLength());
        // At an offset, into a larger buffer
        byte[] actual = new byte[expected.length + 7];
        fgb.toWKB(actual, 3);
        assertArrayEquals(expected, Arrays.copyOfRange(actual, 3, 3 + expected.length));
        assertArrayEquals(expected, fgb.toWKB());
    }

}
