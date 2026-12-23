package fi.nls.hakunapi.html;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import freemarker.template.TemplateBooleanModel;
import freemarker.template.TemplateMethodModelEx;
import freemarker.template.TemplateModelException;
import freemarker.template.TemplateScalarModel;

/**
 * Tells whether a URL can be used as a link: http, https, mailto or relative
 * (including //host). Escaping does not stop a javascript: URL. Templates call it as
 * isSafeUrl(value).
 */
public class SafeUrl implements TemplateMethodModelEx {

    public static final String NAME = "isSafeUrl";
    public static final SafeUrl INSTANCE = new SafeUrl();

    private static final Set<String> SCHEMES = Set.of("http", "https", "mailto");

    private SafeUrl() {}

    public static boolean isSafe(String url) {
        StringBuilder scheme = new StringBuilder();
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == ':') {
                return SCHEMES.contains(scheme.toString().toLowerCase(Locale.ROOT));
            }
            if (c == '/' || c == '\\' || c == '?' || c == '#') {
                break;
            }
            // Browsers drop leading blanks and controls, and tabs and newlines anywhere
            if (c > ' ') {
                scheme.append(c);
            }
        }
        return true;
    }

    @Override
    public Object exec(@SuppressWarnings("rawtypes") List arguments) throws TemplateModelException {
        if (arguments.size() != 1 || !(arguments.get(0) instanceof TemplateScalarModel value)) {
            throw new TemplateModelException(NAME + " takes one string!");
        }
        return isSafe(value.getAsString()) ? TemplateBooleanModel.TRUE : TemplateBooleanModel.FALSE;
    }

}
