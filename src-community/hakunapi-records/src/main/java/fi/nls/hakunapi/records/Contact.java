package fi.nls.hakunapi.records;

import java.util.List;

/** Either name or organization is required, the rest may be null */
public record Contact(String name, String organization, String position, List<Email> emails, List<Phone> phones,
        List<ContactLink> links, List<String> roles) {

    public record Email(String value) {

    }

    /** @param value as +358401234567 */
    public record Phone(String value) {

    }

    public record ContactLink(String href, String rel, String type) {

    }

}
