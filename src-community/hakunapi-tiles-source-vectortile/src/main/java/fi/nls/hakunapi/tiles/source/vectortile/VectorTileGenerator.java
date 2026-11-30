package fi.nls.hakunapi.tiles.source.vectortile;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.tiles.TileBody;

/** Produces the MVT body of a tile for a list of collections. */
public interface VectorTileGenerator {
    String getType();

    Optional<TileBody> generate(TileContext ctx, List<FeatureType> collections,
            String mediaType, Map<String, String> requestParams) throws Exception;

    /**
     * @param layerNames parallel to collections; a null element means the collection name is used
     */
    public default Optional<TileBody> generate(TileContext ctx, List<FeatureType> collections,
            List<String> layerNames, String mediaType, Map<String, String> requestParams)
            throws Exception {
        if (layerNames.size() != collections.size()) {
            throw new IllegalArgumentException("layerNames size " + layerNames.size()
                    + " does not match collections size " + collections.size());
        }
        for (int i = 0; i < collections.size(); i++) {
            String name = layerNames.get(i);
            if (name != null && !name.equals(collections.get(i).getName())) {
                throw new UnsupportedOperationException(getType() + " does not support layer names");
            }
        }
        return generate(ctx, collections, mediaType, requestParams);
    }

    public default boolean supportsBlocks() {
        return false;
    }

    public default List<byte[]> generateBlock(List<TileContext> ctxs,
            List<FeatureType> collections, double[] queryBox) throws Exception {
        throw new UnsupportedOperationException(getType() + " does not render blocks");
    }
}
