package fi.nls.hakunapi.tiles.servlet.jakarta;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.UriInfo;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.i18n.LangNegotiation;
import fi.nls.hakunapi.core.i18n.LocalizedFeatureServiceConfig;
import fi.nls.hakunapi.core.i18n.LocalizedFeatureType;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.OperationUtil;
import fi.nls.hakunapi.tiles.TilesServiceConfig;

/** Language negotiation for the attribution of tilesets, the only localized member they have. */
public final class TilesLocalization {

    private TilesLocalization() {
    }

    // lang is read off UriInfo so that the API definition of the tile paths stays as it was
    public static FeatureServiceConfig localized(FeatureServiceConfig service, UriInfo uriInfo, HttpHeaders headers) {
        if (service.getLanguages().isEmpty()) {
            // Nothing to choose from: do not let a malformed Accept-Language fail the request
            return service;
        }
        return service.localized(LangNegotiation.resolve(service.getLanguages(),
                uriInfo.getQueryParameters().getFirst(LangParam.PARAM_NAME),
                OperationUtil.getAcceptableLanguages(headers)));
    }

    /** @return the attribution of the collection, or that of the service if the collection has none */
    public static String attribution(FeatureServiceConfig localized, TilesServiceConfig tiles, String collectionId) {
        FeatureType ft = localized.getCollection(collectionId);
        if (ft == null) {
            // Unpublished collections (hakuna.features=false) are not wrapped by the localized service
            ft = tiles.getDataCollection(collectionId);
            if (ft != null) {
                String lang = localized instanceof LocalizedFeatureServiceConfig l ? l.getLang() : null;
                ft = new LocalizedFeatureType(ft, lang, localized.getLocalization());
            }
        }
        String attribution = ft == null ? null : ft.getAttribution();
        return attribution != null ? attribution : localized.getAttribution();
    }

}
