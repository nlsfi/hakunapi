package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import java.util.List;

import jakarta.ws.rs.core.MultivaluedMap;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureWriter;
import fi.nls.hakunapi.core.param.GetFeatureParam;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.html.HTMLFeatureWriterBase;

public class GetFeaturesUtil {

    public static void modify(FeatureServiceConfig service, GetFeatureRequest request, List<GetFeatureParam> params,
			MultivaluedMap<String, String> queryParams) {
		for (GetFeatureParam param : params) {
			modify(service, request, param, queryParams);
		}
	}

    public static void modify(FeatureServiceConfig service, GetFeatureRequest request, GetFeatureParam param,
			MultivaluedMap<String, String> queryParams) {
		String key = param.getParamName();
		String value = queryParams.getFirst(key);
		param.modify(service, request, value);
	}

    /**
     * HTML renders chrome (html lang, the language picker, lang on outgoing
     * links, the service) that the other formats have no use for. The page
     * heads itself with the collection title and description, so the writer
     * gets a localized type to display; the data path keeps the original.
     */
    public static void setPageContext(FeatureWriter writer, FeatureServiceConfig service, GetFeatureRequest request) {
        if (writer instanceof HTMLFeatureWriterBase html) {
            String lang = request.getQueryParam(LangParam.PARAM_NAME);
            FeatureServiceConfig localized = service.localized(lang);
            html.setLanguage(lang, service.getLanguages(), t -> localized.getCollection(t.getName()));
            html.setService(localized, service.getCurrentServerURL(request.getQueryHeaders()::get));
        }
    }

}
