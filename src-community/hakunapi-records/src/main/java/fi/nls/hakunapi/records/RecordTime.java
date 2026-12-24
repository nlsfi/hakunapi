package fi.nls.hakunapi.records;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.Temporal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * When the resource is about: a date, an instant, or an interval of them.
 *
 * <p>Both ends are the same type unless one is open; not both are.
 *
 * @param start LocalDate or Instant, null for an open start
 * @param end LocalDate or Instant, null for an open end
 * @param resolution ISO 8601 duration, may be null
 */
public record RecordTime(Temporal start, Temporal end, String resolution) {

    public RecordTime {
        check(start);
        check(end);
        if (start == null && end == null) {
            throw new IllegalArgumentException("Open at both ends, a record without a time has null instead");
        }
        if (start != null && end != null && start.getClass() != end.getClass()) {
            throw new IllegalArgumentException("Expected two dates or two instants, not one of each");
        }
    }

    public RecordTime(Temporal start, Temporal end) {
        this(start, end, null);
    }

    private static void check(Temporal t) {
        if (t != null && !(t instanceof LocalDate) && !(t instanceof Instant)) {
            throw new IllegalArgumentException("Expected a LocalDate or an Instant, not " + t.getClass().getName());
        }
    }

    /** Both ends inclusive, null is open. A date is the whole day in UTC. */
    public boolean intersects(Instant from, Instant to) {
        Instant first = start instanceof LocalDate date ? date.atStartOfDay().toInstant(ZoneOffset.UTC) : (Instant) start;
        if (first != null && to != null && first.isAfter(to)) {
            return false;
        }
        if (end == null || from == null) {
            return true;
        }
        return end instanceof LocalDate date
                ? date.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).isAfter(from)
                : !((Instant) end).isBefore(from);
    }

    Map<String, Object> toJson() {
        Map<String, Object> json = new LinkedHashMap<>();
        if (start != null && start.equals(end)) {
            json.put(start instanceof LocalDate ? "date" : "timestamp", start.toString());
        } else {
            json.put("interval", List.of(start == null ? ".." : start.toString(), end == null ? ".." : end.toString()));
        }
        if (resolution != null) {
            json.put("resolution", resolution);
        }
        return json;
    }

}
