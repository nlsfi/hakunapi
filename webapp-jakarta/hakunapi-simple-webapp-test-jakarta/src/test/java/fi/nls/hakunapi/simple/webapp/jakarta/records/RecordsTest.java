package fi.nls.hakunapi.simple.webapp.jakarta.records;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.Response;

import org.junit.Test;

import com.jayway.jsonpath.JsonPath;
import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;

import fi.nls.hakunapi.records.ExampleRecordSource;

/** Records in the same service as Features */
public class RecordsTest extends RecordsTestBase {

    private static final String GEOJSON = "application/geo+json";
    private static final String ITEMS = "/collections/data/items";

    @Override
    protected Application configure() {
        return boot("hakuna_records/hakuna.properties");
    }

    @Test
    public void testResponsesAreValid() throws Exception {
        assertValid("records-recordCollectionGeoJSON", json(target(ITEMS).queryParam("limit", 100), null));
        for (int i = 1; i <= 3; i++) {
            Response r = target(ITEMS + "/r" + i).request().get();
            assertEquals(GEOJSON, r.getMediaType().toString());
            assertValid("records-recordGeoJSON", r.readEntity(String.class));
        }
        Response r = target("/collections/data").request("application/ogc-catalog+json").get();
        assertEquals("application/ogc-catalog+json", r.getMediaType().toString());
        assertValid("records-catalog", r.readEntity(String.class));
        // The schemas do notice something
        assertFalse(validate("records-recordGeoJSON", "{\"type\":\"Feature\",\"id\":\"1\",\"geometry\":null,"
                + "\"properties\":{\"title\":1}}").isEmpty());
        assertFalse(validate("records-catalog", "{\"id\":\"1\",\"links\":[]}").isEmpty());
    }

    @Test
    public void testCatalog() {
        String catalog = json(target("/collections/data"), null);
        assertEquals("record", JsonPath.read(catalog, "$.itemType"));
        assertEquals("Collection", JsonPath.read(catalog, "$.type"));
        assertEquals("CC-BY-4.0", JsonPath.read(catalog, "$.license"));
        for (String rel : new String[] { "self", "alternate", "items" }) {
            assertFalse(rel, links(catalog, rel).isEmpty());
        }
        String collections = json(target("/collections"), null);
        assertEquals(List.of("fence", "data"), JsonPath.read(collections, "$.collections[*].id"));

        // In the language of the source, which the service does not have, and the links keep it
        for (String type : new String[] { "application/json", "text/html" }) {
            Response r = target("/collections/data").queryParam("lang", "en").request(type).get();
            assertEquals("en", r.getHeaderString("Content-Language"));
            String body = r.readEntity(String.class);
            assertTrue(body, body.contains("Datasets"));
            assertTrue(body, body.contains("collections/data/items?lang=en\""));
        }

        // The media type is only for catalogs
        for (String accept : new String[] { ";q=1.0", ", application/json;q=0.5" }) {
            Response r = target("/collections/data").request("application/ogc-catalog+json" + accept).get();
            assertEquals("application/ogc-catalog+json", r.getMediaType().toString());
        }
        assertEquals("text/html", target("/collections/fence").request("application/ogc-catalog+json, text/html;q=0.5")
                .get().getMediaType().toString());
        assertEquals(406, target("/collections/fence").request("application/ogc-catalog+json").get().getStatus());
        assertEquals("application/json", target("/collections/data").request().get().getMediaType().toString());
        assertTrue(html("/collections/data").contains("href=\"collections/data/items?lang=fi\""));
    }

    @Test
    public void testLinks() {
        String record = json(target(ITEMS + "/r3"), null);
        String url = "https://localhost/hakuna" + ITEMS + "/r3";
        assertEquals(List.of(url), links(record, "self"));
        assertEquals(List.of(url + "?f=html"), links(record, "alternate"));
        assertEquals(List.of("https://localhost/hakuna/collections/data"), links(record, "collection"));
        assertEquals(List.of("http://www.opengis.net/def/profile/OGC/0/ogc-record"), links(record, "profile"));
        assertEquals(List.of("https://example.org/iso/3"), links(record, "describedby"));
    }

    @Test
    public void testPaging() {
        Set<String> seen = new HashSet<>();
        WebTarget page = target(ITEMS).queryParam("limit", 4).queryParam("type", "dataset").queryParam("lang", "en");
        int pages = 0;
        while (page != null) {
            String json = json(page, null);
            assertEquals(12, (int) JsonPath.read(json, "$.numberMatched"));
            List<String> ids = JsonPath.read(json, "$.features[*].id");
            assertEquals(ids.size(), (int) JsonPath.read(json, "$.numberReturned"));
            ids.forEach(id -> assertTrue(id, seen.add(id)));
            pages++;
            List<String> next = links(json, "next");
            page = next.isEmpty() ? null : target(ITEMS);
            if (page != null) {
                String query = next.get(0).substring(next.get(0).indexOf('?') + 1);
                for (String param : query.split("&")) {
                    page = page.queryParam(param.split("=")[0], param.split("=")[1]);
                }
            }
        }
        assertEquals(12, seen.size());
        assertEquals(3, pages);
    }

    @Test
    public void testSearch() {
        assertEquals(13, count("q", "climate change"));
        assertEquals(2, count("ids", "r3,r4,r99"));
        assertEquals(3, count("type", "service"));
        assertEquals(1, count("externalIds", "inspire:x3"));
        // and the one with no place or time
        assertEquals(2, count("bbox", "19,60,19,60"));
        assertEquals(1 + 2, count("datetime", "2003-06-01T00:00:00Z"));
        assertEquals(1, (int) JsonPath.read(json(target(ITEMS).queryParam("q", "climate").queryParam("ids", "r2,r3"), null), "$.numberMatched"));
    }

    @Test
    public void testErrors() {
        String[][] bad = { { "bbox", "1,2" }, { "datetime", "x" }, { "limit", "0" }, { "next", "x" }, { "filter", "a=1" }, { "f", "geojsonx" }, { "ids", "," } };
        for (String[] param : bad) {
            Response r = target(ITEMS).queryParam(param[0], param[1]).request().get();
            assertEquals(param[0], 400, r.getStatus());
            assertEquals("400", JsonPath.read(r.readEntity(String.class), "$.code"));
        }
        assertEquals(400, target(ITEMS + "/r1").queryParam("q", "a").request().get().getStatus());
        assertEquals(400, target(ITEMS).queryParam("ids", "r1", "r3").request().get().getStatus());
        assertEquals(404, target(ITEMS + "/!r1").request().get().getStatus());
        assertEquals(404, target(ITEMS + "/r99").request().get().getStatus());
        assertEquals(404, target("/collections/nope/items").request().get().getStatus());
        assertEquals(404, target("/collections/nope/items/1").request().get().getStatus());
        assertEquals(406, target(ITEMS).request("image/png").get().getStatus());
    }

    /** Two who ask the same address get different answers, and neither one's is for a shared cache */
    @Test
    public void testRequesterSeesTheirOwn() {
        assertEquals(ExampleRecordSource.PUBLIC_RECORDS, (int) JsonPath.read(json(target(ITEMS), null), "$.numberMatched"));
        assertEquals(ExampleRecordSource.RECORDS, (int) JsonPath.read(json(target(ITEMS), "anna"), "$.numberMatched"));

        assertEquals(200, get(target(ITEMS + "/r20"), "anna").getStatus());
        Response hidden = get(target(ITEMS + "/r20"), null);
        assertEquals(404, hidden.getStatus());
        assertEquals("private", hidden.getHeaderString("Cache-Control"));
        assertEquals(0, count("ids", "r20"));

        // A hidden catalog cannot be told from one that does not exist
        Response catalog = get(target("/collections/internal/items"), null);
        Response unknown = get(target("/collections/nope/items"), null);
        assertEquals(404, catalog.getStatus());
        assertEquals(unknown.readEntity(String.class), catalog.readEntity(String.class));
        assertEquals(404, get(target("/collections/internal"), null).getStatus());
        assertEquals("private", get(target("/collections/internal"), null).getHeaderString("Cache-Control"));
        assertEquals(200, get(target("/collections/internal"), "anna").getStatus());
        assertEquals(200, get(target("/collections/internal/items"), "anna").getStatus());
        assertFalse(json(target("/collections"), null).contains("internal"));
        assertTrue(json(target("/collections"), "anna").contains("internal"));
        assertFalse(target("/api").request().get(String.class).contains("internal"));

        for (String path : new String[] { "/collections", "/collections/data", ITEMS, ITEMS + "/r1" }) {
            assertEquals(path, "private", get(target(path), null).getHeaderString("Cache-Control"));
        }
        assertTrue(get(target(ITEMS), null).getHeaderString("Vary").startsWith("Accept, Accept-Language"));
    }

    @Test
    public void testLanguage() {
        Response r = target(ITEMS + "/r3").request().header("Accept-Language", "sv, en;q=0.5").get();
        assertEquals("en", r.getHeaderString("Content-Language"));
        assertEquals("Dataset 3", JsonPath.read(r.readEntity(String.class), "$.properties.title"));

        r = target(ITEMS).queryParam("lang", "fi").request().header("Accept-Language", "en").get();
        assertEquals("fi", r.getHeaderString("Content-Language"));
        String json = r.readEntity(String.class);
        assertTrue(json.contains("Aineisto 3"));
        // Links keep it
        List<String> self = JsonPath.read(json, "$.features[0].links[?(@.rel == 'self')].href");
        assertTrue(self.get(0).endsWith("?lang=fi"));
    }

    @Test
    public void testHtml() {
        for (String page : new String[] { html(ITEMS), html(ITEMS + "/r2"), html(ITEMS + "/r3") }) {
            assertFalse(page, page.contains("<script"));
            assertFalse(page, page.contains("<img"));
            assertFalse(page, page.contains("\"onmouseover"));
            assertFalse(page, page.contains("href=\"javascript:"));
            // Nothing to fetch
            assertFalse(page, page.matches("(?s).*<[^>]* src=.*"));
            assertFalse(page, page.contains("<link"));
        }
        String page = html(ITEMS + "/r2");
        assertTrue(page, page.contains("<h1>&lt;script&gt;alert(1)&lt;/script&gt;</h1>"));
        assertTrue(page, page.contains("Polygon [[[19, 60], "));
        page = html(ITEMS + "/r3");
        for (String expected : new String[] { "gis@example.org", "10000", "survey", "19.75", "2003-12-31", "pointOfContact",
                "<a href=\"https://example.org/iso/3\" rel=\"describedby\">ISO 19139</a>",
                "<a href=\"https://localhost/hakuna/collections/data\">" }) {
            assertTrue(expected + " " + page, page.contains(expected));
        }
        page = target(ITEMS).queryParam("q", "\"><b>").queryParam("lang", "en").request("text/html").get(String.class);
        assertTrue(page, page.contains("name=\"q\" value=\"&quot;&gt;&lt;b&gt;\""));
        assertTrue(page, page.contains("<input type=\"hidden\" name=\"lang\" value=\"en\">"));
    }

    @Test
    public void testFailingSourceLeavesFeatures() {
        Response r = target("/collections").request().header("X-Fail", "1").get();
        assertEquals(200, r.getStatus());
        assertEquals(List.of("fence"), JsonPath.read(r.readEntity(String.class), "$.collections[*].id"));
        r = target(ITEMS).request().header("X-Fail", "1").get();
        assertEquals(500, r.getStatus());
        assertFalse(r.readEntity(String.class).contains("down"));
    }

    @Test
    public void testFeaturesAsBefore() {
        assertEquals(1, (int) JsonPath.read(json(target("/collections/fence/items"), null), "$.numberReturned"));
        assertEquals(200, target("/collections/fence/items/1").request().get().getStatus());
        assertEquals(200, target("/collections/fence/items").request().head().getStatus());

        Response head = target(ITEMS).request().head();
        assertEquals(200, head.getStatus());
        assertFalse(head.hasEntity() && !head.readEntity(String.class).isEmpty());
    }

    @Test
    public void testConformanceAndApi() {
        List<String> classes = JsonPath.read(json(target("/conformance"), null), "$.conformsTo[*]");
        String records = "http://www.opengis.net/spec/ogcapi-records-1/1.0/conf/";
        for (String name : new String[] { "record-core", "record-collection", "record-core-query-parameters", "record-api",
                "searchable-catalog", "json", "html", "oas30" }) {
            assertTrue(name, classes.contains(records + name));
        }
        assertEquals(classes.size(), new HashSet<>(classes).size());

        String api = target("/api").request().get(String.class);
        String get = "$.paths['/collections/{catalogId}/items'].get";
        List<String> params = JsonPath.read(api, get + ".parameters[*].name");
        assertTrue(params.toString(), params.containsAll(List.of("catalogId", "q", "type", "ids", "externalIds")));
        assertEquals("#/components/schemas/recordCollectionGeoJSON",
                JsonPath.read(api, get + ".responses.200.content['application/geo+json'].schema.$ref"));
        JsonPath.read(api, "$.paths['/collections/{catalogId}/items/{recordId}'].get");
        JsonPath.read(api, "$.paths['/collections/fence/items'].get");
    }

    private int count(String param, String value) {
        return JsonPath.read(json(target(ITEMS).queryParam(param, value), null), "$.numberMatched");
    }

    private String html(String path) {
        Response r = target(path).request("text/html").get();
        assertEquals(200, r.getStatus());
        assertEquals("text", r.getMediaType().getType());
        assertEquals("html", r.getMediaType().getSubtype());
        return r.readEntity(String.class);
    }

    private static void assertValid(String schema, String json) throws IOException {
        List<?> errors = validate(schema, json);
        assertTrue(errors + " " + json, errors.isEmpty());
    }

    private static List<?> validate(String schema, String json) throws IOException {
        try (InputStream in = RecordsTest.class.getResourceAsStream("/hakuna_records/schemas.json")) {
            String schemas = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String root = schemas.replaceFirst("\\{", "{\"\\$ref\": \"#/\\$defs/" + schema + "\",");
            return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(root)
                    .validate(json, InputFormat.JSON);
        }
    }

}
