package fi.nls.hakunapi.records;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.locationtech.jts.geom.Geometry;

import fi.nls.hakunapi.core.schemas.Link;

/**
 * A record of a catalog: the core properties of OGC API - Records and any others. Only the id is required.
 * Not to be changed once a source has handed it out.
 */
public class CatalogRecord {

    private static final Set<String> CORE_PROPERTIES = Set.of(
            "type", "title", "description", "keywords", "themes", "language", "languages", "resourceLanguages",
            "created", "updated", "externalIds", "formats", "contacts", "license", "rights");

    private final String id;
    private Geometry geometry;
    private RecordTime time;
    private String type;
    private String title;
    private String description;
    private List<String> keywords;
    private List<Theme> themes;
    private Language language;
    private List<Language> languages;
    private List<Language> resourceLanguages;
    private Instant created;
    private Instant updated;
    private List<ExternalId> externalIds;
    private List<Format> formats;
    private List<Contact> contacts;
    private String license;
    private String rights;
    private Map<String, Object> additional;
    private List<Link> links = List.of();

    public CatalogRecord(String id) {
        this.id = Objects.requireNonNull(id);
    }

    public String getId() {
        return id;
    }

    public Geometry getGeometry() {
        return geometry;
    }

    /** @param geometry where the resource is, WGS 84 longitude and latitude in this order. null or empty if nowhere */
    public void setGeometry(Geometry geometry) {
        this.geometry = geometry == null || geometry.isEmpty() ? null : geometry;
    }

    public RecordTime getTime() {
        return time;
    }

    public void setTime(RecordTime time) {
        this.time = time;
    }

    public String getType() {
        return type;
    }

    /** @param type the kind of the resource, such as dataset */
    public void setType(String type) {
        this.type = type;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public List<String> getKeywords() {
        return keywords;
    }

    public void setKeywords(List<String> keywords) {
        this.keywords = keywords;
    }

    public List<Theme> getThemes() {
        return themes;
    }

    public void setThemes(List<Theme> themes) {
        this.themes = themes;
    }

    public Language getLanguage() {
        return language;
    }

    /** @param language the language the texts of this record are in, which is also the Content-Language of its page */
    public void setLanguage(Language language) {
        this.language = language;
    }

    public List<Language> getLanguages() {
        return languages;
    }

    /** @param languages the languages the record is available in */
    public void setLanguages(List<Language> languages) {
        this.languages = languages;
    }

    public List<Language> getResourceLanguages() {
        return resourceLanguages;
    }

    /** @param resourceLanguages the languages of the resource itself */
    public void setResourceLanguages(List<Language> resourceLanguages) {
        this.resourceLanguages = resourceLanguages;
    }

    public Instant getCreated() {
        return created;
    }

    /** @param created when the record, not the resource, was created */
    public void setCreated(Instant created) {
        this.created = created;
    }

    public Instant getUpdated() {
        return updated;
    }

    /** @param updated when the record, not the resource, was last changed */
    public void setUpdated(Instant updated) {
        this.updated = updated;
    }

    public List<ExternalId> getExternalIds() {
        return externalIds;
    }

    public void setExternalIds(List<ExternalId> externalIds) {
        this.externalIds = externalIds;
    }

    public List<Format> getFormats() {
        return formats;
    }

    public void setFormats(List<Format> formats) {
        this.formats = formats;
    }

    public List<Contact> getContacts() {
        return contacts;
    }

    public void setContacts(List<Contact> contacts) {
        this.contacts = contacts;
    }

    public String getLicense() {
        return license;
    }

    /** @param license an SPDX license id, or "other" with a rel=license link */
    public void setLicense(String license) {
        this.license = license;
    }

    public String getRights() {
        return rights;
    }

    public void setRights(String rights) {
        this.rights = rights;
    }

    /**
     * Any other property, written next to the core ones.
     *
     * @param value anything Jackson can write
     */
    public void setProperty(String name, Object value) throws IllegalArgumentException {
        if (CORE_PROPERTIES.contains(name)) {
            throw new IllegalArgumentException("'" + name + "' is a core property, it has a setter");
        }
        if (additional == null) {
            additional = new LinkedHashMap<>();
        }
        additional.put(name, value);
    }

    public List<Link> getLinks() {
        return links;
    }

    /** @param links to the resource and to more about it. self, alternate, collection and profile are added when written */
    public void setLinks(List<Link> links) {
        this.links = new ArrayList<>(links);
    }

    Map<String, Object> getPropertiesJson() {
        Map<String, Object> json = new LinkedHashMap<>();
        put(json, "type", type);
        put(json, "title", title);
        put(json, "description", description);
        put(json, "keywords", keywords);
        put(json, "themes", themes);
        put(json, "language", language);
        put(json, "languages", languages);
        put(json, "resourceLanguages", resourceLanguages);
        put(json, "created", created == null ? null : created.toString());
        put(json, "updated", updated == null ? null : updated.toString());
        put(json, "externalIds", externalIds);
        put(json, "formats", formats);
        put(json, "contacts", contacts);
        put(json, "license", license);
        put(json, "rights", rights);
        if (additional != null) {
            json.putAll(additional);
        }
        return json;
    }

    // The schemas do not allow null, nor an empty list everywhere
    private static void put(Map<String, Object> json, String name, Object value) {
        if (value != null && !(value instanceof Collection<?> c && c.isEmpty())) {
            json.put(name, value);
        }
    }

}
