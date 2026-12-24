package fi.nls.hakunapi.encoding.zstd;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import jakarta.annotation.Priority;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.WriterInterceptor;
import jakarta.ws.rs.ext.WriterInterceptorContext;

import org.glassfish.jersey.internal.MapPropertiesDelegate;
import org.glassfish.jersey.server.ApplicationHandler;
import org.glassfish.jersey.server.ContainerRequest;
import org.glassfish.jersey.server.ContainerResponse;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.server.ServerProperties;
import org.junit.Before;
import org.junit.Test;

import fi.nls.hakunapi.simple.servlet.jakarta.GunzipInterceptor;
import fi.nls.hakunapi.simple.servlet.jakarta.GzipInterceptor;
import fi.nls.hakunapi.simple.servlet.jakarta.PreEncodedBytes;
import fi.nls.hakunapi.simple.servlet.jakarta.PreEncodedBytesWriter;

/** The filter and the interceptor in Jersey, which decides when streams are closed and failures mapped */
public class ZstdFeatureTest {

    private static final String ALL = "gzip, deflate, br, zstd";
    private static final byte[] BIG = "hello zstd, ".repeat(50_000).getBytes(StandardCharsets.UTF_8);

    @Path("/")
    public static class Resource {

        @GET
        @Path("big")
        public StreamingOutput big() {
            return out -> {
                for (int i = 0; i < BIG.length; i += 60_000) {
                    out.write(BIG, i, Math.min(60_000, BIG.length - i));
                }
            };
        }

        @GET
        @Path("bytes")
        public byte[] bytes() {
            return BIG;
        }

        @GET
        @Path("small")
        public String small() {
            return "small";
        }

        @GET
        @Path("empty")
        public Response empty() {
            return Response.noContent().build();
        }

        @GET
        @Path("notmodified")
        public Response notModified() {
            return Response.notModified("tag").build();
        }

        @GET
        @Path("error")
        public Response error() {
            return Response.status(404).entity("Not found ".repeat(500)).header("Vary", "Accept").build();
        }

        @GET
        @Path("png")
        public Response png() {
            return Response.ok(BIG, "image/png").build();
        }

        @GET
        @Path("length")
        public Response length() {
            return Response.ok(BIG).header("Content-Length", BIG.length).build();
        }

        @GET
        @Path("stored")
        public Response stored() {
            return Response.ok(new PreEncodedBytes(gzip(BIG))).header("Content-Encoding", "gzip").build();
        }

        /** Fails when nothing was compressed yet, some of it is in Jersey's buffer, or a part has been sent */
        @GET
        @Path("fails/{when}")
        public StreamingOutput fails(@PathParam("when") String when) {
            return out -> {
                byte[] random = new byte[400_000];
                if (!when.equals("buffered")) {
                    new Random(1).nextBytes(random);
                }
                out.write(random, 0, when.equals("early") ? 5000 : random.length);
                throw new IllegalStateException("query failed");
            };
        }
    }

    public static class Mapper implements ExceptionMapper<IllegalStateException> {
        @Override
        public Response toResponse(IllegalStateException e) {
            return Response.status(500).entity("mapped ".repeat(500)).build();
        }
    }

    /** Writes the last of its bytes only when closed */
    @Priority(Priorities.USER)
    public static class Tail implements WriterInterceptor {
        @Override
        public void aroundWriteTo(WriterInterceptorContext context) throws IOException, WebApplicationException {
            context.setOutputStream(new FilterOutputStream(context.getOutputStream()) {
                @Override
                public void write(byte[] b, int off, int len) throws IOException {
                    out.write(b, off, len);
                }

                @Override
                public void close() throws IOException {
                    out.write("tail".getBytes(StandardCharsets.UTF_8));
                    super.close();
                }
            });
            context.proceed();
        }
    }

    private Zstd zstd;
    private ByteArrayOutputStream body;

    @Before
    public void load() {
        zstd = ZstdTestLibrary.loadOrSkip(ZstdSettings.DEFAULT);
    }

    private static ResourceConfig application(Zstd zstd) {
        ResourceConfig app = new ResourceConfig(Resource.class);
        app.register(new ZstdFeature(zstd));
        app.register(GzipInterceptor.class);
        app.register(PreEncodedBytesWriter.class);
        app.register(GunzipInterceptor.class);
        app.register(Mapper.class);
        return app;
    }

    private ContainerResponse send(ResourceConfig app, String method, String path, String acceptEncoding) throws Exception {
        URI base = URI.create("http://localhost/");
        ContainerRequest request = new ContainerRequest(base, base.resolve(path), method, null, new MapPropertiesDelegate(), null);
        if (acceptEncoding != null) {
            request.header("Accept-Encoding", acceptEncoding);
        }
        body = new ByteArrayOutputStream();
        return new ApplicationHandler(app).apply(request, body).get();
    }

    private ContainerResponse get(String path, String acceptEncoding) throws Exception {
        ContainerResponse response = send(application(zstd), "GET", path, acceptEncoding);
        assertEquals(0, zstd.inUse());
        return response;
    }

    @Test
    public void testEncodings() throws Exception {
        for (String path : new String[] { "big", "bytes" }) {
            assertEquals("zstd", encoding(get(path, ALL)));
            assertArrayEquals(BIG, ZstdTestLibrary.decode(body.toByteArray()));

            assertEquals("gzip", encoding(get(path, "gzip, br")));
            assertArrayEquals(BIG, gunzip(body.toByteArray()));

            ContainerResponse plain = get(path, null);
            assertNull(encoding(plain));
            assertEquals("Accept-Encoding", plain.getHeaderString("Vary"));
            assertArrayEquals(BIG, body.toByteArray());
        }
    }

    @Test
    public void testSmallIsNotEncoded() throws Exception {
        ContainerResponse response = get("small", ALL);
        assertNull(encoding(response));
        assertEquals("Accept-Encoding", response.getHeaderString("Vary"));
        assertEquals("small", body.toString(StandardCharsets.UTF_8));
    }

    @Test
    public void testNothingToEncode() throws Exception {
        for (String path : new String[] { "empty", "notmodified" }) {
            ContainerResponse response = get(path, ALL);
            assertNull(encoding(response));
            assertNull(response.getHeaderString("Vary"));
            assertEquals(0, body.size());
        }
        for (String path : new String[] { "png", "length" }) {
            assertNull(encoding(get(path, ALL)));
            assertArrayEquals(BIG, body.toByteArray());
        }
    }

    @Test
    public void testHeadTellsTheSame() throws Exception {
        ContainerResponse response = send(application(zstd), "HEAD", "big", ALL);
        assertEquals("zstd", encoding(response));
        assertEquals(0, body.size());
        assertEquals(0, zstd.inUse());
    }

    @Test
    public void testStoredGzipIsLeftAlone() throws Exception {
        ContainerResponse response = get("stored", ALL);
        assertEquals("gzip", encoding(response));
        assertEquals("Accept-Encoding", response.getHeaderString("Vary"));
        assertArrayEquals(gzip(BIG), body.toByteArray());

        assertNull(encoding(get("stored", "zstd")));
        assertArrayEquals(BIG, body.toByteArray());
    }

    @Test
    public void testErrorResponseIsEncoded() throws Exception {
        ContainerResponse response = get("error", ALL);
        assertEquals(404, response.getStatus());
        assertEquals("zstd", encoding(response));
        assertEquals("Accept,Accept-Encoding", response.getHeaderString("Vary"));
        assertEquals("Not found ".repeat(500), new String(ZstdTestLibrary.decode(body.toByteArray()), StandardCharsets.UTF_8));
    }

    @Test
    public void testFailureBeforeAnythingIsSentIsMapped() throws Exception {
        for (String when : new String[] { "early", "buffered" }) {
            ContainerResponse response = get("fails/" + when, ALL);
            assertEquals(500, response.getStatus());
            assertEquals("zstd", encoding(response));
            assertEquals("mapped ".repeat(500),
                    new String(ZstdTestLibrary.decode(body.toByteArray()), StandardCharsets.UTF_8));
        }
    }

    @Test
    public void testFailureAfterThatIsRejectedByDecoders() throws Exception {
        get("fails/late", ALL);
        assertTrue(body.size() > 100_000);
        // Not only unfinished: decoders are lenient with that
        assertEquals("not zstd", assertThrows(IOException.class, () -> ZstdTestLibrary.decodeSoFar(body.toByteArray())).getMessage());
    }

    @Test
    public void testBufferSizeIsTheApplications() throws Exception {
        ResourceConfig app = application(zstd);
        app.property(ServerProperties.OUTBOUND_CONTENT_LENGTH_BUFFER, 1_000_000);
        ContainerResponse response = send(app, "GET", "fails/late", ALL);
        assertEquals(500, response.getStatus());
        assertEquals("mapped ".repeat(500), new String(ZstdTestLibrary.decode(body.toByteArray()), StandardCharsets.UTF_8));
    }

    @Test
    public void testAnotherStreamOnTop() throws Exception {
        ResourceConfig app = application(zstd);
        app.register(Tail.class);
        assertEquals("zstd", encoding(send(app, "GET", "big", ALL)));
        String decoded = new String(ZstdTestLibrary.decode(body.toByteArray()), StandardCharsets.UTF_8);
        assertEquals(BIG.length + 4, decoded.length());
        assertTrue(decoded.endsWith("tail"));
        assertEquals(0, zstd.inUse());
    }

    @Test
    public void testWithoutLibraryIsGzip() throws Exception {
        assertEquals("gzip", encoding(send(application(null), "GET", "big", ALL)));
        assertArrayEquals(BIG, gunzip(body.toByteArray()));
        assertNull(encoding(send(application(null), "GET", "big", "zstd")));
    }

    private static String encoding(ContainerResponse response) {
        return response.getHeaderString("Content-Encoding");
    }

    private static byte[] gzip(byte[] b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(b);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    private static byte[] gunzip(byte[] b) throws IOException {
        return new GZIPInputStream(new ByteArrayInputStream(b)).readAllBytes();
    }

}
