package fi.nls.hakunapi.records;

import java.util.ArrayList;
import java.util.List;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.param.APIParam;
import fi.nls.hakunapi.core.param.BboxParam;
import fi.nls.hakunapi.core.param.DatetimeParam;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.param.LimitParam;

import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.Parameter.StyleEnum;
import io.swagger.v3.oas.models.parameters.PathParameter;
import io.swagger.v3.oas.models.parameters.QueryParameter;

/** What the resources take, and what the OpenAPI document says of it */
public class RecordsParams {

    public static final List<APIParam> ITEM = List.of(
            new Format(),
            new LangParam());

    public static final List<APIParam> ITEMS;
    static {
        List<APIParam> items = new ArrayList<>();
        items.add(new StringList("q", "Search terms, separated by commas. A record matches if its title, description or "
                + "a keyword has any of them. The words of one term must be together and in that order. Case does not matter."));
        items.add(new BboxParam());
        items.add(new DatetimeParam());
        items.add(new StringList("type", "Only records of these types"));
        items.add(new StringList("ids", "Only records with these ids"));
        items.add(new StringList("externalIds",
                "Only records with these identifiers of other systems: `scheme:value`, `value`, or `scheme:` for any of the scheme"));
        items.add(new LimitParam());
        items.add(new Next());
        items.addAll(ITEM);
        ITEMS = List.copyOf(items);
    }

    private RecordsParams() {
        // Constants only
    }

    /** Parameters of a path of the OpenAPI document */
    public static List<APIParam> withPath(List<APIParam> query, String... names) {
        List<APIParam> params = new ArrayList<>();
        for (String name : names) {
            params.add(new PathParam(name));
        }
        params.addAll(query);
        return params;
    }

    /** Not common: other APIs may have a parameter by the same name, and the names share one namespace */
    private abstract static class OwnParam implements APIParam {

        private final String name;

        private OwnParam(String name) {
            this.name = name;
        }

        @Override
        public String getParamName() {
            return name;
        }

        @Override
        public boolean isCommon() {
            return false;
        }

    }

    private static class PathParam extends OwnParam {

        private PathParam(String name) {
            super(name);
        }

        @Override
        public Parameter toParameter(FeatureServiceConfig service) {
            return new PathParameter().name(getParamName()).required(true).schema(new StringSchema());
        }

    }

    private static class StringList extends OwnParam {

        private final String description;

        private StringList(String name, String description) {
            super(name);
            this.description = description;
        }

        @Override
        public Parameter toParameter(FeatureServiceConfig service) {
            return new QueryParameter()
                    .name(getParamName())
                    .description(description)
                    .required(false)
                    .style(StyleEnum.FORM)
                    .explode(false)
                    .schema(new ArraySchema().items(new StringSchema()));
        }

    }

    private static class Next extends OwnParam {

        private Next() {
            super("next");
        }

        @Override
        public Parameter toParameter(FeatureServiceConfig service) {
            // Only from the next link
            return null;
        }

    }

    private static class Format extends OwnParam {

        private Format() {
            super("f");
        }

        @Override
        public Parameter toParameter(FeatureServiceConfig service) {
            StringSchema schema = new StringSchema();
            RecordsResponder.getFormats(service).forEach(schema::addEnumItemObject);
            return new QueryParameter()
                    .name(getParamName())
                    .description("The format of the response, before the Accept header")
                    .required(false)
                    .schema(schema);
        }

    }

}
