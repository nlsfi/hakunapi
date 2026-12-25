package fi.nls.hakunapi.records;

import java.util.List;

/**
 * @param numberMatched how many records match in all, of those the one asking may see. null if not known
 * @param next opaque to the module and the client, comes back as {@link RecordQuery#getNext()}. null on the last page
 * @param language of the texts, for Content-Language. May be null
 */
public record RecordPage(List<CatalogRecord> records, Integer numberMatched, String next, String language) {

}
