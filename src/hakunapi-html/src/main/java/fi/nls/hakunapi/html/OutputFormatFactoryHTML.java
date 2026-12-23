package fi.nls.hakunapi.html;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.OutputFormatFactorySpi;
import freemarker.cache.ClassTemplateLoader;
import freemarker.cache.FileTemplateLoader;
import freemarker.cache.MultiTemplateLoader;
import freemarker.cache.TemplateLoader;
import freemarker.core.HTMLOutputFormat;
import freemarker.template.Configuration;

public class OutputFormatFactoryHTML implements OutputFormatFactorySpi {

    public static final String PARAM_TYPE = "type";
    public static final String PARAM_DIR = "dir";

    @Override
    public boolean canCreate(Map<String, String> params) {
        if (!OutputFormatHTML.ID.equals(params.get("type"))) {
            return false;
        }
        String dir = params.get(PARAM_DIR);
        if (dir == null) {
            return true;
        }

        File file = new File(dir);
        if (!file.isDirectory()) {
            return false;
        }
        try {
            new FileTemplateLoader(file);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public OutputFormat create(Map<String, String> params) {
        TemplateLoader loader = new ClassTemplateLoader(getClass(), "");

        if (params.containsKey(PARAM_DIR)) {
            try {
                TemplateLoader fallback = loader;
                TemplateLoader fileLoader = new FileTemplateLoader(new File(params.get(PARAM_DIR)));
                loader = new MultiTemplateLoader(new TemplateLoader[] { fileLoader, fallback });
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        Configuration cfg = new Configuration(Configuration.DEFAULT_INCOMPATIBLE_IMPROVEMENTS);
        cfg.setDefaultEncoding("UTF-8");
        cfg.setLocale(Locale.US);
        cfg.setTemplateLoader(loader);
        // Autoescaping in every template, custom ones included: .ftl names do not imply an output format
        cfg.setOutputFormat(HTMLOutputFormat.INSTANCE);
        cfg.setSharedVariable(ScriptJson.NAME, ScriptJson.INSTANCE);
        cfg.setSharedVariable(SafeUrl.NAME, SafeUrl.INSTANCE);
        // Required by ?url
        cfg.setURLEscapingCharset("UTF-8");

        OutputFormatHTMLSettings settings;
        Field[] fields = OutputFormatHTMLSettings.class.getDeclaredFields();
        if (Arrays.stream(fields).allMatch(f -> !params.containsKey(f.getName()))) {
            settings = OutputFormatHTMLSettings.OSM;
        } else {
            settings = new OutputFormatHTMLSettings();
            for (Field f : OutputFormatHTMLSettings.class.getDeclaredFields()) {
                String v = params.get(f.getName());
                if (v != null) {
                    try {
                        f.set(settings, v);
                    } catch (Exception ignore) {
                        // It's okay
                    }
                }
            }
        }

        Map<Integer, OutputFormatHTMLSettings> sridSettings = new HashMap<>();
        for (Map.Entry<String, String> param : params.entrySet()) {
            String key = param.getKey();
            if (key.matches("\\d+\\.(tileUrl|tileAttribution|tileOriginX|tileOriginY)")) {
                int dotIdx = key.indexOf('.');
                int srid = Integer.parseInt(key.substring(0, dotIdx));
                String fieldName = key.substring(dotIdx + 1);
                OutputFormatHTMLSettings sridSetting = sridSettings.computeIfAbsent(srid, k -> new OutputFormatHTMLSettings());
                try {
                    OutputFormatHTMLSettings.class.getDeclaredField(fieldName).set(sridSetting, param.getValue());
                } catch (Exception ignore) {
                    // It's okay
                }
            }
        }

        checkTileOrigin(settings);
        sridSettings.values().forEach(OutputFormatFactoryHTML::checkTileOrigin);
        return new OutputFormatHTML(cfg, settings, sridSettings);
    }

    /** The templates print the origin as a number in a script, so a bad one fails at startup and not on every page. */
    private static void checkTileOrigin(OutputFormatHTMLSettings settings) throws IllegalArgumentException {
        settings.tileOriginX = parseOrigin("tileOriginX", settings.tileOriginX);
        settings.tileOriginY = parseOrigin("tileOriginY", settings.tileOriginY);
    }

    private static String parseOrigin(String name, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            Double.parseDouble(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid " + name + ", expected a number: " + value);
        }
        return value;
    }

}
