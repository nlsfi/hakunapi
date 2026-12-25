package fi.nls.hakunapi.simple.servlet.jakarta;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.ws.rs.ext.WriterInterceptorContext;

public class FailedResponseFilterTest {

    // Jersey keeps the properties of a request in the attributes of the servlet request
    private final Map<String, Object> attributes = new HashMap<>();
    private final FailedResponseFilter filter = new FailedResponseFilter();

    @Test
    public void testFailureIsThrownToTheContainer() throws Exception {
        IOException failure = new IOException("failed");
        assertThrows(ServletException.class, () -> filter.doFilter(request(), null, (req, res) -> {
            assertSame(failure, assertThrows(IOException.class, () -> filter.aroundWriteTo(context(failure))));
        }));
    }

    @Test
    public void testAnErrorResponseIsWhole() throws Exception {
        filter.doFilter(request(), null, (req, res) -> {
            assertThrows(IOException.class, () -> filter.aroundWriteTo(context(new IOException("failed"))));
            filter.aroundWriteTo(context(null));
        });
    }

    private WriterInterceptorContext context(IOException failure) {
        return (WriterInterceptorContext) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] { WriterInterceptorContext.class }, (p, m, a) -> {
                    switch (m.getName()) {
                    case "setProperty": attributes.put((String) a[0], a[1]); return null;
                    case "removeProperty": attributes.remove(a[0]); return null;
                    case "proceed":
                        if (failure != null) {
                            throw failure;
                        }
                        return null;
                    default: throw new UnsupportedOperationException(m.getName());
                    }
                });
    }

    private ServletRequest request() {
        return (ServletRequest) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] { ServletRequest.class }, (p, m, a) -> attributes.get(a[0]));
    }

}
