package fi.nls.hakunapi.core.param;

import java.util.ArrayList;
import java.util.List;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.Parameter.StyleEnum;
import io.swagger.v3.oas.models.parameters.QueryParameter;

/** Leaves the geometries out of the response, or gives only their bounding boxes. Not a part of any OGC standard. */
public class GeometryModeParam implements GetFeatureParam {

    public static final String PARAM_NAME = "geometry-mode";

    private static final String FULL = "full";
    private static final String BBOX = "bbox";
    private static final String NONE = "none";

    private static final String DESCRIPTION = "What to return of the geometry of a feature: all of it (full), only its"
            + " bounding box in the CRS of the response as the member bbox (bbox), or nothing (none)."
            + " Formats other than GeoJSON always return all of it.";

    @Override
    public String getParamName() {
        return PARAM_NAME;
    }

    @Override
    public Parameter toParameter(FeatureServiceConfig service) {
        StringSchema schema = new StringSchema();
        schema.setEnum(List.of(FULL, BBOX, NONE));
        schema.setDefault(FULL);
        return new QueryParameter()
                .name(getParamName())
                .style(StyleEnum.FORM)
                .explode(false)
                .required(false)
                .description(DESCRIPTION)
                .schema(schema);
    }

    @Override
    public void modify(FeatureServiceConfig service, GetFeatureRequest request, String value) throws IllegalArgumentException {
        if (value == null || value.isEmpty()) {
            return;
        }
        if (!FULL.equals(value) && !BBOX.equals(value) && !NONE.equals(value)) {
            throw new IllegalArgumentException("Invalid value for '" + PARAM_NAME + "' - expected full, bbox or none");
        }
        // The links to the other formats and pages keep it also when this format does not know it
        request.addQueryParam(getParamName(), value);
        if (FULL.equals(value) || request.getFormat() == null || !request.getFormat().isGeometryModeSupported()) {
            return;
        }
        for (GetFeatureCollection c : request.getCollections()) {
            HakunaPropertyGeometry geom = c.getFt().getGeom();
            List<HakunaProperty> properties = new ArrayList<>(c.getProperties().size());
            for (HakunaProperty p : c.getProperties()) {
                if (p != geom) {
                    properties.add(p);
                } else if (BBOX.equals(value)) {
                    properties.add(geom.withPropertyWriter((vp, i, writer) ->
                            writer.writeGeometryBbox(geom.getName(), vp.isNull(i) ? null : vp.getHakunaGeometry(i))));
                }
            }
            c.setProperties(properties);
        }
    }

    @Override
    public int priority() {
        return 10; // Run after PropertiesParam and SortbyParam, they set the properties
    }

}
