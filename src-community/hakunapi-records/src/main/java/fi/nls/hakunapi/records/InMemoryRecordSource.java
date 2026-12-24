package fi.nls.hakunapi.records;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import fi.nls.hakunapi.core.extension.RequestContext;

/**
 * Searches and pages through records that are in memory, in the order of title and id. A page starts after the last
 * record of the previous one, so records that come and go in the meantime do not move the others.
 */
public abstract class InMemoryRecordSource implements RecordSource {

    private static final char SEPARATOR = '\0';

    private static final Comparator<CatalogRecord> ORDER = Comparator.comparing(InMemoryRecordSource::getSortKey)
            .thenComparing(CatalogRecord::getId);

    /**
     * The records of the catalog that the one asking may see, in their language, in any order. Their ids are unique.
     */
    protected abstract Collection<CatalogRecord> getRecords(RequestContext request, String catalogId) throws Exception;

    /** The language {@link #getRecords} gives for this request, for Content-Language. null if not known */
    protected String getLanguage(RequestContext request, String catalogId) {
        return null;
    }

    @Override
    public RecordPage find(RequestContext request, String catalogId, RecordQuery query) throws Exception {
        CatalogRecord previous = query.getNext() == null ? null : fromCursor(query.getNext());

        int numberMatched = 0;
        List<CatalogRecord> rest = new ArrayList<>();
        for (CatalogRecord record : getRecords(request, catalogId)) {
            if (query.matches(record)) {
                numberMatched++;
                if (previous == null || ORDER.compare(record, previous) > 0) {
                    rest.add(record);
                }
            }
        }
        rest.sort(ORDER);

        boolean last = rest.size() <= query.getLimit();
        List<CatalogRecord> page = last ? rest : rest.subList(0, query.getLimit());
        String next = last ? null : toCursor(page.get(page.size() - 1));
        return new RecordPage(page, numberMatched, next, getLanguage(request, catalogId));
    }

    @Override
    public CatalogRecord get(RequestContext request, String catalogId, String recordId) throws Exception {
        for (CatalogRecord record : getRecords(request, catalogId)) {
            if (record.getId().equals(recordId)) {
                return record;
            }
        }
        return null;
    }

    private static String getSortKey(CatalogRecord record) {
        return record.getTitle() == null ? "" : record.getTitle().toLowerCase(Locale.ROOT);
    }

    private static String toCursor(CatalogRecord record) {
        String cursor = getSortKey(record) + SEPARATOR + record.getId();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(cursor.getBytes(StandardCharsets.UTF_8));
    }

    private static CatalogRecord fromCursor(String next) throws IllegalArgumentException {
        String cursor;
        try {
            cursor = new String(Base64.getUrlDecoder().decode(next), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid value for 'next'");
        }
        int i = cursor.lastIndexOf(SEPARATOR);
        if (i < 0) {
            throw new IllegalArgumentException("Invalid value for 'next'");
        }
        CatalogRecord record = new CatalogRecord(cursor.substring(i + 1));
        record.setTitle(cursor.substring(0, i));
        return record;
    }

}
