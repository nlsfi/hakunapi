package fi.nls.hakunapi.core.extension;

import java.security.Principal;
import java.util.List;
import java.util.function.Function;

/**
 * On whose behalf an extension is asked, and how, without the servlet API.
 *
 * @param baseUrl the service's address, without a trailing slash
 * @param path of the resource, relative to baseUrl
 * @param languages the client's preference as language tags, most preferred first: the lang parameter,
 *        then Accept-Language. A wildcard is "und". May be empty.
 * @param user who the container or a filter has authenticated, null if nobody
 * @param headers request header by name, null if missing
 */
public record RequestContext(String baseUrl, String path, List<String> languages, Principal user,
        Function<String, String> headers) {

}
