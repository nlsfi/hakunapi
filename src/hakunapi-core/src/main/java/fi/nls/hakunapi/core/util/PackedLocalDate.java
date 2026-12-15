package fi.nls.hakunapi.core.util;

public class PackedLocalDate {
    
    private static final int SHIFT_YEAR = 9;
    private static final int SHIFT_MONTH = 5;
    private static final int MASK_DAY = 31;
    private static final int MASK_MONTH = 15 << SHIFT_MONTH;
    // 23 signed bits above SHIFT_YEAR, narrower than LocalDate's +-999999999
    private static final int MIN_YEAR = -(1 << 22);
    private static final int MAX_YEAR = (1 << 22) - 1;
    
    public static final int getYear(int localDate) {
        return localDate >> SHIFT_YEAR;
    }
    
    public static final int getMonth(int localDate) {
        return (localDate & MASK_MONTH) >> SHIFT_MONTH;
    }
    
    public static final int getDay(int localDate) {
        return localDate & MASK_DAY;
    }
    
    public static final int of(int year, int month, int day) throws IllegalArgumentException {
        if (year < MIN_YEAR || year > MAX_YEAR) {
            throw new IllegalArgumentException("Year out of packed range: " + year);
        }
        return (year << SHIFT_YEAR) | (month << SHIFT_MONTH) | day;
    }

}
