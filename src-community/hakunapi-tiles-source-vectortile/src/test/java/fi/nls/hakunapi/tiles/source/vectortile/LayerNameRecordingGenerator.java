package fi.nls.hakunapi.tiles.source.vectortile;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.tiles.TileBody;

public class LayerNameRecordingGenerator implements VectorTileGenerator {
    static volatile List<FeatureType> lastCollections;
    static volatile List<String> lastLayerNames;
    static volatile int calls;

    @Override
    public String getType() {
        return "layer-recording";
    }

    @Override
    public Optional<TileBody> generate(TileContext ctx, List<FeatureType> collections,
            String mediaType, Map<String, String> requestParams) {
        return Optional.of(out -> {  });
    }

    @Override
    public Optional<TileBody> generate(TileContext ctx, List<FeatureType> collections,
            List<String> layerNames, String mediaType, Map<String, String> requestParams) {
        lastCollections = collections;
        lastLayerNames = layerNames;
        calls++;
        return Optional.of(out -> {  });
    }
}
