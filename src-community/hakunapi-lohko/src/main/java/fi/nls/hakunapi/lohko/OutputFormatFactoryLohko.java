package fi.nls.hakunapi.lohko;

import java.util.Map;

import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.OutputFormatFactorySpi;
import fi.nls.hakunapi.core.util.DefaultFloatingPointFormatter;
import fi.nls.hakunapi.geojson.hakuna.OutputFormatFactoryGeoJSON;

public class OutputFormatFactoryLohko implements OutputFormatFactorySpi {

    @Override
    public boolean canCreate(Map<String, String> params) {
        return OutputFormatLohko.ID.equals(params.get("type"));
    }

    /** The same settings as GeoJSON has: with the same values the numbers are the same. */
    @Override
    public OutputFormat create(Map<String, String> params) {
        return new OutputFormatLohko(
                OutputFormatFactoryGeoJSON.parseFormatter(params.get("formatter.degrees"), DefaultFloatingPointFormatter.DEFAULT_DEGREES),
                OutputFormatFactoryGeoJSON.parseFormatter(params.get("formatter.meters"), DefaultFloatingPointFormatter.DEFAULT_METERS));
    }

}
