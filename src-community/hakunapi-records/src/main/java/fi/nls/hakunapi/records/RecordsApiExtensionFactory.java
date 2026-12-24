package fi.nls.hakunapi.records;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.extension.ApiExtensionContext;
import fi.nls.hakunapi.core.extension.ApiExtensionFactory;
import fi.nls.hakunapi.html.OutputFormatHTML;

/** Publishes the records of the source named by records.source, or nothing without it */
public class RecordsApiExtensionFactory implements ApiExtensionFactory {

    @Override
    public ApiExtension create(ApiExtensionContext context) throws Exception {
        String type = context.config().get("records.source");
        if (type == null || type.isBlank()) {
            return null;
        }
        List<String> known = new ArrayList<>();
        for (RecordSourceFactory factory : ServiceLoader.load(RecordSourceFactory.class)) {
            if (factory.getType().equals(type)) {
                return new RecordsApiExtension(factory.create(context.config(), context.configPath()), isHtmlEnabled(context.config()),
                        !context.collections().isEmpty());
            }
            known.add(factory.getType());
        }
        throw new IllegalArgumentException("Unknown records.source " + type + ", expected one of " + known);
    }

    /** The formats are created only after the extensions. A format may have another name, its type decides */
    private static boolean isHtmlEnabled(HakunaConfigParser config) {
        for (String format : config.getMultiple("formats")) {
            if (OutputFormatHTML.ID.equals(config.get("formats." + format + ".type", format))) {
                return true;
            }
        }
        return false;
    }

}
