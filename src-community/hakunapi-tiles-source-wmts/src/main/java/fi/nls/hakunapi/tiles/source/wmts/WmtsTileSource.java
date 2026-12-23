package fi.nls.hakunapi.tiles.source.wmts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.tiles.BytesTile;
import fi.nls.hakunapi.tiles.Tile;
import fi.nls.hakunapi.tiles.MapTileLayer;
import fi.nls.hakunapi.tiles.TileMatrix;
import fi.nls.hakunapi.tiles.TileMatrixSet;
import fi.nls.hakunapi.tiles.TileMatrixSetRegistry;
import fi.nls.hakunapi.tiles.TileUpstreamException;
import fi.nls.hakunapi.tiles.MapTileSource;
import fi.nls.hakunapi.tiles.config.TilesConfigParser;

public class WmtsTileSource implements MapTileSource {

    private static final Logger LOG = LoggerFactory.getLogger(WmtsTileSource.class);

    public static final String TYPE = "wmts";
    /** Largest tile the default upstream reads. */
    private static final int MAX_TILE_BYTES = 5 * 1024 * 1024;
    private static final Set<String> RASTER_TYPES = Set.of("image/png", "image/jpeg", "image/webp", "image/gif",
            "image/avif", "image/tiff");
    /** Cache-Control of a tile whose upstream sent none: short, the upstream may change it any time. */
    public static final String DEFAULT_CACHE_CONTROL = "max-age=60";

    private static final Pattern REST_PLACEHOLDER =
            Pattern.compile("\\{(TileMatrixSet|TileMatrix|TileRow|TileCol|Style|Layer)\\}");
    private static final Set<String> FIXED_KVP_KEYS = Set.of("SERVICE", "REQUEST", "VERSION", "LAYER", "STYLE",
            "FORMAT", "TILEMATRIXSET", "TILEMATRIX", "TILEROW", "TILECOL");

    /** The default upstream's client, null when the embedding application supplies its own. */
    private final HttpClient http;
    private final WmtsUpstream upstream;

    /** Fetches with its own {@link HttpClient}, which does not follow redirects. */
    public WmtsTileSource() {
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.upstream = this::fetch;
    }

    public WmtsTileSource(WmtsUpstream upstream) {
        this.http = null;
        this.upstream = upstream;
    }

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public MapTileLayer parse(HakunaConfigParser cfg, Path path, TileMatrixSetRegistry tms, String layerId)
            throws Exception {
        TilesConfigParser tiles = new TilesConfigParser(cfg);
        String p = "tiles.layers." + layerId + ".";
        String w = p + "wmts.";

        String title = cfg.get(p + "title", layerId);
        String description = cfg.get(p + "description", title);
        List<String> tmsIds = tiles.readTileMatrixSetIds(layerId);

        String baseUrl = cfg.getRequired(w + "baseUrl");
        String upstreamLayer = cfg.getRequired(w + "layer");
        String style = cfg.get(w + "style", "default");
        String format = cfg.getRequired(w + "format");
        boolean kvp = Boolean.parseBoolean(cfg.get(w + "kvp", "true"));
        String urlTemplate = cfg.get(w + "urlTemplate");
        if (!kvp && urlTemplate == null) {
            throw new IllegalArgumentException(
                    "tile layer " + layerId + ": wmts.urlTemplate is required when wmts.kvp=false");
        }

        Map<String, String> tmsNames = new HashMap<>();
        Map<String, TileMatrixSet> matrixSets = new HashMap<>();
        for (String tmsId : tmsIds) {
            matrixSets.put(tmsId, tms.get(tmsId).orElseThrow(() -> new IllegalArgumentException(
                    "tile layer " + layerId + ": unknown tileMatrixSet " + tmsId)));
            String upstream = cfg.get(w + "tms." + tmsId);
            if (upstream == null) {
                throw new IllegalArgumentException("tile layer " + layerId
                        + ": missing upstream tile matrix set mapping wmts.tms." + tmsId);
            }
            tmsNames.put(tmsId, upstream);
        }

        Map<String, String> queryParams = cfg.getAllStartingWith(w + "param.");

        Set<String> passthrough = new LinkedHashSet<>();
        for (String name : Arrays.asList(cfg.get(w + "passthrough", "").split(","))) {
            String trimmed = name.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (FIXED_KVP_KEYS.contains(trimmed.toUpperCase(Locale.ROOT))) {
                throw new IllegalArgumentException("tile layer " + layerId + ": wmts.passthrough must not name "
                        + trimmed + ", it is a fixed KVP parameter");
            }
            passthrough.add(trimmed);
        }

        Duration readTimeout = Duration.ofSeconds(Long.parseLong(cfg.get(w + "readTimeout", "30")));
        if (readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("tile layer " + layerId + ": wmts.readTimeout must be positive");
        }

        WmtsConfig config = new WmtsConfig(baseUrl, upstreamLayer, style, format, kvp, urlTemplate,
                tmsNames, matrixSets, queryParams, passthrough, readTimeout);
        requireHttpUrl(layerId, "wmts.baseUrl", () -> URI.create(baseUrl));
        if (!kvp) {
            // every matrix id: one that does not fit in a URL would fail each request with a message quoting the URL
            tmsNames.forEach((tmsId, upstream) -> {
                for (TileMatrix tm : matrixSets.get(tmsId).getTileMatrices()) {
                    requireHttpUrl(layerId, "wmts.urlTemplate with tile matrix " + tm.getId(),
                            () -> buildRestUri(config, upstream, tm.getId(), 0, 0, Map.of()));
                }
            });
        }
        LOG.info("wmts tile layer {} -> {} layer={}", layerId, withoutQuery(baseUrl), upstreamLayer);
        return new WmtsTileLayer(layerId, title, description, this, tmsIds, List.of(format), null, config,
                cfg.get(p + "attribution"));
    }

    @Override
    public Set<String> getPassthroughParams(MapTileLayer layer) {
        return ((WmtsTileLayer) layer).getWmtsConfig().passthrough();
    }

    @Override
    public Optional<Tile> getTile(MapTileLayer layer, String tileMatrixSetId, String tileMatrix,
            long tileRow, long tileCol, String mediaType, Map<String, String> requestParams) throws Exception {
        WmtsConfig cfg = ((WmtsTileLayer) layer).getWmtsConfig();
        String upstreamTms = cfg.tmsNames().get(tileMatrixSetId);
        if (upstreamTms == null) {
            return Optional.empty();
        }
        // only addresses of the tile matrix set go upstream: they are part of the URL and spend the API key's quota
        if (cfg.tileMatrixSets().get(tileMatrixSetId).getTileMatrix(tileMatrix)
                .filter(m -> m.contains(tileRow, tileCol))
                .isEmpty()) {
            return Optional.empty();
        }

        // Config defaults first, then whitelisted inbound params override by name.
        Map<String, String> params = new LinkedHashMap<>(cfg.queryParams());
        for (Map.Entry<String, String> e : requestParams.entrySet()) {
            if (cfg.passthrough().contains(e.getKey())) {
                params.put(e.getKey(), e.getValue());
            }
        }

        URI uri = cfg.kvp()
                ? buildKvpUri(cfg, upstreamTms, tileMatrix, tileRow, tileCol, params)
                : buildRestUri(cfg, upstreamTms, tileMatrix, tileRow, tileCol, params);

        WmtsUpstream.Response resp;
        try {
            resp = upstream.get(uri, cfg.readTimeout());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw e;
        } catch (HttpTimeoutException e) {
            throw new TileUpstreamException(504, "Upstream WMTS GetTile timed out: " + withoutQuery(uri), null,
                    loggable(e));
        } catch (IOException e) {
            throw new TileUpstreamException(502, "Upstream WMTS GetTile failed: " + withoutQuery(uri), null,
                    loggable(e));
        }
        int status = resp.status();
        if (status == 400) {
            // answered as a missing tile, but it is also what a mistyped wmts.layer or wmts.style gets
            LOG.warn("wmts tile layer {}: upstream answered HTTP 400 for {}", layer.getId(), withoutQuery(uri));
        }
        if (status == 400 || status == 404 || status == 204) {
            return Optional.empty();
        }
        if (status != 200) {
            // a redirect is a failure too: the upstream is fetched only at the configured address
            Long retryAfter = status != 429 ? null
                    : resp.headers().firstValue("Retry-After").filter(v -> v.matches("\\d{1,9}")).map(Long::valueOf)
                            .orElse(null);
            throw new TileUpstreamException(status == 429 || status == 504 ? status : 502,
                    "Upstream WMTS GetTile failed: HTTP " + status + " for " + withoutQuery(uri), retryAfter, null);
        }
        // MML answers an out-of-coverage .jpg request with a no-data image/png: any raster type passes, labelled as
        // the upstream sent it. SVG must not: opened from the tile URL it runs script in this service's origin.
        String sent = resp.contentType() != null ? resp.contentType() : cfg.format();
        String type = essence(sent);
        if (!RASTER_TYPES.contains(type) && (type.contains("svg") || !type.equals(essence(cfg.format())))) {
            throw new TileUpstreamException(502, "Upstream WMTS GetTile returned Content-Type " + sent
                    + " instead of " + cfg.format() + " for " + withoutQuery(uri));
        }
        String tileMediaType = resp.contentType() != null ? type : cfg.format();
        // the upstream's caching, not the immutable default of a stored tile
        List<String> upstreamCacheControl = resp.headers().allValues("Cache-Control");
        String cacheControl = upstreamCacheControl.isEmpty() ? DEFAULT_CACHE_CONTROL
                : String.join(", ", upstreamCacheControl);
        // the time already spent in the upstream's caches, meaningless against our default max-age
        String age = upstreamCacheControl.isEmpty() ? null
                : resp.headers().firstValue("Age").filter(v -> v.matches("\\d{1,9}")).orElse(null);
        String etag = resp.headers().firstValue("ETag").orElse(null);
        return Optional.of(new BytesTile(tileMatrixSetId, tileMatrix, tileRow, tileCol, tileMediaType, resp.body()) {
            @Override
            public String getCacheControl() {
                return cacheControl;
            }

            @Override
            public String getETag() {
                return etag;
            }

            @Override
            public String getAge() {
                return age;
            }
        });
    }

    /** The default upstream: {@code timeout} covers the whole response and at most MAX_TILE_BYTES are read. */
    private WmtsUpstream.Response fetch(URI uri, Duration timeout) throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        HttpResponse.BodyHandler<Void> handler = info -> info.statusCode() != 200
                ? HttpResponse.BodySubscribers.discarding()
                : HttpResponse.BodySubscribers.ofByteArrayConsumer(chunk -> chunk.ifPresent(b -> {
                    body.write(b, 0, Math.min(b.length, MAX_TILE_BYTES + 1 - body.size()));
                    if (body.size() > MAX_TILE_BYTES) {
                        // thrown to cancel the download
                        throw new IllegalStateException("Tile too large");
                    }
                }));
        CompletableFuture<HttpResponse<Void>> future = http.sendAsync(HttpRequest.newBuilder(uri).GET().build(),
                handler);
        HttpResponse<Void> r;
        try {
            // HttpRequest.timeout would stop counting at the response headers
            r = future.get(TimeUnit.NANOSECONDS.convert(timeout), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new HttpTimeoutException("request timed out");
        } catch (InterruptedException e) {
            future.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            if (body.size() > MAX_TILE_BYTES) {
                throw new TileUpstreamException(502, "Upstream WMTS GetTile response exceeds " + MAX_TILE_BYTES
                        + " bytes: " + withoutQuery(uri));
            }
            if (e.getCause() instanceof IOException io) {
                throw io;
            }
            throw e;
        }
        return new WmtsUpstream.Response(r.statusCode(), r.headers().firstValue("Content-Type").orElse(null),
                body.toByteArray(), r.headers());
    }

    @Override
    public void close() throws Exception {
        if (http != null) {
            http.close();
        }
    }

    private static URI buildKvpUri(WmtsConfig cfg, String upstreamTms, String tileMatrix,
            long tileRow, long tileCol, Map<String, String> params) {
        StringBuilder sb = new StringBuilder(cfg.baseUrl());
        sb.append(cfg.baseUrl().indexOf('?') < 0 ? '?' : '&');
        sb.append("SERVICE=WMTS");
        sb.append("&REQUEST=GetTile");
        sb.append("&VERSION=1.0.0");
        sb.append("&LAYER=").append(enc(cfg.layer()));
        sb.append("&STYLE=").append(enc(cfg.style()));
        sb.append("&FORMAT=").append(enc(cfg.format()));
        sb.append("&TILEMATRIXSET=").append(enc(upstreamTms));
        sb.append("&TILEMATRIX=").append(enc(tileMatrix));
        sb.append("&TILEROW=").append(tileRow);
        sb.append("&TILECOL=").append(tileCol);
        appendParams(sb, params);
        return URI.create(sb.toString());
    }

    private static URI buildRestUri(WmtsConfig cfg, String upstreamTms, String tileMatrix,
            long tileRow, long tileCol, Map<String, String> params) {
        String url = REST_PLACEHOLDER.matcher(cfg.urlTemplate()).replaceAll(m -> Matcher.quoteReplacement(
                switch (m.group(1)) {
                    case "TileMatrixSet" -> upstreamTms;
                    case "TileMatrix" -> tileMatrix;
                    case "TileRow" -> Long.toString(tileRow);
                    case "TileCol" -> Long.toString(tileCol);
                    case "Style" -> cfg.style();
                    default -> cfg.layer();
                }));
        StringBuilder sb = new StringBuilder(url);
        appendParams(sb, params);
        return URI.create(sb.toString());
    }

    private static void appendParams(StringBuilder sb, Map<String, String> params) {
        for (Map.Entry<String, String> e : params.entrySet()) {
            sb.append(sb.indexOf("?") < 0 ? '?' : '&');
            sb.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
        }
    }

    /** Media type without parameters, lower case. */
    private static String essence(String mediaType) {
        return mediaType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static void requireHttpUrl(String layerId, String key, Supplier<URI> url) {
        boolean valid = false;
        try {
            URI uri = url.get();
            valid = uri.getHost() != null
                    && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException ignore) {
            // its message quotes the URL, query and all
        }
        if (!valid) {
            throw new IllegalArgumentException("tile layer " + layerId + ": " + key + " is not a valid http(s) URL");
        }
    }

    /** The cause to log: a custom upstream's exception may quote the URL, and the query may hold an API key. */
    private static Throwable loggable(IOException e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (String.valueOf(t.getMessage()).indexOf('?') >= 0) {
                IOException withheld = new IOException(t.getClass().getName() + ", message withheld: it has a query");
                withheld.setStackTrace(t.getStackTrace());
                return withheld;
            }
        }
        return e;
    }

    private static String withoutQuery(URI uri) {
        return withoutQuery(uri.toString());
    }

    /** Without the query and any user:password, for logs. */
    private static String withoutQuery(String url) {
        int q = url.indexOf('?');
        return (q < 0 ? url : url.substring(0, q)).replaceFirst("//[^/]*@", "//");
    }

}
