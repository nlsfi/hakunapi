package fi.nls.hakunapi.source.flatgeobuf;

/**
 * The Column table fields of header.fbs this module uses
 */
public record FlatgeobufColumn(String name, byte type, boolean nullable, boolean unique) {

}
