package fi.nls.hakunapi.records;

/** @param code RFC 5646 tag */
public record Language(String code, String name) {

    public Language(String code) {
        this(code, null);
    }

}
