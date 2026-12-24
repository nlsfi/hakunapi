package fi.nls.hakunapi.simple.servlet.jakarta;

import java.io.IOException;

import jakarta.annotation.Priority;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.ext.WriterInterceptor;
import jakarta.ws.rs.ext.WriterInterceptorContext;

/**
 * Cuts the connection when writing a response fails after the status has been sent. Jersey only logs the failure and
 * the servlet container would end the response as if it was whole.
 *
 * Two parts: the interceptor, registered to Jersey, tells of the failure in a request attribute, and the servlet filter
 * throws to the container.
 *
 * A client of HTTP/1.0 cannot tell a cut connection from the end of the response, so a proxy in front must use
 * HTTP/1.1 (nginx: proxy_http_version 1.1).
 */
@WebFilter(urlPatterns = "/*", asyncSupported = true)
@Priority(1) // The outermost, to see the failures of the other interceptors
public class FailedResponseFilter implements Filter, WriterInterceptor {

    private static final String FAILURE = FailedResponseFilter.class.getName();

    @Override
    public void aroundWriteTo(WriterInterceptorContext context) throws IOException, WebApplicationException {
        // Nothing was sent if an error response is written after a failure
        context.removeProperty(FAILURE);
        try {
            context.proceed();
        } catch (IOException | RuntimeException | Error e) {
            context.setProperty(FAILURE, true);
            throw e;
        }
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        chain.doFilter(request, response);
        if (request.getAttribute(FAILURE) != null) {
            // Without the cause: it has been logged, and the container would log its stack trace once more
            throw new ServletException("Response was not written to its end");
        }
    }

}
