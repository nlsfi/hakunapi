package fi.nls.hakunapi.records;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;

import fi.nls.hakunapi.core.geom.Bbox;
import fi.nls.hakunapi.core.geom.HakunaGeometryFactory;
import fi.nls.hakunapi.core.param.DatetimeParam;

/** The conditions of a request for records, all of which must hold, and the page */
public class RecordQuery {

    // As \s of the standard, a no-break space too
    private static final Pattern WHITE_SPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

    private final List<String> q;
    private final List<Pattern> patterns;
    private final Geometry bbox;
    private final Instant from;
    private final Instant to;
    private final List<String> types;
    private final List<String> ids;
    private final List<String> externalIds;
    private final int limit;
    private final String next;

    /**
     * @param params values by parameter name, null or empty if missing
     * @throws IllegalArgumentException if some value is not valid
     */
    public RecordQuery(Map<String, String> params, int defaultLimit, int maxLimit) throws IllegalArgumentException {
        this.q = split(params.get("q")).stream().map(it -> WHITE_SPACE.matcher(it).replaceAll(" ")).toList();
        this.patterns = q.stream().map(RecordQuery::toPattern).toList();
        this.bbox = parseBbox(params.get("bbox"));
        String datetime = params.get("datetime");
        Instant[] interval = isEmpty(datetime) ? null : DatetimeParam.parse(datetime, "datetime");
        this.from = interval == null ? null : interval[0];
        this.to = interval == null ? null : interval[1];
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("Invalid value for 'datetime' - the start is after the end");
        }
        this.types = parseList(params, "type");
        this.ids = parseList(params, "ids");
        this.externalIds = parseList(params, "externalIds");
        this.limit = parseLimit(params.get("limit"), defaultLimit, maxLimit);
        this.next = isEmpty(params.get("next")) ? null : params.get("next");
    }

    private static boolean isEmpty(String value) {
        return value == null || value.isEmpty();
    }

    private static List<String> split(String value) {
        if (isEmpty(value)) {
            return List.of();
        }
        return Arrays.stream(value.split(",")).map(String::strip).filter(it -> !it.isEmpty()).toList();
    }

    /** A list of nothing would not limit the result at all */
    private static List<String> parseList(Map<String, String> params, String name) {
        List<String> values = split(params.get(name));
        if (values.isEmpty() && !isEmpty(params.get(name))) {
            throw new IllegalArgumentException("Invalid value for '" + name + "' - expected values separated by commas");
        }
        return values;
    }

    /** The words of a term in this order, any white space between them */
    private static Pattern toPattern(String term) {
        String regex = Arrays.stream(term.split(" ")).map(Pattern::quote).collect(Collectors.joining("\\s+"));
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);
    }

    private static int parseLimit(String value, int defaultLimit, int maxLimit) {
        if (isEmpty(value)) {
            return defaultLimit;
        }
        int limit;
        try {
            limit = Integer.parseInt(value);
        } catch (NumberFormatException e) {
            limit = 0;
        }
        if (limit < 1) {
            throw new IllegalArgumentException("Invalid value for 'limit' - expected integer value between 1 and " + maxLimit);
        }
        return Math.min(limit, maxLimit);
    }

    private static Geometry parseBbox(String value) {
        if (isEmpty(value)) {
            return null;
        }
        Coordinate[] c = Bbox.parseCoordinates(value);
        double west = c[0].x;
        double south = c[0].y;
        double east = c[1].x;
        double north = c[1].y;
        // Negated so that NaN fails too
        if (!(Math.abs(west) <= 180 && Math.abs(east) <= 180 && south >= -90 && north <= 90 && south <= north)) {
            throw new IllegalArgumentException("Invalid value for 'bbox' - expected west,south,east,north in WGS 84 degrees");
        }
        // Unlike the polygons of Bbox, an envelope without area becomes a line or a point, which intersect as they should
        GeometryFactory gf = HakunaGeometryFactory.GF;
        if (west <= east) {
            return gf.toGeometry(new Envelope(west, east, south, north));
        }
        // Over the antimeridian
        return gf.createGeometryCollection(new Geometry[] {
                gf.toGeometry(new Envelope(west, 180, south, north)),
                gf.toGeometry(new Envelope(-180, east, south, north)) });
    }

    /**
     * Search terms, any of which must be found in the title, the description or a keyword. A term of many words is
     * found as those words in that order. Case does not matter.
     */
    public List<String> getQ() {
        return q;
    }

    /** WGS 84 longitude and latitude, null if not given. A record without a geometry matches any. */
    public Geometry getBbox() {
        return bbox;
    }

    /** Inclusive, null if not given or open. A record without a time matches any. */
    public Instant getFrom() {
        return from;
    }

    /** As {@link #getFrom()} */
    public Instant getTo() {
        return to;
    }

    public List<String> getTypes() {
        return types;
    }

    public List<String> getIds() {
        return ids;
    }

    /** As given: {@code scheme:value}, {@code value} or {@code scheme:} */
    public List<String> getExternalIds() {
        return externalIds;
    }

    public int getLimit() {
        return limit;
    }

    /** {@link RecordPage#next()} of the previous page, null on the first */
    public String getNext() {
        return next;
    }

    /** Whether the record fulfils every condition */
    public boolean matches(CatalogRecord record) {
        return (ids.isEmpty() || ids.contains(record.getId()))
                && (types.isEmpty() || types.contains(record.getType()))
                && (externalIds.isEmpty() || matchesExternalId(record.getExternalIds()))
                && (from == null && to == null || record.getTime() == null || record.getTime().intersects(from, to))
                && (patterns.isEmpty() || matchesText(record))
                && (bbox == null || record.getGeometry() == null || bbox.intersects(record.getGeometry()));
    }

    private boolean matchesText(CatalogRecord record) {
        List<String> texts = new ArrayList<>();
        texts.add(record.getTitle());
        texts.add(record.getDescription());
        if (record.getKeywords() != null) {
            texts.addAll(record.getKeywords());
        }
        for (String text : texts) {
            if (text == null) {
                continue;
            }
            for (Pattern pattern : patterns) {
                if (pattern.matcher(text).find()) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean matchesExternalId(List<ExternalId> recordIds) {
        if (recordIds == null) {
            return false;
        }
        for (ExternalId id : recordIds) {
            for (String wanted : externalIds) {
                // The value first: it may have a colon itself, as an URN has
                if (wanted.equals(id.value())
                        || id.scheme() != null
                                && (wanted.equals(id.scheme() + ":") || wanted.equals(id.scheme() + ":" + id.value()))) {
                    return true;
                }
            }
        }
        return false;
    }

}
