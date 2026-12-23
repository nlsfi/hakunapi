package fi.nls.hakunapi.tiles.source.wmts;

import java.time.Duration;
import java.util.Map;
import java.util.Set;

import fi.nls.hakunapi.tiles.TileMatrixSet;

/** tmsNames maps hakunapi tile matrix set id to upstream name; urlTemplate is null when kvp. */
public record WmtsConfig(
        String baseUrl,
        String layer,
        String style,
        String format,
        boolean kvp,
        String urlTemplate,
        Map<String, String> tmsNames,
        Map<String, TileMatrixSet> tileMatrixSets,
        Map<String, String> queryParams,
        Set<String> passthrough,
        Duration readTimeout) {
}
