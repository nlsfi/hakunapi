package fi.nls.hakunapi.flatgeobuf;

/**
 * The Crs table of header.fbs, by reference only: either org + code or
 * org + codeString (code 0)
 */
public record FlatgeobufCrs(String org, int code, String codeString) {

}
