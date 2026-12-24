package fi.nls.hakunapi.records;

import java.nio.file.Path;

import fi.nls.hakunapi.core.config.HakunaConfigParser;

public class ExampleRecordSourceFactory implements RecordSourceFactory {

    @Override
    public String getType() {
        return "example";
    }

    @Override
    public RecordSource create(HakunaConfigParser config, Path configPath) {
        return new ExampleRecordSource();
    }

}
