package fi.nls.hakunapi.core;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.i18n.LocalizedFeatureServiceConfig;
import fi.nls.hakunapi.core.i18n.Localization;
import fi.nls.hakunapi.core.schemas.ConformanceClasses;
import fi.nls.hakunapi.core.schemas.FunctionsContent;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.telemetry.ServiceTelemetry;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.security.SecurityScheme.In;
import io.swagger.v3.oas.models.security.SecurityScheme.Type;
import io.swagger.v3.oas.models.servers.Server;

public abstract class FeatureServiceConfig {

    private static final Logger LOG = LoggerFactory.getLogger(FeatureServiceConfig.class);

    protected int limitDefault;
    protected int limitMaximum;
    private boolean geometryModeParamEnabled;
    protected Info info;
    protected Server server;
    protected CurrentServerUrlProvider serverUrlProvider;
    protected EnumSet<ConformanceClass> conformanceClasses;
    // The same classes as a list, built once: requests read it, setConformanceClasses is startup
    protected List<ConformanceClass> conformanceClassList = Collections.emptyList();
    protected Map<String, SecurityScheme> securitySchemes;
    // Resolved with the schemes: it is read for every query parameter of every request
    protected String apiKeyQueryParam;
    private String attribution;
    private List<String> keywords = Collections.emptyList();
    protected List<SecurityRequirement> securityRequirements;
    protected Map<String, Map<String, Object>> schemaExtensions;
    protected FunctionsContent functionsContent;
    protected List<MetadataFormat> metadataFormats;
    protected List<SRIDCode> knownSrids;
    protected ServiceTelemetry telemetry = ServiceTelemetry.NOP;
    protected List<Link> additionalLinks;
    protected List<Link> collectionsAdditionalLinks;
    protected Localization localization;

    private final Map<String, FeatureServiceConfig> localizedCache = new ConcurrentHashMap<>();

    public int getLimitDefault() {
        return limitDefault;
    }

    public void setLimitDefault(int limitDefault) {
        this.limitDefault = limitDefault;
    }

    public int getLimitMaximum() {
        return limitMaximum;
    }

    public void setLimitMaximum(int limitMaximum) {
        this.limitMaximum = limitMaximum;
    }

    /** Whether the items take the parameter geometry-mode */
    public boolean isGeometryModeParamEnabled() {
        return geometryModeParamEnabled;
    }

    public void setGeometryModeParamEnabled(boolean geometryModeParamEnabled) {
        this.geometryModeParamEnabled = geometryModeParamEnabled;
    }

    public Info getInfo() {
        return info;
    }

    public void setInfo(Info info) {
        this.info = info;
    }

    public Map<String, Map<String, Object>> getSchemaExtensions() {
        if (schemaExtensions == null) {
            return Collections.emptyMap();
        }
        return schemaExtensions;
    }

    public void setSchemaExtensions(Map<String, Map<String, Object>> schemaExtensions) {
        this.schemaExtensions = schemaExtensions;
    }

    public void setServers(List<Server> servers) {
        if (servers.size() > 1) {
            LOG.warn("Called setServers with more than one server, ignoring everything but the first value...");
        }
        setServer(servers.get(0));
    }

    public Server getServer() {
        return server;
    }

    public void setServer(Server server) {
        this.server = server;
        this.serverUrlProvider = CurrentServerUrlProviders.from(server.getUrl());
    }

    /**
     * @return ConformanceClasses implemented by this service 
     * @deprecated for removal, if you need ConformanceClasses create one yourself
     */
    @Deprecated
    public ConformanceClasses getConformance() {
        return new ConformanceClasses(getConformanceClasses());
    }

    /**
     * @param conformance conformance classes implements by this service
     * @deprecated for removal, use setConformanceClasses() instead!
     */
    @Deprecated
    public void setConformance(ConformanceClasses conformance) {
        setConformanceClasses(
                conformance.conformsTo.stream().map(ConformanceClass::valueOf).collect(Collectors.toList()));
    }

    /**
     * @return unmodifiable, in enum order
     */
    public List<ConformanceClass> getConformanceClasses() {
        return conformanceClassList;
    }

    public void setConformanceClasses(List<ConformanceClass> conformsTo) {
        this.conformanceClasses = EnumSet.copyOf(conformsTo);
        this.conformanceClassList = List.copyOf(conformanceClasses);
    }

    public boolean conformsTo(ConformanceClass c) {
        return conformanceClasses.contains(c);
    }

    public Map<String, SecurityScheme> getSecuritySchemes() {
        if (securitySchemes == null) {
            return Collections.emptyMap();
        }
        return securitySchemes;
    }

    public void setSecuritySchemes(Map<String, SecurityScheme> securitySchemes) {
        this.securitySchemes = securitySchemes;
        this.apiKeyQueryParam = securitySchemes == null ? null
                : securitySchemes.values().stream().filter(it -> it.getType() == Type.APIKEY)
                        .filter(it -> it.getIn() == In.QUERY).findAny().map(it -> it.getName()).orElse(null);
    }

    public List<SecurityRequirement> getSecurityRequirements() {
        return securityRequirements;
    }

    public void setSecurityRequirements(List<SecurityRequirement> securityRequirements) {
        this.securityRequirements = securityRequirements;
    }

    @Deprecated
    public String getCurrentServerURL() {
        return server.getUrl();
    }

    public String getCurrentServerURL(Function<String, String> dynamicValues) {
        return serverUrlProvider.get(dynamicValues);
    }

    public abstract Collection<FeatureType> getCollections();

    public abstract FeatureType getCollection(String name);

    public List<ApiExtension> getApiExtensions() {
        return List.of();
    }

    public abstract OutputFormat getOutputFormat(String f);

    public abstract Collection<OutputFormat> getOutputFormats();

    public FunctionsContent getFunctions() {
        return functionsContent;
    }

    public void setFunctions(FunctionsContent functionsContent) {
        this.functionsContent = functionsContent;
    }

    public List<MetadataFormat> getMetadataFormats() {
        if (metadataFormats == null) {
            return List.of(MetadataFormat.JSON);
        }
        return metadataFormats;
    }

    public void setMetadataFormats(List<MetadataFormat> metadataFormats) {
        this.metadataFormats = metadataFormats;
    }

    public void setKnownSrids(List<SRIDCode> knownSrids) {
        this.knownSrids = knownSrids;
    }
    
    public Optional<SRIDCode> getSridCode(int srid) {
        // Every items request asks: a loop, not a stream
        for (int i = 0; i < knownSrids.size(); i++) {
            SRIDCode code = knownSrids.get(i);
            if (code.getSrid() == srid) {
                return Optional.of(code);
            }
        }
        return Optional.empty();
    }

    public boolean isCrsLatLon(int srid) {
        return getSridCode(srid)
                .map(SRIDCode::isLatLon)
                .orElseThrow(() -> new IllegalArgumentException("Unknown srid"));
    }

    public String getTitle() {
        return info.getTitle();
    }

    public String getDescription() {
        return info.getDescription();
    }

    /** Source credit of the service, may contain HTML; null if not set. */
    public String getAttribution() {
        return attribution;
    }

    public void setAttribution(String attribution) {
        this.attribution = attribution;
    }

    public List<String> getKeywords() {
        return keywords;
    }

    public void setKeywords(List<String> keywords) {
        this.keywords = keywords;
    }

    public Collection<FilterParser> getFilterParsers() {
        return null;
    }

    public FilterParser getFilterParser(String filterLang) {
        return null;
    }

    public String getApiKeyQueryParam() {
        return apiKeyQueryParam;
    }

    public ServiceTelemetry getTelemetry() {
        return telemetry;
    }

    public void setTelemetry(ServiceTelemetry usage) {
        this.telemetry = usage;
    }

    public List<Link> getAdditionalLinks() {
        return additionalLinks == null ? Collections.emptyList() : additionalLinks;
    }

    public void setAdditionalLinks(List<Link> additionalLinks) {
        this.additionalLinks = additionalLinks;
    }

    public List<Link> getCollectionsAdditionalLinks() {
        return collectionsAdditionalLinks == null ? Collections.emptyList() : collectionsAdditionalLinks;
    }

    public void setCollectionsAdditionalLinks(List<Link> collectionsAdditionalLinks) {
        this.collectionsAdditionalLinks = collectionsAdditionalLinks;
    }

    public Localization getLocalization() {
        return localization == null ? Localization.EMPTY : localization;
    }

    public void setLocalization(Localization localization) {
        this.localization = localization;
        // Wrappers close over the old Localization, so drop them
        this.localizedCache.clear();
    }

    /**
     * @return declared languages in declared order, first is the default; empty
     *         if this service is not localized
     */
    public List<String> getLanguages() {
        return getLocalization().getLanguages();
    }

    /**
     * Returns a localized view of this service.
     *
     * @param lang language to localize in
     * @return a localized view, or this if nothing here can serve lang
     * @see LocalizedFeatureServiceConfig
     */
    public FeatureServiceConfig localized(String lang) {
        if (lang == null || !getLanguages().contains(lang)) {
            return this;
        }
        return localizedCache.computeIfAbsent(lang, l -> new LocalizedFeatureServiceConfig(this, l));
    }

}
