package fi.nls.hakunapi.core.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class PackedLocalDateTest {

    @Test
    public void testOfRejectsYearOutsidePackedRange() {
        // 23 signed bits above the month and day
        int min = -(1 << 22);
        int max = (1 << 22) - 1;
        assertEquals(min, PackedLocalDate.getYear(PackedLocalDate.of(min, 12, 31)));
        assertEquals(12, PackedLocalDate.getMonth(PackedLocalDate.of(min, 12, 31)));
        assertEquals(max, PackedLocalDate.getYear(PackedLocalDate.of(max, 1, 1)));
        assertThrows(IllegalArgumentException.class, () -> PackedLocalDate.of(max + 1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> PackedLocalDate.of(min - 1, 1, 1));
    }

}
