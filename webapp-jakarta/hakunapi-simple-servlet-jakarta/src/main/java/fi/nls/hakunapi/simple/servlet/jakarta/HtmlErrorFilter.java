package fi.nls.hakunapi.simple.servlet.jakarta;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.GenericEntity;
import jakarta.ws.rs.core.MediaType;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.i18n.LangNegotiation;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.schemas.FeaturesException;
import fi.nls.hakunapi.html.model.HTMLContext;

/**
 * Turns an error into a HTML page for a client that prefers one. A filter, because errors come from
 * everywhere: the operations, the exception mappers and the extensions.
 */
public class HtmlErrorFilter implements ContainerResponseFilter {

    private static final Logger LOG = LoggerFactory.getLogger(HtmlErrorFilter.class);

    public static final String TEMPLATE = "error.ftl";

    private final FeatureServiceConfig service;

    public HtmlErrorFilter(FeatureServiceConfig service) {
        this.service = service;
    }

    @Override
    public void filter(ContainerRequestContext request, ContainerResponseContext response) throws IOException {
        if (!(response.getEntity() instanceof FeaturesException error)) {
            return;
        }

        HTMLContext<FeaturesException> html;
        try {
            if (!prefersHtml(request)) {
                return;
            }
            html = toPage(request, response, error);
        } catch (RuntimeException e) {
            // A header that does not parse may be the very error being reported, the JSON will do
            LOG.debug("No HTML page for an error", e);
            return;
        }

        // GenericEntity for the same reason as in LandingPageImpl
        response.setEntity(new GenericEntity<HTMLContext<FeaturesException>>(html) {
        }, null, MediaType.TEXT_HTML_TYPE);
        if (html.getLang() != null) {
            response.getHeaders().putSingle("Content-Language", html.getLang());
        }
    }

    private HTMLContext<FeaturesException> toPage(ContainerRequestContext request, ContainerResponseContext response,
            FeaturesException error) {
        // An exception may have no message, and ${model.description} of a null fails the page
        FeaturesException model = error.getDescription() != null
                ? error
                : new FeaturesException(response.getStatus(), response.getStatusInfo().getReasonPhrase());
        List<String> languages = service.getLanguages();
        String lang = LangNegotiation.resolve(languages,
                request.getUriInfo().getQueryParameters().getFirst(LangParam.PARAM_NAME),
                request.getAcceptableLanguages().stream().map(Locale::toLanguageTag).toList());
        String basePath = service.getCurrentServerURL(request::getHeaderString);
        return new HTMLContext<>(service.localized(lang), basePath, model, lang, languages);
    }

    /** GlobalFQueryParamFilter has put the media type of the f parameter first */
    private static boolean prefersHtml(ContainerRequestContext request) {
        List<MediaType> acceptable = request.getAcceptableMediaTypes();
        return !acceptable.isEmpty()
                && "text".equalsIgnoreCase(acceptable.get(0).getType())
                && "html".equalsIgnoreCase(acceptable.get(0).getSubtype());
    }

}
