package fi.nls.hakunapi.records;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import fi.nls.hakunapi.core.schemas.CollectionInfo;

/**
 * A collection of records, published at /collections/{id}.
 *
 * @param id letters, digits and - . _ ~ only, and not the id of a feature collection
 * @param language tag of the language of the texts, for Content-Language. May be null
 * @param bbox of what the records are about, WGS 84: west, south, east, north. May be null
 * @param properties other properties of a catalog: license, updated, contacts, ... Anything Jackson can write
 */
public record Catalog(String id, String title, String description, List<String> keywords, double[] bbox,
        String language, Map<String, Object> properties) {

    // As is in the path of an URL
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9._~-]+");

    public Catalog {
        if (!ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid catalog id '" + id + "'");
        }
        keywords = keywords == null ? List.of() : keywords;
        properties = properties == null ? Map.of() : properties;
        properties.keySet().forEach(CollectionInfo::checkPropertyName);
        if (properties.containsKey("type")) {
            throw new IllegalArgumentException("The type of a catalog is always Collection");
        }
    }

    public Catalog(String id, String title, String description) {
        this(id, title, description, null, null, null, null);
    }

}
