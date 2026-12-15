package fi.nls.hakunapi.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.security.SecurityScheme.In;
import io.swagger.v3.oas.models.security.SecurityScheme.Type;

public class FeatureServiceConfigTest {

    @Test
    public void testApiKeyQueryParamFollowsSecuritySchemes() {
        FeatureServiceConfig service = newService();
        assertNull(service.getApiKeyQueryParam());

        Map<String, SecurityScheme> schemes = new LinkedHashMap<>();
        schemes.put("header", new SecurityScheme().type(Type.APIKEY).in(In.HEADER).name("X-Api-Key"));
        schemes.put("bearer", new SecurityScheme().type(Type.HTTP).scheme("bearer"));
        service.setSecuritySchemes(schemes);
        assertNull(service.getApiKeyQueryParam());

        schemes.put("query", new SecurityScheme().type(Type.APIKEY).in(In.QUERY).name("api-key"));
        service.setSecuritySchemes(schemes);
        assertEquals("api-key", service.getApiKeyQueryParam());

        service.setSecuritySchemes(null);
        assertNull(service.getApiKeyQueryParam());
    }

    @Test
    public void testConformanceClassesInEnumOrder() {
        FeatureServiceConfig service = newService();
        assertEquals(List.of(), service.getConformanceClasses());
        service.setConformanceClasses(List.of(ConformanceClass.CRS, ConformanceClass.Core, ConformanceClass.CRS));
        assertEquals(List.of(ConformanceClass.Core, ConformanceClass.CRS), service.getConformanceClasses());
    }

    private FeatureServiceConfig newService() {
        return new FeatureServiceConfig() {
            @Override
            public Collection<FeatureType> getCollections() {
                return null;
            }

            @Override
            public FeatureType getCollection(String name) {
                return null;
            }

            @Override
            public OutputFormat getOutputFormat(String f) {
                return null;
            }

            @Override
            public Collection<OutputFormat> getOutputFormats() {
                return null;
            }
        };
    }

}
