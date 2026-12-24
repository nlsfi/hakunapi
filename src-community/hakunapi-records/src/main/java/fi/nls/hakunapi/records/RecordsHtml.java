package fi.nls.hakunapi.records;

import java.io.IOException;
import java.io.StringWriter;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.html.OutputFormatHTML;
import fi.nls.hakunapi.html.model.HTMLContext;

import freemarker.cache.ClassTemplateLoader;
import freemarker.cache.MultiTemplateLoader;
import freemarker.cache.TemplateLoader;
import freemarker.template.Configuration;
import freemarker.template.TemplateException;

/**
 * Pages of records.ftl and record.ftl: from the template directory of the html format if they are there, otherwise
 * the ones of this module.
 */
public class RecordsHtml {

    // Of the service's html format, and the same with the templates of this module
    private Configuration base;
    private Configuration configuration;

    public String render(FeatureServiceConfig service, String template, HTMLContext<?> context)
            throws IOException, TemplateException {
        StringWriter out = new StringWriter();
        getConfiguration(service).getTemplate(template).process(context, out);
        return out.toString();
    }

    private synchronized Configuration getConfiguration(FeatureServiceConfig service) {
        Configuration html = ((OutputFormatHTML) service.getOutputFormat(OutputFormatHTML.ID)).getConfiguration();
        if (html != base) {
            Configuration cfg = (Configuration) html.clone();
            cfg.setTemplateLoader(new MultiTemplateLoader(new TemplateLoader[] {
                    html.getTemplateLoader(),
                    new ClassTemplateLoader(RecordsHtml.class, "") }));
            configuration = cfg;
            base = html;
        }
        return configuration;
    }

}
