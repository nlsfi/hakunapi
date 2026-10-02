package fi.nls.hakunapi.flatgeobuf;

/**
 * GeometryType enum of the FlatGeobuf spec, src/fbs/header.fbs in
 * https://github.com/flatgeobuf/flatgeobuf. The values 0-7 equal the WKB type
 * codes, and so HakunaGeometryType.wkbType. The curve and surface types (8-17)
 * are left out, nothing here writes them.
 */
public final class GeometryType {

    public static final byte Unknown = 0;
    public static final byte Point = 1;
    public static final byte LineString = 2;
    public static final byte Polygon = 3;
    public static final byte MultiPoint = 4;
    public static final byte MultiLineString = 5;
    public static final byte MultiPolygon = 6;
    public static final byte GeometryCollection = 7;

    private GeometryType() {}

}
