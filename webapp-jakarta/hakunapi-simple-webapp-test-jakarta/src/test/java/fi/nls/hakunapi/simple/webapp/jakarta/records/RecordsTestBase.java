package fi.nls.hakunapi.simple.webapp.jakarta.records;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.security.Principal;
import java.util.List;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.client.Invocation;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;

import org.glassfish.jersey.test.JerseyTest;

import com.jayway.jsonpath.JsonPath;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

public abstract class RecordsTestBase extends JerseyTest {

    private static final String USER = "X-Test-User";

    protected static Application boot(String configResource) {
        File file = new File(RecordsTestBase.class.getClassLoader().getResource(configResource).getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        return new SimpleFeaturesApplication(sc).register(new LoginFilter());
    }

    protected static Response get(WebTarget target, String user) {
        Invocation.Builder request = target.request();
        return user == null ? request.get() : request.header(USER, user).get();
    }

    protected static String json(WebTarget target, String user) {
        Response r = get(target, user);
        String json = r.readEntity(String.class);
        assertEquals(json, 200, r.getStatus());
        return json;
    }

    protected static List<String> links(String json, String rel) {
        return JsonPath.read(json, "$.links[?(@.rel == '" + rel + "')].href");
    }

    private static class LoginFilter implements ContainerRequestFilter {

        @Override
        public void filter(ContainerRequestContext request) {
            String user = request.getHeaderString(USER);
            if (user == null) {
                return;
            }
            request.setSecurityContext(new SecurityContext() {

                @Override
                public Principal getUserPrincipal() {
                    return () -> user;
                }

                @Override
                public boolean isUserInRole(String role) {
                    return false;
                }

                @Override
                public boolean isSecure() {
                    return true;
                }

                @Override
                public String getAuthenticationScheme() {
                    return "test";
                }

            });
        }

    }

}
