package fi.nls.hakunapi.core.util;

import java.time.LocalDate;
import java.time.LocalTime;

import tools.jackson.core.io.NumberOutput;

public class LocalDateOutput {

    // sign (1) + year (9) + month (2) + day (2) + separators (2)
    // LocalDate's year range is [-999999999, 999999999]
    public static final int MAX_BYTE_LEN = 16;

    // hour (2) + minutes (2) + seconds (2) + nanos (9) + separator (3)
    public static final int MAX_BYTE_LEN_TIME = 18;

    private LocalDateOutput() {}

    // The same bytes as LocalDate#toString(); buf needs MAX_BYTE_LEN bytes of room
    public static int outputLocalDate(LocalDate date, byte[] buf, int pos) {
        return outputLocalDate(date.getYear(), date.getMonthValue(), date.getDayOfMonth(), buf, pos);
    }

    public static int outputLocalDate(int year, int month, int day, byte[] buf, int pos) {
        pos = outputYear(year, buf, pos);
        buf[pos++] = '-';
        pos = outputTwoDigits(month, buf, pos);
        buf[pos++] = '-';
        return outputTwoDigits(day, buf, pos);
    }

    public static int outputLocalTime(LocalTime value, byte[] buf, int pos) {
        return outputLocalTime(value.getHour(), value.getMinute(), value.getSecond(), value.getNano(), buf, pos);
    }

    public static int outputLocalTime(int hours, int minutes, int seconds, int nanos, byte[] buf, int pos) {
        pos = outputTwoDigits(hours, buf, pos);
        buf[pos++] = ':';
        pos = outputTwoDigits(minutes, buf, pos);
        buf[pos++] = ':';
        pos = outputTwoDigits(seconds, buf, pos);
        if (nanos > 0) {
            // As Instant#toString: 3, 6 or 9 digits, the fewest that hold nanos
            int div = nanos % 1_000_000 == 0 ? 1_000_000 : nanos % 1000 == 0 ? 1000 : 1;
            int end = NumberOutput.outputInt(nanos / div + 1_000_000_000 / div, buf, pos);
            buf[pos] = '.';
            pos = end;
        }
        return pos;
    }

    // LocalDate#toString zero-pads the year to four digits and prefixes a '+' beyond them
    private static int outputYear(int year, byte[] buf, int pos) {
        if (year < 0) {
            buf[pos++] = '-';
            year = -year;
        } else if (year > 9999) {
            buf[pos++] = '+';
        }
        if (year < 1000) {
            buf[pos++] = (byte) ('0' + year / 1000 % 10);
            buf[pos++] = (byte) ('0' + year / 100 % 10);
            buf[pos++] = (byte) ('0' + year / 10 % 10);
            buf[pos++] = (byte) ('0' + year % 10);
            return pos;
        }
        return NumberOutput.outputInt(year, buf, pos);
    }

    private static int outputTwoDigits(int v, byte[] buf, int pos) {
        buf[pos++] = (byte) ('0' + v / 10);
        buf[pos++] = (byte) ('0' + v % 10);
        return pos;
    }

}
