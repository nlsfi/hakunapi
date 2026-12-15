package fi.nls.hakunapi.flatgeobuf;

/**
 * ColumnType enum of the FlatGeobuf spec, src/fbs/header.fbs in
 * https://github.com/flatgeobuf/flatgeobuf. Only the types this module writes.
 */
public final class ColumnType {

    public static final byte Bool = 2;
    public static final byte Int = 5;
    public static final byte Long = 7;
    public static final byte Float = 9;
    public static final byte Double = 10;
    public static final byte String = 11;
    public static final byte Json = 12;
    public static final byte DateTime = 13;

    private ColumnType() {}

}
