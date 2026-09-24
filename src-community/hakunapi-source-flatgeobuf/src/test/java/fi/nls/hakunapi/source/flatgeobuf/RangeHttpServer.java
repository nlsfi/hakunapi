package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URL;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Serves one file on an ephemeral local port, answering HEAD with
 * Content-Length and GET with a single Range. Counts the GET requests.
 */
public class RangeHttpServer implements AutoCloseable {

    // Unique path per server: HttpPageCache is JVM-wide and keyed by URL, and an
    // ephemeral port may be handed out again after stop()
    private static final AtomicInteger SEQ = new AtomicInteger();

    public final AtomicInteger gets = new AtomicInteger();

    private final String path = "/file" + SEQ.incrementAndGet();
    private final byte[] content;
    private final HttpServer server;

    public RangeHttpServer(byte[] content) throws IOException {
        this.content = content;
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext(path, this::handle);
        server.start();
    }

    public String getURL() {
        return "http://localhost:" + server.getAddress().getPort() + path;
    }

    public URL toURL() throws Exception {
        return new URI(getURL()).toURL();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if ("HEAD".equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Content-Length", Integer.toString(content.length));
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            gets.incrementAndGet();
            // bytes=<first>-<last>, last inclusive
            String range = exchange.getRequestHeaders().getFirst("Range");
            String[] firstLast = range.substring("bytes=".length()).split("-");
            int first = Integer.parseInt(firstLast[0]);
            if (first >= content.length) {
                exchange.sendResponseHeaders(416, -1);
                return;
            }
            // Like a real server, clamp last to EOF
            int last = Math.min(Integer.parseInt(firstLast[1]), content.length - 1);
            int len = last - first + 1;
            exchange.getResponseHeaders().set("Content-Range", "bytes " + first + "-" + last + "/" + content.length);
            exchange.sendResponseHeaders(206, len);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(content, first, len);
            }
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }

}
