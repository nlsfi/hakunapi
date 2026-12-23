package fi.nls.hakunapi.core.schemas;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;

import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;

public class Root implements Component {

    private final String title;
    private final String description;
    private final String attribution;
    private final List<String> keywords;
    private final List<Link> links;

    public Root() {
        title = null;
        description = null;
        attribution = null;
        keywords = null;
        links = null;
    }

    private Root(String title, String description, String attribution, List<String> keywords, List<Link> links) {
        this.title = title;
        this.description = description;
        this.attribution = attribution;
        this.keywords = keywords;
        this.links = links;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    @JsonInclude(Include.NON_NULL)
    public String getAttribution() {
        return attribution;
    }

    @JsonInclude(Include.NON_EMPTY)
    public List<String> getKeywords() {
        return keywords;
    }

    public List<Link> getLinks() {
        return links;
    }

    @Override
    public String getComponentName() {
        return "root";
    }

    @Override
    public Schema toSchema(Map<String, Schema> components) {
        if (!components.containsKey(getComponentName())) {
            Schema schema = new ObjectSchema()
                    .name(getComponentName())
                    .addProperty("title", new StringSchema())
                    .addProperty("description", new StringSchema())
                    .addProperty("attribution", new StringSchema())
                    .addProperty("keywords", new ArraySchema().items(new StringSchema()))
                    .addProperty("links", new ArraySchema().items(new Link().toSchema(components).name("links")));
            schema.setRequired(Collections.singletonList("links"));
            components.put(getComponentName(), schema);
        }
        return new Schema<>().$ref(getComponentName());
    }

    public static class Builder {

        private final String title;
        private final String description;
        private final String base;
        private final String query;
        private final String lang;
        private final List<Link> links;
        private String attribution;
        private List<String> keywords;

        public Builder(String title, String description, String url, String query, String contentType) {
            this(title, description, url, query, contentType, null);
        }

        /**
         * @param lang the language this document is being served in, or null when
         *        the service is not localized. It is emitted as hreflang on the
         *        links that represent this document, so a client can tell which
         *        representation it received.
         */
        public Builder(String title, String description, String url, String query, String contentType, String lang) {
            this.title = title;
            this.description = description;
            this.base = url;
            this.query = query;
            this.lang = lang;
            this.links = new ArrayList<>();

            String href = base + "/" + query;
            String rel = "self";
            String linkTitle = "This document";

            this.links.add(new Link(href, rel, contentType, linkTitle, lang));
        }

        public Builder attribution(String attribution) {
            this.attribution = attribution;
            return this;
        }

        public Builder keywords(List<String> keywords) {
            this.keywords = keywords;
            return this;
        }

        public Builder alternate(String contentType) {
            String href = base + "/" + query;
            String rel = "alternate";
            String title = "This document";
            links.add(new Link(href, rel, contentType, title, lang));
            return this;
        }

        public Builder api(String contentType) {
            String href = base + "/api" + query;
            String rel = "service-desc";
            String title = "the API definition";
            links.add(new Link(href, rel, contentType, title));
            return this;
        }

        public Builder conformance(String contentType) {
            String href = base + "/conformance" + query;
            String rel = "conformance";
            String title = "OGC API conformance classes implemented by this server";
            links.add(new Link(href, rel, contentType, title));
            return this;
        }

        public Builder collections(String contentType) {
            String href = base + "/collections" + query;
            String rel = "data";
            String title = "Information about the feature collections";
            links.add(new Link(href, rel, contentType, title));
            return this;
        }

        public Builder additionalLinks(List<Link> additional) {
            links.addAll(additional);
            return this;
        }

        public Root build() {
            return new Root(title, description, attribution, keywords, links);
        }

    }

}
