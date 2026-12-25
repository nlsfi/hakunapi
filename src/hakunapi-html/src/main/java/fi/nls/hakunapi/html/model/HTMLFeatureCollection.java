package fi.nls.hakunapi.html.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.html.OutputFormatHTMLSettings;

public class HTMLFeatureCollection {

    private int srid;
    private SRIDCode sridCode;
    private FeatureType featureType;
    private List<HTMLFeature> features;

    private String timestamp;
    private Integer numberReturned;
    private List<Link> links;
    private OutputFormatHTMLSettings settings;
    private FeatureServiceConfig service;
    private String basePath;

    public HTMLFeatureCollection() {
        this.features = new ArrayList<>();
    }

    public int getSrid() {
        return srid;
    }

    public void setSrid(int srid) {
        this.srid = srid;
    }

    public SRIDCode getSridCode() {
        return sridCode;
    }

    public void setSridCode(SRIDCode sridCode) {
        this.sridCode = sridCode;
    }

    public void setFeatureType(FeatureType ft) {
        this.featureType = ft;
    }

    public FeatureType getFeatureType() {
        return featureType;
    }

    public void add(HTMLFeature feature) {
        features.add(feature);
    }

    public List<HTMLFeature> getFeatures() {
        return features;
    }

    /** @return the features as a GeoJSON array, safe to print inside a script element */
    public String getDataJson() {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < features.size(); i++) {
            if (i > 0) {
                json.append(',');
            }
            features.get(i).appendDataJson(json);
        }
        return json.append(']').toString();
    }

    public void setTimestamp(String timestamp) {
        this.timestamp = timestamp;
    }

    public String getTimestamp() {
        return timestamp;
    }

    public void setNumberReturned(int numberReturned) {
        this.numberReturned = numberReturned;
    }

    public Integer getNumberReturned() {
        return numberReturned;
    }

    public void setLinks(List<Link> links) {
        this.links = links;
    }

    public List<Link> getLinks() {
        return links;
    }

    public OutputFormatHTMLSettings getSettings() {
        return settings;
    }

    public void setSettings(OutputFormatHTMLSettings settings) {
        this.settings = settings;
    }

    /** @return the service in the language of the page, as in HTMLContext */
    public FeatureServiceConfig getService() {
        return service;
    }

    public String getBasePath() {
        return basePath;
    }

    public String getBasePathTrailingSlash() {
        return basePath == null || basePath.endsWith("/") ? basePath : basePath + "/";
    }

    public void setService(FeatureServiceConfig service, String basePath) {
        this.service = service;
        this.basePath = basePath;
    }


    private final HTMLLanguageContext language = new HTMLLanguageContext();

    /**
     * @return the language chrome for the templates: resolved language,
     *         switchable languages and the query fragment carrying it
     */
    public HTMLLanguageContext getLanguage() {
        return language;
    }

    public void setLang(String lang) {
        language.setLang(lang);
    }

    public void setAvailableLanguages(List<String> availableLanguages) {
        language.setAvailableLanguages(availableLanguages);
    }

    /** @return shorthand for getLanguage().getLang(), for the html lang attribute */
    public String getLang() {
        return language.getLang();
    }

    public List<String> getAvailableLanguages() {
        return language.getAvailableLanguages();
    }

    public List<String> getAlternateLanguages() {
        return language.getAlternateLanguages();
    }

    public String getLangQuery() {
        return language.getLangQuery();
    }

}
