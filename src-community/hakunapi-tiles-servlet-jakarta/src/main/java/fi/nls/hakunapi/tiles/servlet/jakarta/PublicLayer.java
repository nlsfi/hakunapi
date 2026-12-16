package fi.nls.hakunapi.tiles.servlet.jakarta;

import java.util.Collection;

import fi.nls.hakunapi.core.FeatureType;

/** A layer name inside the encoded tiles; featureType describes its attributes and may be null. */
public record PublicLayer(String name, FeatureType featureType, Collection<String> tileMatrixIds) {
}
