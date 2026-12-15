package fi.nls.hakunapi.flatgeobuf;

import java.io.File;
import java.io.IOException;
import java.util.Map;

import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.OutputFormatFactorySpi;

/**
 * fgb needs dir, a writable directory for its temp files, like GeoPackage;
 * fgb-stream needs nothing
 */
public class OutputFormatFactoryFlatgeobuf implements OutputFormatFactorySpi {

    @Override
    public boolean canCreate(Map<String, String> params) {
        String type = params.get("type");
        if (OutputFormatFlatgeobufStream.ID.equals(type)) {
            return true;
        }
        if (!OutputFormatFlatgeobuf.ID.equals(type)) {
            return false;
        }
        String _dir = params.get("dir");
        if (_dir == null) {
            return false;
        }
        File dir = new File(_dir);
        if (!dir.isDirectory()) {
            return false;
        }
        try {
            File tmp = File.createTempFile("test", ".fgb", dir);
            tmp.delete();
        } catch (IOException e) {
            return false;
        }
        return true;
    }

    @Override
    public OutputFormat create(Map<String, String> params) {
        if (OutputFormatFlatgeobufStream.ID.equals(params.get("type"))) {
            return OutputFormatFlatgeobufStream.INSTANCE;
        }
        return new OutputFormatFlatgeobuf(new File(params.get("dir")));
    }

}
