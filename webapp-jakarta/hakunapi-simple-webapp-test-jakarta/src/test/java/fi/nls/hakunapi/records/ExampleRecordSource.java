package fi.nls.hakunapi.records;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;

import fi.nls.hakunapi.core.extension.RequestContext;
import fi.nls.hakunapi.core.geom.HakunaGeometryFactory;
import fi.nls.hakunapi.core.i18n.LangNegotiation;
import fi.nls.hakunapi.core.schemas.Link;

/**
 * An example of a source: 20 records in Finnish and English. Everyone sees the catalog "data" and 15 of its records,
 * a user who has logged in all of them and the catalog "internal" too.
 */
public class ExampleRecordSource extends InMemoryRecordSource {

    public static final int PUBLIC_RECORDS = 15;
    public static final int RECORDS = 20;

    /** Its texts try to break out of the page */
    public static final String HOSTILE = "<script>alert(1)</script>";

    private static final List<String> LANGUAGES = List.of("fi", "en");

    @Override
    public List<Catalog> getCatalogs(RequestContext request) {
        List<Catalog> catalogs = new ArrayList<>();
        catalogs.add(new Catalog("data", "fi".equals(getLanguage(request, "data")) ? "Aineistot" : "Datasets",
                "What we have published", List.of("open data"), new double[] { 19, 59, 32, 71 },
                getLanguage(request, "data"),
                Map.of("license", "CC-BY-4.0", "updated", "2026-01-01T00:00:00Z")));
        if (request.headers().apply("X-Fail") != null) {
            throw new IllegalStateException("The source is down");
        }
        if (request.user() != null) {
            catalogs.add(new Catalog("internal", "Internal", null));
        }
        return catalogs;
    }

    @Override
    public CatalogRecord get(RequestContext request, String catalogId, String recordId) throws Exception {
        // As UUID.fromString would
        if (recordId.startsWith("!")) {
            throw new IllegalArgumentException("Not an id: " + recordId);
        }
        return super.get(request, catalogId, recordId);
    }

    @Override
    protected String getLanguage(RequestContext request, String catalogId) {
        return LangNegotiation.resolve(LANGUAGES, null, request.languages());
    }

    @Override
    protected Collection<CatalogRecord> getRecords(RequestContext request, String catalogId) {
        String lang = getLanguage(request, catalogId);
        int n = request.user() == null ? PUBLIC_RECORDS : RECORDS;
        List<CatalogRecord> records = new ArrayList<>(n);
        for (int i = 1; i <= n; i++) {
            records.add(create(i, lang));
        }
        return records;
    }

    private static CatalogRecord create(int i, String lang) {
        CatalogRecord record = new CatalogRecord("r" + i);
        record.setType(i % 5 == 0 ? "service" : "dataset");
        record.setTitle(("fi".equals(lang) ? "Aineisto " : "Dataset ") + i);
        record.setLanguage(new Language(lang));
        record.setLanguages(LANGUAGES.stream().map(Language::new).toList());
        record.setUpdated(Instant.parse("2026-01-01T00:00:00Z"));
        if (i == 1) {
            // The least a record can be, no place and no time
            return record;
        }
        record.setGeometry(HakunaGeometryFactory.GF.toGeometry(new Envelope(18 + i / 2.0, 19 + i / 2.0, 60, 61)));
        record.setTime(new RecordTime(LocalDate.of(2000 + i, 1, 1), i % 2 == 0 ? null : LocalDate.of(2000 + i, 12, 31)));
        if (i == 3) {
            // Two places
            record.setGeometry(HakunaGeometryFactory.GF.createGeometryCollection(new Geometry[] {
                    HakunaGeometryFactory.GF.createPoint(new Coordinate(19.75, 60.5)), record.getGeometry() }));
        }
        if (i == 2) {
            record.setTitle(HOSTILE);
            record.setDescription("</p>" + HOSTILE);
            record.setKeywords(List.of("\"><img src=x onerror=alert(1)>"));
            record.setProperty("homepage", "https://example.org/\"onmouseover=\"alert(1)");
            record.setLinks(List.of(new Link("javascript:alert(1)", "related", "text/html", HOSTILE)));
            return record;
        }
        record.setDescription("Climate\n change " + i);
        record.setKeywords(List.of("ilmasto", "climate"));
        record.setThemes(List.of(new Theme(List.of(new Theme.Concept("climatologyMeteorologyAtmosphere", "Climate")),
                "https://standards.iso.org/iso/19115")));
        record.setResourceLanguages(List.of(new Language("fi", "suomi")));
        record.setCreated(Instant.parse("2025-01-01T00:00:00Z"));
        record.setExternalIds(List.of(new ExternalId("inspire", "x" + i)));
        record.setFormats(List.of(new Format("GeoPackage", "application/geopackage+sqlite3")));
        record.setContacts(List.of(new Contact("Service desk", "Example Oy", null,
                List.of(new Contact.Email("gis@example.org")), List.of(new Contact.Phone("+358401234567")),
                List.of(new Contact.ContactLink("https://example.org", "about", "text/html")),
                List.of("pointOfContact", "publisher"))));
        record.setLicense("CC-BY-4.0");
        record.setRights("Example Oy");
        record.setProperty("scale", 10000);
        record.setProperty("lineage", Map.of("source", "survey", "checked", true));
        record.setLinks(List.of(new Link("https://example.org/iso/" + i, "describedby", "application/xml", "ISO 19139")));
        return record;
    }

    @Override
    public void close() {
        // NOP
    }

}
