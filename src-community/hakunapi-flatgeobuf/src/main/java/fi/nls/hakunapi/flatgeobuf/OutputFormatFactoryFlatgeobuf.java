package fi.nls.hakunapi.flatgeobuf;

import java.util.Map;

import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.OutputFormatFactorySpi;

public class OutputFormatFactoryFlatgeobuf implements OutputFormatFactorySpi {

    @Override
    public boolean canCreate(Map<String, String> params) {
        return OutputFormatFlatgeobuf.ID.equals(params.get("type"));
    }

    @Override
    public OutputFormat create(Map<String, String> params) {
        return OutputFormatFlatgeobuf.INSTANCE;
    }

}
