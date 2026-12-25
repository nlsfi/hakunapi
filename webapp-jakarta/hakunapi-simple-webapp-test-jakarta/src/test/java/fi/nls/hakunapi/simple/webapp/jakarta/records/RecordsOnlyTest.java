package fi.nls.hakunapi.simple.webapp.jakarta.records;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;

import jakarta.ws.rs.core.Application;

import org.junit.Test;

import com.jayway.jsonpath.JsonPath;

/** Records in a service without Features, where the module brings the resources itself */
public class RecordsOnlyTest extends RecordsTestBase {

    @Override
    protected Application configure() {
        return boot("hakuna_records_only/hakuna.properties");
    }

    @Test
    public void test() {
        assertEquals(List.of("data"), JsonPath.read(json(target("/collections"), null), "$.collections[*].id"));
        assertEquals(10, (int) JsonPath.read(json(target("/collections/data/items"), null), "$.numberReturned"));
        assertEquals("r3", JsonPath.read(json(target("/collections/data/items/r3"), null), "$.id"));
        assertEquals(404, target("/collections/internal/items").request().get().getStatus());
        assertEquals(200, target("/collections/data/items").request().head().getStatus());

        List<String> classes = JsonPath.read(json(target("/conformance"), null), "$.conformsTo[*]");
        // The searchable catalog requires it
        assertTrue(classes.contains("http://www.opengis.net/spec/ogcapi-features-1/1.0/conf/core"));
        JsonPath.read(target("/api").request().get(String.class), "$.paths['/collections/{catalogId}/items'].get");
    }

}
