package fi.nls.hakunapi.flatgeobuf;

import java.util.List;

import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.SimpleFeatureType;

public class FlatgeobufMosaicFeatureType extends SimpleFeatureType {

    public final List<FlatgeobufFeatureType> tiles;

    public FlatgeobufMosaicFeatureType(List<FlatgeobufFeatureType> tiles) {
        this.tiles = tiles;
    }

    @Override
    public FeatureProducer getFeatureProducer() {
        return new FlatgeobufMosaicFeatureProducer();
    }

}
