package fi.nls.hakunapi.records;

import java.util.List;
import java.util.Map;

import fi.nls.hakunapi.core.schemas.Component;
import fi.nls.hakunapi.core.schemas.Link;

import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.DateTimeSchema;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;

/** The OpenAPI schema of a page of records */
public class RecordCollectionSchema implements Component {

    @Override
    public String getComponentName() {
        return "recordCollectionGeoJSON";
    }

    @Override
    public Schema toSchema(Map<String, Schema> components) {
        if (!components.containsKey(getComponentName())) {
            Schema schema = new ObjectSchema()
                    .addProperty("type", new StringSchema().addEnumItem("FeatureCollection"))
                    .addProperty("timeStamp", new DateTimeSchema())
                    .addProperty("numberMatched", new IntegerSchema())
                    .addProperty("numberReturned", new IntegerSchema())
                    .addProperty("features", new ArraySchema().items(new RecordSchema().toSchema(components)))
                    .addProperty("links", new ArraySchema().items(new Link().toSchema(components)));
            schema.setRequired(List.of("type", "features"));
            components.put(getComponentName(), schema);
        }
        return new Schema<>().$ref(getComponentName());
    }

}
