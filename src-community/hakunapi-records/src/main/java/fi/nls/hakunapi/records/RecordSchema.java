package fi.nls.hakunapi.records;

import java.util.List;
import java.util.Map;

import fi.nls.hakunapi.core.schemas.Component;

import io.swagger.v3.oas.models.media.Schema;

/** The OpenAPI schema of a record, the one of the standard */
public class RecordSchema implements Component {

    private static final String REF = "https://schemas.opengis.net/ogcapi/records/part1/1.0/openapi/schemas/recordGeoJSON.yaml";

    @Override
    public String getComponentName() {
        return "recordGeoJSON";
    }

    @Override
    public Schema toSchema(Map<String, Schema> components) {
        components.computeIfAbsent(getComponentName(), __ -> new Schema<>().allOf(List.of(new Schema<>().$ref(REF))));
        return new Schema<>().$ref(getComponentName());
    }

}
