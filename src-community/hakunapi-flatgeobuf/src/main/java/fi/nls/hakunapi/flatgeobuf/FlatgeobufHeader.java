package fi.nls.hakunapi.flatgeobuf;

import java.util.List;

/**
 * What {@link FlatgeobufEncoder} writes into the Header table
 *
 * @param geometryType a {@link GeometryType}
 * @param featuresCount 0 if unknown
 * @param indexNodeSize 0 for no index
 * @param envelope minX, minY, maxX, maxY of all features, null if unknown
 * @param crs null if unknown
 */
public record FlatgeobufHeader(
        String name,
        String title,
        String description,
        byte geometryType,
        boolean hasZ,
        boolean hasM,
        List<FlatgeobufColumn> columns,
        long featuresCount,
        int indexNodeSize,
        double[] envelope,
        FlatgeobufCrs crs) {

    /**
     * Header of a file without an index
     */
    public FlatgeobufHeader(String name, String title, String description, byte geometryType, boolean hasZ, boolean hasM,
            List<FlatgeobufColumn> columns, long featuresCount, FlatgeobufCrs crs) {
        this(name, title, description, geometryType, hasZ, hasM, columns, featuresCount, 0, null, crs);
    }

    public FlatgeobufHeader withIndex(long featuresCount, int indexNodeSize, double[] envelope) {
        return new FlatgeobufHeader(name, title, description, geometryType, hasZ, hasM, columns, featuresCount, indexNodeSize, envelope, crs);
    }

}
