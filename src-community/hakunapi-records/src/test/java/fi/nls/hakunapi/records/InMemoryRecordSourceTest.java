package fi.nls.hakunapi.records;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

import fi.nls.hakunapi.core.extension.RequestContext;

public class InMemoryRecordSourceTest {

    private final List<CatalogRecord> records = new ArrayList<>();

    private final RecordSource source = new InMemoryRecordSource() {

        @Override
        public List<Catalog> getCatalogs(RequestContext request) {
            return List.of(new Catalog("c", null, null));
        }

        @Override
        protected Collection<CatalogRecord> getRecords(RequestContext request, String catalogId) {
            return List.copyOf(records);
        }

        @Override
        public void close() {
            // NOP
        }

    };

    /** Many share a title and some have none, so the order rests on the id too */
    @Test
    public void testEveryRecordIsOnOnePage() throws Exception {
        for (int i = 0; i < 10_000; i++) {
            records.add(record(Integer.toString(i * 7919 % 10_000), i % 10 == 0 ? null : "Title " + i % 13));
        }
        Set<String> seen = new HashSet<>();
        int pages = 0;
        String next = null;
        do {
            RecordPage page = find(next, 99);
            assertEquals(10_000, page.numberMatched().intValue());
            for (CatalogRecord record : page.records()) {
                assertTrue(record.getId(), seen.add(record.getId()));
            }
            pages++;
            next = page.next();
        } while (next != null);
        assertEquals(10_000, seen.size());
        assertEquals(102, pages);
    }

    @Test
    public void testChangesBetweenPagesMoveNothing() throws Exception {
        for (String id : new String[] { "b", "d", "f", "h" }) {
            records.add(record(id, id));
        }
        RecordPage first = find(null, 2);
        // One before the cursor comes, and the last one seen goes
        records.add(record("a", "a"));
        records.removeIf(record -> record.getId().equals("d"));
        RecordPage second = find(first.next(), 2);
        assertEquals(List.of("f", "h"), second.records().stream().map(CatalogRecord::getId).toList());
        assertNull(second.next());
    }

    @Test
    public void testBadCursor() {
        for (String bad : new String[] { "%%", "YWJj" }) {
            assertThrows(IllegalArgumentException.class, () -> find(bad, 2));
        }
    }

    private RecordPage find(String next, int limit) throws Exception {
        Map<String, String> params = new HashMap<>();
        params.put("next", next);
        return source.find(null, "c", new RecordQuery(params, limit, 1000));
    }

    private static CatalogRecord record(String id, String title) {
        CatalogRecord record = new CatalogRecord(id);
        record.setTitle(title);
        return record;
    }

}
