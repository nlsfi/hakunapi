package fi.nls.hakunapi.simple.servlet.jakarta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import fi.nls.hakunapi.core.ConformanceClass;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.operation.FunctionsMetadataOperation;
import fi.nls.hakunapi.core.operation.GetFeatureByIdOperation;
import fi.nls.hakunapi.core.operation.GetFeaturesOperation;
import fi.nls.hakunapi.core.operation.GetQueryablesOperation;
import fi.nls.hakunapi.core.operation.GetSchemaOperation;
import fi.nls.hakunapi.core.operation.OperationImpl;
import fi.nls.hakunapi.core.schemas.CollectionInfo;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.FunctionsMetadataImpl;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.GetCollectionItemByIdOperation;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.GetCollectionItemsOperation;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.GetCollectionQueryablesImpl;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.GetCollectionSchemaImpl;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.GetItemsOperation;

/**
 * The OGC API - Features operations and conformance classes. Left out of a service that publishes no feature
 * collections, which then exposes neither the paths nor the conformance classes.
 */
public class FeaturesApiExtension implements ApiExtension {

    private final boolean htmlEnabled;

    public FeaturesApiExtension(boolean htmlEnabled) {
        this.htmlEnabled = htmlEnabled;
    }

    @Override
    public String getName() {
        return "OGC API - Features";
    }

    @Override
    public List<ConformanceClass> getConformanceClasses() {
        List<ConformanceClass> classes = new ArrayList<>();
        classes.add(ConformanceClass.COMMON_COLLECTIONS);
        classes.add(ConformanceClass.Core);
        classes.add(ConformanceClass.OpenAPI30);
        classes.add(ConformanceClass.GeoJSON);
        if (htmlEnabled) {
            classes.add(ConformanceClass.HTML);
        }
        classes.add(ConformanceClass.CRS);
        classes.add(ConformanceClass.GPKG);

        classes.add(ConformanceClass.QUERYABLES);
        classes.add(ConformanceClass.QUERYABLES_QUERY_PARAMETERS);
        classes.add(ConformanceClass.FILTER);
        classes.add(ConformanceClass.FEATURES_FILTER);

        classes.add(ConformanceClass.CQL2_TEXT);
        // classes.add(ConformanceClass.CQL2_JSON_ENCODING);
        classes.add(ConformanceClass.BASIC_CQL2);
        classes.add(ConformanceClass.ADVANCED_COMPARISON_OPERATORS);
        classes.add(ConformanceClass.CASE_INSENSITIVE_COMPARISON);
        classes.add(ConformanceClass.BASIC_SPATIAL_FUNCTIONS);
        classes.add(ConformanceClass.BAISC_SPATIAL_FUNCTIONS_PLUS);
        classes.add(ConformanceClass.SPATIAL_FUNCTIONS);
        classes.add(ConformanceClass.FUNCTIONS);
        return classes;
    }

    @Override
    public List<OperationImpl> getOperations() {
        List<OperationImpl> operations = new ArrayList<>();
        operations.add(new OperationImpl(new GetFeatureByIdOperation(), GetCollectionItemByIdOperation.class));
        operations.add(new OperationImpl(new GetFeaturesOperation(), GetCollectionItemsOperation.class));
        operations.add(new OperationImpl(new GetSchemaOperation(), GetCollectionSchemaImpl.class));
        operations.add(new OperationImpl(new GetQueryablesOperation(), GetCollectionQueryablesImpl.class));
        operations.add(new OperationImpl(new FunctionsMetadataOperation(), FunctionsMetadataImpl.class));
        // Experimental
        operations.add(new OperationImpl(new GetFeaturesOperation(), GetItemsOperation.class));
        return operations;
    }

    @Override
    public Map<Class<?>, Object> getInjectables() {
        return Map.of();
    }

    @Override
    public List<Link> getLandingPageLinks(String baseUrl, Map<String, String> queryParams) {
        return List.of();
    }

    @Override
    public List<Link> getCollectionLinks(FeatureType ft, String baseUrl, Map<String, String> queryParams) {
        return List.of();
    }

    @Override
    public List<CollectionInfo> getCollections(String baseUrl, Map<String, String> queryParams) {
        return List.of();
    }

    @Override
    public List<String> getCollectionIds(String resource) {
        return List.of();
    }

    @Override
    public Map<String, List<String>> getFormatMediaTypes() {
        return Map.of();
    }

    @Override
    public void close() {
        // NOP
    }
}
