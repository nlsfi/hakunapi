package fi.nls.hakunapi.tiles.zoom;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.Test;

public class ZoomBackingTest {

    private static ZoomBacking range(int minZoom, int maxZoom) {
        List<String> matrixIds = java.util.stream.IntStream.rangeClosed(0, 20)
            .mapToObj(String::valueOf).toList();
        return new ZoomBacking("b", minZoom, maxZoom, false,
            Map.of("TEST", matrixIds), null, null, null);
    }

    @Test
    public void coversItsRangeInclusively() {
        ZoomBacking b = range(10, 12);
        assertTrue(b.covers("TEST", "10"));
        assertTrue(b.covers("TEST", "11"));
        assertTrue(b.covers("TEST", "12"));
    }

    @Test
    public void doesNotCoverOutsideItsRange() {
        ZoomBacking b = range(10, 12);
        assertFalse(b.covers("TEST", "9"));
        assertFalse(b.covers("TEST", "13"));
        assertFalse(b.covers("TEST", "0"));
    }

    @Test
    public void aSingleZoomRangeCoversOnlyThatZoom() {
        ZoomBacking b = range(7, 7);
        assertTrue(b.covers("TEST", "7"));
        assertFalse(b.covers("TEST", "6"));
        assertFalse(b.covers("TEST", "8"));
    }

    @Test
    public void aNonNumericTileMatrixMatchesNothing() {
        ZoomBacking b = range(0, 20);
        assertFalse(b.covers("TEST", "overview"));
        assertFalse(b.covers("TEST", ""));
        assertFalse(b.covers("TEST", "10k"));
    }

}
