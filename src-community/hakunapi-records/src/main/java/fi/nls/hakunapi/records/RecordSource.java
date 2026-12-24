package fi.nls.hakunapi.records;

import java.io.Closeable;
import java.util.List;

import fi.nls.hakunapi.core.extension.RequestContext;

/**
 * Where the records come from, written by the application. The source decides who sees what: a catalog or a record
 * that is not for the one asking is left out as if it did not exist. Called from many threads at once.
 * {@link InMemoryRecordSource} does all but the visibility for records that are in memory.
 */
public interface RecordSource extends Closeable {

    /** The catalogs the one asking may see. If this fails, the service goes on without them. */
    public List<Catalog> getCatalogs(RequestContext request) throws Exception;

    /**
     * A page of the records of a catalog that match the query. Pages must neither repeat nor skip a record.
     *
     * @param catalogId one of {@link #getCatalogs}
     * @throws IllegalArgumentException if {@link RecordQuery#getNext()} is not from this source, answered with 400
     */
    public RecordPage find(RequestContext request, String catalogId, RecordQuery query) throws Exception;

    /**
     * @return null if there is no such record for the one asking
     * @throws IllegalArgumentException if no record can have such an id, the same as null
     */
    public CatalogRecord get(RequestContext request, String catalogId, String recordId) throws Exception;

    /**
     * Whether everyone gets the same answers. If not, responses are {@code Cache-Control: private}, so that a shared
     * cache does not give one's answer to another.
     */
    public default boolean isPublic() {
        return false;
    }

}
