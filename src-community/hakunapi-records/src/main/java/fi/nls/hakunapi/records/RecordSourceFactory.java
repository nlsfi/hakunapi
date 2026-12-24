package fi.nls.hakunapi.records;

import java.nio.file.Path;

import fi.nls.hakunapi.core.config.HakunaConfigParser;

/** Found with ServiceLoader */
public interface RecordSourceFactory {

    /** The value of records.source that selects this one */
    public String getType();

    public RecordSource create(HakunaConfigParser config, Path configPath) throws Exception;

}
