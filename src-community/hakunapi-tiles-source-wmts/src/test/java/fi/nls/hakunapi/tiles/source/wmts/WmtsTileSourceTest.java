package fi.nls.hakunapi.tiles.source.wmts;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.tiles.config.TilesConfigParser;
import fi.nls.hakunapi.tiles.DefaultTileMatrixSetRegistry;
import fi.nls.hakunapi.tiles.Tile;
import fi.nls.hakunapi.tiles.MapTileLayer;
import fi.nls.hakunapi.tiles.TileMatrix;
import fi.nls.hakunapi.tiles.TileMatrixSet;
import fi.nls.hakunapi.tiles.TileUpstreamException;

public class WmtsTileSourceTest {

    private static final byte[] PNG_BYTES = "FAKE_PNG".getBytes(StandardCharsets.UTF_8);

    private HttpServer server;
    private String baseUrl;
    private final AtomicReference<String> lastRequest = new AtomicReference<>();

    @Before
    public void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/wmts", this::handle);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/wmts";
    }

    @After
    public void stopStub() {
        server.stop(0);
    }

    private void handle(HttpExchange ex) throws IOException {
        String uri = ex.getRequestURI().toString();
        lastRequest.set(uri);
        if (uri.contains("/20/")) {
            ex.sendResponseHeaders(404, -1);
            ex.close();
            return;
        }
        if (uri.contains("TILEROW=302")) {
            ex.getResponseHeaders().add("Location", baseUrl + "/redirected");
            ex.sendResponseHeaders(302, -1);
            ex.close();
            return;
        }
        if (uri.contains("TILEROW=500")) {
            ex.sendResponseHeaders(500, -1);
            ex.close();
            return;
        }
        if (uri.contains("TILEROW=600")) {
            // headers and the first byte, then nothing
            ex.sendResponseHeaders(200, PNG_BYTES.length);
            ex.getResponseBody().write(PNG_BYTES, 0, 1);
            ex.getResponseBody().flush();
            return;
        }
        if (uri.contains("TILEROW=601")) {
            ex.sendResponseHeaders(200, 0);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(new byte[5 * 1024 * 1024 + 1]);
            } catch (IOException ignore) {
                // the client stops reading at its cap
            }
            return;
        }
        ex.getResponseHeaders().add("Content-Type", "image/png");
        ex.sendResponseHeaders(200, PNG_BYTES.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(PNG_BYTES);
        }
    }

    private Properties baseProps() {
        Properties p = new Properties();
        p.setProperty("tiles.layers", "wmts_layer");
        p.setProperty("tiles.layers.wmts_layer.type", "wmts");
        p.setProperty("tiles.layers.wmts_layer.tileMatrixSets", "WebMercatorQuad");
        p.setProperty("tiles.layers.wmts_layer.wmts.baseUrl", baseUrl);
        p.setProperty("tiles.layers.wmts_layer.wmts.layer", "upstream:lyr");
        p.setProperty("tiles.layers.wmts_layer.wmts.format", "image/png");
        p.setProperty("tiles.layers.wmts_layer.wmts.tms.WebMercatorQuad", "GoogleMapsCompatible");
        return p;
    }

    @Test
    public void kvpGetTilePassesThroughBytesAndBuildsRequest() throws Exception {
        try (WmtsTileSource source = new WmtsTileSource()) {
            HakunaConfigParser cfg = new HakunaConfigParser(baseProps());
            MapTileLayer layer = source.parse(cfg, Path.of("."), new DefaultTileMatrixSetRegistry(), "wmts_layer");

            Optional<Tile> tile = source.getTile(layer, "WebMercatorQuad", "5", 12, 7, "image/png", Map.of());

            assertTrue(tile.isPresent());
            assertArrayEquals(PNG_BYTES, tile.get().getBytes());
            assertEquals("image/png", tile.get().getMediaType());

            String req = lastRequest.get();
            assertTrue(req, req.contains("SERVICE=WMTS"));
            assertTrue(req, req.contains("REQUEST=GetTile"));
            assertTrue(req, req.contains("TILEMATRIXSET=GoogleMapsCompatible"));
            assertTrue(req, req.contains("TILEMATRIX=5"));
            assertTrue(req, req.contains("TILEROW=12"));
            assertTrue(req, req.contains("TILECOL=7"));
        }
    }

    @Test
    public void attributionIsOptionalLayerConfig() throws Exception {
        try (WmtsTileSource source = new WmtsTileSource()) {
            Properties p = baseProps();
            assertNull(source.parse(new HakunaConfigParser(p), Path.of("."), new DefaultTileMatrixSetRegistry(),
                    "wmts_layer").getAttribution());
            p.setProperty("tiles.layers.wmts_layer.attribution", "© MML");
            assertEquals("© MML", source.parse(new HakunaConfigParser(p), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer").getAttribution());
        }
    }

    @Test
    public void tileMatrixThatDoesNotFitInTheUrlFailsAtStartupWithoutTheQuery() throws Exception {
        Properties p = baseProps();
        p.setProperty("tileMatrixSets", "SPACED");
        p.setProperty("tileMatrixSets.SPACED.srid", "3067");
        p.setProperty("tileMatrixSets.SPACED.bbox", "0,0,1024,1024");
        p.setProperty("tileMatrixSets.SPACED.resolutions", "2,1");
        p.setProperty("tileMatrixSets.SPACED.matrixIds", "0,level 1");
        p.setProperty("tiles.layers.wmts_layer.tileMatrixSets", "SPACED");
        p.setProperty("tiles.layers.wmts_layer.wmts.tms.SPACED", "SPACED");
        p.setProperty("tiles.layers.wmts_layer.wmts.kvp", "false");
        p.setProperty("tiles.layers.wmts_layer.wmts.urlTemplate",
                baseUrl + "/{TileMatrixSet}/{TileMatrix}/{TileRow}/{TileCol}.png?api-key=SECRET");
        HakunaConfigParser cfg = new HakunaConfigParser(p);
        try (WmtsTileSource source = new WmtsTileSource()) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> source.parse(cfg,
                    Path.of("."), new TilesConfigParser(cfg).readTileMatrixSets(), "wmts_layer"));
            assertTrue(e.getMessage(), e.getMessage().contains("level 1") && !e.getMessage().contains("SECRET"));
        }
    }

    @Test
    public void missingTileReturnsEmpty() throws Exception {
        try (WmtsTileSource source = new WmtsTileSource()) {
            Properties p = baseProps();
            p.setProperty("tiles.layers.wmts_layer.wmts.kvp", "false");
            p.setProperty("tiles.layers.wmts_layer.wmts.urlTemplate",
                    baseUrl + "/{TileMatrixSet}/{TileMatrix}/{TileRow}/{TileCol}.png");
            HakunaConfigParser cfg = new HakunaConfigParser(p);
            MapTileLayer layer = source.parse(cfg, Path.of("."), new DefaultTileMatrixSetRegistry(), "wmts_layer");

            Optional<Tile> tile = source.getTile(layer, "WebMercatorQuad", "20", 0, 0, "image/png", Map.of());
            assertFalse(tile.isPresent());
        }
    }

    @Test
    public void tileMatrixWithInjectedCharactersIsNotSentUpstream() throws Exception {
        try (WmtsTileSource source = new WmtsTileSource()) {
            HakunaConfigParser cfg = new HakunaConfigParser(baseProps());
            MapTileLayer layer = source.parse(cfg, Path.of("."), new DefaultTileMatrixSetRegistry(), "wmts_layer");

            Optional<Tile> tile = source.getTile(layer, "WebMercatorQuad", "0?x=1", 12, 7, "image/png", Map.of());

            assertFalse(tile.isPresent());
            assertNull(lastRequest.get());
        }
    }

    @Test
    public void upstreamErrorMessageDoesNotLeakApiKey() throws Exception {
        try (WmtsTileSource source = new WmtsTileSource()) {
            Properties p = baseProps();
            p.setProperty("tiles.layers.wmts_layer.wmts.param.api-key", "s3cret-key");
            HakunaConfigParser cfg = new HakunaConfigParser(p);
            MapTileLayer layer = source.parse(cfg, Path.of("."), new DefaultTileMatrixSetRegistry(), "wmts_layer");

            TileUpstreamException e = assertThrows(TileUpstreamException.class,
                    () -> source.getTile(layer, "WebMercatorQuad", "10", 500, 7, "image/png", Map.of()));
            assertEquals(502, e.getStatus());
            assertFalse(e.getMessage(), e.getMessage().contains("s3cret-key"));
        }
    }

    @Test
    public void redirectIsNotFollowed() throws Exception {
        try (WmtsTileSource source = new WmtsTileSource()) {
            MapTileLayer layer = source.parse(new HakunaConfigParser(baseProps()), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer");

            TileUpstreamException e = assertThrows(TileUpstreamException.class,
                    () -> source.getTile(layer, "WebMercatorQuad", "10", 302, 7, "image/png", Map.of()));
            assertEquals(502, e.getStatus());
            assertTrue(lastRequest.get(), lastRequest.get().contains("TILEROW=302"));
        }
    }

    @Test
    public void suppliedUpstreamIsUsed() throws Exception {
        AtomicReference<URI> seen = new AtomicReference<>();
        WmtsUpstream upstream = (uri, timeout) -> {
            seen.set(uri);
            return new WmtsUpstream.Response(200, "image/png", PNG_BYTES);
        };
        try (WmtsTileSource source = new WmtsTileSource(upstream)) {
            MapTileLayer layer = source.parse(new HakunaConfigParser(baseProps()), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer");

            Optional<Tile> tile = source.getTile(layer, "WebMercatorQuad", "5", 12, 7, "image/png", Map.of());

            assertArrayEquals(PNG_BYTES, tile.get().getBytes());
            assertTrue(seen.get().toString(), seen.get().toString().contains("TILEROW=12"));
            assertNull(lastRequest.get());
        }
    }

    @Test
    public void otherImageTypeIsPassedThroughAsSent() throws Exception {
        try (WmtsTileSource source = new WmtsTileSource((uri, timeout) -> new WmtsUpstream.Response(200, "image/png", PNG_BYTES))) {
            Properties p = baseProps();
            p.setProperty("tiles.layers.wmts_layer.wmts.format", "image/jpeg");
            MapTileLayer layer = source.parse(new HakunaConfigParser(p), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer");

            Tile tile = source.getTile(layer, "WebMercatorQuad", "5", 12, 7, "image/jpeg", Map.of()).get();

            assertEquals("image/png", tile.getMediaType());
            assertArrayEquals(PNG_BYTES, tile.getBytes());
        }
    }

    @Test
    public void upstreamFailuresMapToStatuses() throws Exception {
        assertEquals(504, failure((uri, timeout) -> {
            throw new HttpTimeoutException("timed out");
        }));
        assertEquals(502, failure((uri, timeout) -> {
            throw new ConnectException("refused");
        }));
        assertEquals(502, failure((uri, timeout) -> new WmtsUpstream.Response(503, null, new byte[0])));
        assertEquals(429, failure((uri, timeout) -> new WmtsUpstream.Response(429, null, new byte[0])));
        assertEquals(502, failure((uri, timeout) -> new WmtsUpstream.Response(200, "text/xml", new byte[0])));
        assertEquals(424, failure((uri, timeout) -> {
            throw new TileUpstreamException(424, "auth");
        }));
    }

    @Test
    public void missingUpstreamTileIsEmpty() throws Exception {
        try (WmtsTileSource source = new WmtsTileSource((uri, timeout) -> new WmtsUpstream.Response(404, null, null))) {
            MapTileLayer layer = source.parse(new HakunaConfigParser(baseProps()), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer");
            assertFalse(source.getTile(layer, "WebMercatorQuad", "5", 12, 7, "image/png", Map.of()).isPresent());
        }
    }

    @Test
    public void tileKeepsTheUpstreamCachingAnd429ItsRetryAfter() throws Exception {
        HttpHeaders headers = HttpHeaders.of(Map.of("Cache-Control", List.of("max-age=3600", "private"), "Age", List.of("12"), "ETag",
                List.of("\"t1\""), "Retry-After", List.of("7")), (n, v) -> true);
        try (WmtsTileSource source = new WmtsTileSource(
                (uri, timeout) -> new WmtsUpstream.Response(200, "image/png", PNG_BYTES, headers))) {
            MapTileLayer layer = source.parse(new HakunaConfigParser(baseProps()), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer");
            Tile tile = source.getTile(layer, "WebMercatorQuad", "5", 12, 7, "image/png", Map.of()).get();
            assertEquals("max-age=3600, private", tile.getCacheControl());
            assertEquals("12", tile.getAge());
            assertEquals("\"t1\"", tile.getETag());
        }
        try (WmtsTileSource source = new WmtsTileSource(
                (uri, timeout) -> new WmtsUpstream.Response(200, "image/png", PNG_BYTES))) {
            MapTileLayer layer = source.parse(new HakunaConfigParser(baseProps()), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer");
            Tile tile = source.getTile(layer, "WebMercatorQuad", "5", 12, 7, "image/png", Map.of()).get();
            assertEquals(WmtsTileSource.DEFAULT_CACHE_CONTROL, tile.getCacheControl());
            assertNull(tile.getETag());
        }
        try (WmtsTileSource source = new WmtsTileSource(
                (uri, timeout) -> new WmtsUpstream.Response(429, null, new byte[0], headers))) {
            MapTileLayer layer = source.parse(new HakunaConfigParser(baseProps()), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer");
            TileUpstreamException e = assertThrows(TileUpstreamException.class,
                    () -> source.getTile(layer, "WebMercatorQuad", "5", 12, 7, "image/png", Map.of()));
            assertEquals(429, e.getStatus());
            assertEquals(Long.valueOf(7), e.getRetryAfterSeconds());
        }
    }

    @Test(timeout = 20_000)
    public void stalledBodyTimesOut() throws Exception {
        try (WmtsTileSource source = new WmtsTileSource()) {
            Properties p = baseProps();
            p.setProperty("tiles.layers.wmts_layer.wmts.readTimeout", "0");
            assertThrows(IllegalArgumentException.class, () -> source.parse(new HakunaConfigParser(p), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer"));
            p.setProperty("tiles.layers.wmts_layer.wmts.readTimeout", "1");
            MapTileLayer layer = source.parse(new HakunaConfigParser(p), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer");

            TileUpstreamException e = assertThrows(TileUpstreamException.class,
                    () -> source.getTile(layer, "WebMercatorQuad", "10", 600, 7, "image/png", Map.of()));
            assertEquals(504, e.getStatus());
        }
    }

    @Test(timeout = 20_000)
    public void oversizedTileIsRefused() throws Exception {
        try (WmtsTileSource source = new WmtsTileSource()) {
            MapTileLayer layer = source.parse(new HakunaConfigParser(baseProps()), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer");

            TileUpstreamException e = assertThrows(TileUpstreamException.class,
                    () -> source.getTile(layer, "WebMercatorQuad", "10", 601, 7, "image/png", Map.of()));
            assertEquals(502, e.getStatus());
            assertTrue(e.getMessage(), e.getMessage().contains("exceeds"));
        }
    }

    @Test
    public void onlyRasterImagesArePassed() throws Exception {
        for (String type : new String[] { "image/svg+xml", "IMAGE/SVG+XML; charset=utf-8", "image/", "text/html" }) {
            assertEquals(type, 502, failure((uri, timeout) -> new WmtsUpstream.Response(200, type, PNG_BYTES)));
        }
        Properties p = baseProps();
        p.setProperty("tiles.layers.wmts_layer.wmts.format", "image/svg+xml");
        try (WmtsTileSource source = new WmtsTileSource(
                (uri, timeout) -> new WmtsUpstream.Response(200, null, PNG_BYTES))) {
            MapTileLayer layer = source.parse(new HakunaConfigParser(p), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer");
            assertThrows(TileUpstreamException.class,
                    () -> source.getTile(layer, "WebMercatorQuad", "5", 12, 7, "image/svg+xml", Map.of()));
        }
    }

    @Test
    public void addressOutsideTheMatrixSetIsNotSentUpstream() throws Exception {
        try (WmtsTileSource source = new WmtsTileSource()) {
            MapTileLayer layer = source.parse(new HakunaConfigParser(baseProps()), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer");

            for (String matrix : new String[] { ".", "..", "25", "EPSG:3857:5" }) {
                assertFalse(matrix, source.getTile(layer, "WebMercatorQuad", matrix, 0, 0, "image/png", Map.of())
                        .isPresent());
            }
            for (long[] rc : new long[][] { { -1, 0 }, { 0, -1 }, { 32, 0 }, { 0, Long.MAX_VALUE } }) {
                assertFalse(source.getTile(layer, "WebMercatorQuad", "5", rc[0], rc[1], "image/png", Map.of())
                        .isPresent());
            }
            assertNull(lastRequest.get());
        }
    }

    @Test
    public void configuredMatrixIdIsSentAsIs() throws Exception {
        TileMatrixSet tm35 = new TileMatrixSet("TM35", "TM35", "http://www.opengis.net/def/crs/EPSG/0/3067", 3067,
                List.of(new TileMatrix("EPSG:3067:0", 1, 1, 0, 0, 256, 256, 1, 1)));
        try (WmtsTileSource source = new WmtsTileSource()) {
            Properties p = baseProps();
            p.setProperty("tiles.layers.wmts_layer.tileMatrixSets", "TM35");
            p.setProperty("tiles.layers.wmts_layer.wmts.tms.TM35", "upstream-tm35");
            MapTileLayer layer = source.parse(new HakunaConfigParser(p), Path.of("."),
                    new DefaultTileMatrixSetRegistry(List.of(tm35)), "wmts_layer");

            assertTrue(source.getTile(layer, "TM35", "EPSG:3067:0", 0, 0, "image/png", Map.of()).isPresent());
            assertTrue(lastRequest.get(), lastRequest.get().contains("TILEMATRIX=EPSG%3A3067%3A0"));
        }
    }

    @Test
    public void apiKeyStaysOutOfStartupErrorsAndLoggedCauses() throws Exception {
        try (WmtsTileSource source = new WmtsTileSource((uri, timeout) -> {
            throw new IOException("HTTP 403 for URL: " + uri);
        })) {
            Properties p = baseProps();
            p.setProperty("tiles.layers.wmts_layer.wmts.param.api-key", "s3cret-key");
            MapTileLayer layer = source.parse(new HakunaConfigParser(p), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer");
            TileUpstreamException e = assertThrows(TileUpstreamException.class,
                    () -> source.getTile(layer, "WebMercatorQuad", "5", 12, 7, "image/png", Map.of()));
            assertFalse(e.getCause().getMessage(), e.getCause().getMessage().contains("s3cret-key"));

            p.setProperty("tiles.layers.wmts_layer.wmts.baseUrl", baseUrl + "?api-key=s3cret key");
            IllegalArgumentException startup = assertThrows(IllegalArgumentException.class,
                    () -> source.parse(new HakunaConfigParser(p), Path.of("."), new DefaultTileMatrixSetRegistry(),
                            "wmts_layer"));
            assertFalse(startup.getMessage(), startup.getMessage().contains("s3cret"));
            assertNull(startup.getCause());
        }
    }

    private int failure(WmtsUpstream upstream) throws Exception {
        try (WmtsTileSource source = new WmtsTileSource(upstream)) {
            MapTileLayer layer = source.parse(new HakunaConfigParser(baseProps()), Path.of("."),
                    new DefaultTileMatrixSetRegistry(), "wmts_layer");
            return assertThrows(TileUpstreamException.class,
                    () -> source.getTile(layer, "WebMercatorQuad", "5", 12, 7, "image/png", Map.of())).getStatus();
        }
    }
}
