package fi.nls.hakunapi.core.extension;

import java.nio.file.Path;
import java.util.Map;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.config.HakunaConfigParser;

public record ApiExtensionContext(HakunaConfigParser config, Path configPath,
        Map<String, FeatureType> collections, Map<String, FeatureType> dataCollections) {

    /**
     * collections are the ones the service publishes; dataCollections are all configured ones, which can
     * be more when some only back other APIs.
     */
    public ApiExtensionContext(HakunaConfigParser config, Path configPath, Map<String, FeatureType> collections) {
        this(config, configPath, collections, collections);
    }
}
