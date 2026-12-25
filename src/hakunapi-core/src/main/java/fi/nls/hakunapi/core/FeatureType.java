package fi.nls.hakunapi.core;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.param.GetFeatureParam;
import fi.nls.hakunapi.core.projection.ProjectionTransformerFactory;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.schemas.Link;
import io.swagger.v3.oas.models.media.Schema;

public interface FeatureType {

    public String getName();
    public String getNS();
    public String getSchemaLocation();
    public String getTitle();
    public String getDescription();
    /** Source credit, may contain HTML; null if not set. */
    public default String getAttribution() { return null; }
    public default List<String> getKeywords() { return Collections.emptyList(); }
    public Map<String, Object> getMetadata();

    public HakunaProperty getId();
    public HakunaPropertyGeometry getGeom();
    public List<HakunaProperty> getProperties();
    public default List<HakunaProperty> getSchemaProperties() { return getProperties(); } 
    public List<HakunaProperty> getQueryableProperties();
    public List<DatetimeProperty> getDatetimeProperties();

    @Deprecated
    public default boolean isWriteNullProperties() {
        return true;
    }

    public double[] getSpatialExtent();
    public Instant[] getTemporalExtent();

    public List<GetFeatureParam> getParameters();
    public default List<GetFeatureParam> getConformanceParams(List<GetFeatureParam> conformanceSpecificParams) {
        return conformanceSpecificParams;
    }
    public List<Filter> getStaticFilters();
    
    public ProjectionTransformerFactory getProjectionTransformerFactory();
    public default boolean isSourceWillProject() {
        return false;
    }

    public PaginationStrategy getPaginationStrategy();
    public default List<OrderBy> getDefaultOrderBy() {
        return Collections.emptyList();
    }

    public FeatureProducer getFeatureProducer();

    /**
     * Changes when anything that the items are made of changes: the data, but also the configuration, the templates and
     * the version of Hakunapi. With one the items have an ETag, and a client that has them already gets 304 without a query.
     *
     * @return null if not known
     */
    public default String getVersion() {
        return null;
    }

    public default CacheSettings getCacheSettings() {
        return null;
    }

    public default List<Link> getAdditionalLinks() {
        return Collections.emptyList();
    }

    public default Map<String, Schema<?>> getLangToSchema() {
        return Collections.emptyMap();
    }

}
