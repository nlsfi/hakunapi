package fi.nls.hakunapi.records;

import java.util.List;

/** Concepts of a controlled vocabulary, such as the topic categories of ISO 19115. Neither may be empty. */
public record Theme(List<Concept> concepts, String scheme) {

    /** Only id is required */
    public record Concept(String id, String title, String description, String url) {

        public Concept(String id, String title) {
            this(id, title, null, null);
        }

    }

}
