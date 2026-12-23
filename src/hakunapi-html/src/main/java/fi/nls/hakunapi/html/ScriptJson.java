package fi.nls.hakunapi.html;

import java.util.List;

import freemarker.core.HTMLOutputFormat;
import freemarker.template.TemplateMethodModelEx;
import freemarker.template.TemplateModelException;
import freemarker.template.TemplateScalarModel;

/**
 * Writes JSON string literals that are safe inside an HTML script element: markup
 * characters are escaped too, so a value can neither end the script nor turn into
 * HTML. Templates call it as ${jsonString(value)}.
 */
public class ScriptJson implements TemplateMethodModelEx {

    public static final String NAME = "jsonString";
    public static final ScriptJson INSTANCE = new ScriptJson();

    private ScriptJson() {}

    public static void appendString(StringBuilder json, String value) {
        json.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') {
                json.append('\\').append(c);
            } else if (c < 0x20 || c == '<' || c == '>' || c == '&' || c == 0x2028 || c == 0x2029) {
                json.append(String.format("\\u%04X", (int) c));
            } else {
                json.append(c);
            }
        }
        json.append('"');
    }

    @Override
    public Object exec(@SuppressWarnings("rawtypes") List arguments) throws TemplateModelException {
        if (arguments.size() != 1 || !(arguments.get(0) instanceof TemplateScalarModel value)) {
            throw new TemplateModelException(NAME + " takes one string!");
        }
        StringBuilder json = new StringBuilder();
        appendString(json, value.getAsString());
        // Markup output, so that autoescaping leaves it as it is
        return HTMLOutputFormat.INSTANCE.fromMarkup(json.toString());
    }

}
