package fi.nls.hakunapi.flatgeobuf;

import java.util.List;

/**
 * What {@link FlatgeobufEncoder} writes into the Header table. There is no
 * envelope and no index: neither is known while features are streamed.
 *
 * @param geometryType a {@link GeometryType}
 * @param featuresCount 0 if unknown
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
        FlatgeobufCrs crs) {

}
