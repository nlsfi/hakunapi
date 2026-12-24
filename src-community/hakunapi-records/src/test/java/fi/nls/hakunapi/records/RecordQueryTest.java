package fi.nls.hakunapi.records;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;

import fi.nls.hakunapi.core.geom.HakunaGeometryFactory;

public class RecordQueryTest {

    @Test
    public void testText() {
        CatalogRecord record = new CatalogRecord("1");
        record.setTitle("Tiet ja kadut");
        record.setDescription("Climate \n\t change (2020)");
        record.setKeywords(List.of("ÄÄNI", "road.network"));

        assertTrue(matches(record, "q", "climate change"));
        assertTrue(matches(record, "q", "CLIMATE   CHANGE"));
        assertFalse(matches(record, "q", "change climate"));
        // Together in one text, not one word here and another there
        assertFalse(matches(record, "q", "kadut climate"));
        assertTrue(matches(record, "q", "nothing, kadut"));
        assertTrue(matches(record, "q", "ääni"));
        // Not a regular expression
        assertTrue(matches(record, "q", "(2020)"));
        assertTrue(matches(record, "q", "road.net"));
        assertFalse(matches(record, "q", "road-net"));
        assertFalse(matches(record, "q", ".*"));
        assertTrue(matches(record, "q", " , "));
        assertFalse(matches(new CatalogRecord("2"), "q", "a"));
        // A no-break space is white space, in the text and in the term
        record.setTitle("road\u00a0map");
        assertTrue(matches(record, "q", "road map"));
        record.setTitle("road map");
        assertTrue(matches(record, "q", "road\u00a0map"));
    }

    @Test
    public void testExternalIds() {
        CatalogRecord record = new CatalogRecord("1");
        record.setExternalIds(List.of(new ExternalId("https://example.org/ids", "a1"), new ExternalId(null, "urn:x:2")));

        assertTrue(matches(record, "externalIds", "https://example.org/ids:a1"));
        assertTrue(matches(record, "externalIds", "https://example.org/ids:"));
        assertTrue(matches(record, "externalIds", "b,a1"));
        assertTrue(matches(record, "externalIds", "urn:x:2"));
        assertFalse(matches(record, "externalIds", "other:a1"));
        assertFalse(matches(record, "externalIds", "a"));
        assertFalse(matches(new CatalogRecord("2"), "externalIds", "a1"));

        for (String list : new String[] { "externalIds", "ids", "type" }) {
            assertThrows(IllegalArgumentException.class, () -> query(list, ","));
        }
    }

    @Test
    public void testBbox() {
        CatalogRecord helsinki = at(HakunaGeometryFactory.GF.createPoint(new Coordinate(25, 60)));
        CatalogRecord fiji = at(HakunaGeometryFactory.GF.toGeometry(new Envelope(-179, -178, -18, -17)));

        assertTrue(matches(helsinki, "bbox", "24,59,26,61"));
        assertFalse(matches(helsinki, "bbox", "26,59,27,61"));
        // Without an area
        assertTrue(matches(helsinki, "bbox", "25,60,25,60"));
        assertTrue(matches(helsinki, "bbox", "24,60,26,60"));
        // Over the antimeridian
        assertTrue(matches(fiji, "bbox", "170,-20,-170,-10"));
        assertFalse(matches(helsinki, "bbox", "170,-90,-170,90"));
        // Nowhere is everywhere, as Features says
        assertTrue(matches(new CatalogRecord("1"), "bbox", "24,59,26,61"));

        for (String bad : new String[] { "1,2,3", "a,b,c,d", "0,10,1,5", "0,0,1,91", "0,0,181,1", "NaN,0,1,1" }) {
            assertThrows(bad, IllegalArgumentException.class, () -> query("bbox", bad));
        }
    }

    @Test
    public void testDatetime() {
        CatalogRecord may = during(new RecordTime(LocalDate.parse("2020-05-01"), LocalDate.parse("2020-05-31")));
        // The last day is in, to its end
        assertTrue(matches(may, "datetime", "2020-05-31T23:59:59Z"));
        assertFalse(matches(may, "datetime", "2020-06-01T00:00:00Z"));
        assertTrue(matches(may, "datetime", "../2020-05-01T00:00:00Z"));
        assertFalse(matches(may, "datetime", "../2020-04-30T23:59:59Z"));
        assertTrue(matches(may, "datetime", "2020-05-15T00:00:00Z/.."));

        CatalogRecord since = during(new RecordTime(Instant.parse("2020-05-01T12:00:00Z"), null));
        assertTrue(matches(since, "datetime", "2030-01-01T00:00:00Z"));
        assertFalse(matches(since, "datetime", "2020-05-01T11:00:00Z"));

        assertTrue(matches(new CatalogRecord("1"), "datetime", "2020-01-01T00:00:00Z"));
        assertThrows(IllegalArgumentException.class, () -> query("datetime", "yesterday"));
        assertThrows(IllegalArgumentException.class, () -> new RecordTime(null, null));
        assertThrows(IllegalArgumentException.class, () -> new RecordTime(LocalDate.EPOCH, Instant.EPOCH));
        assertThrows(IllegalArgumentException.class, () -> query("datetime", "2021-01-01T00:00:00Z/2020-01-01T00:00:00Z"));
    }

    @Test
    public void testLimit() {
        assertEquals(10, query("limit", "").getLimit());
        assertEquals(5, query("limit", "5").getLimit());
        assertEquals(100, query("limit", "5000").getLimit());
        for (String bad : new String[] { "0", "-1", "x" }) {
            assertThrows(IllegalArgumentException.class, () -> query("limit", bad));
        }
    }

    private static CatalogRecord at(Geometry geometry) {
        CatalogRecord record = new CatalogRecord("1");
        record.setGeometry(geometry);
        return record;
    }

    private static CatalogRecord during(RecordTime time) {
        CatalogRecord record = new CatalogRecord("1");
        record.setTime(time);
        return record;
    }

    private static boolean matches(CatalogRecord record, String param, String value) {
        return query(param, value).matches(record);
    }

    private static RecordQuery query(String param, String value) {
        return new RecordQuery(Map.of(param, value), 10, 100);
    }

}
