package fi.nls.hakunapi.core.util;

public class PackedLocalTime {
    
    private static final int SHIFT_NANO = 32;
    private static final int SHIFT_HOUR = 12;
    private static final int SHIFT_MINS = 6;
    private static final int SHIFT_SECS = 0;
    private static final int MASK_NANO = (1 << 30) - 1;
    private static final int MASK_HOUR = 31;
    private static final int MASK_MINS = 63;
    private static final int MASK_SECS = 63;
    
    public static final int getHour(long time) {
        return (int) ((time >>> SHIFT_HOUR) & MASK_HOUR);
    }
    
    public static final int getMins(long time) {
        return (int) ((time >>> SHIFT_MINS) & MASK_MINS);
    }
    
    public static final int getSecs(long time) {
        return (int) (time & MASK_SECS);
    }
    
    public static final int getNano(long time) {
        return (int) ((time >>> SHIFT_NANO) & MASK_NANO);
    }
    
    public static final long of(int hour, int mins, int secs, int nano) {
        return (((long) nano) << SHIFT_NANO) | (hour << SHIFT_HOUR) | (mins << SHIFT_MINS) | secs;    
    }

}
