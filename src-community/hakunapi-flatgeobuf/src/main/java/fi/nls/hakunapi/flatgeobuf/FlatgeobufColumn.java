package fi.nls.hakunapi.flatgeobuf;

/**
 * @param type a {@link ColumnType}
 */
public record FlatgeobufColumn(String name, byte type, boolean nullable, boolean unique, boolean primaryKey) {

}
