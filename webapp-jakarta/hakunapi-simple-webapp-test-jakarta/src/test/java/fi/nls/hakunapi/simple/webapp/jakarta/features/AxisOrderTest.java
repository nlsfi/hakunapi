package fi.nls.hakunapi.simple.webapp.jakarta.features;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.util.List;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Application;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import com.jayway.jsonpath.JsonPath;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

/**
 * bbox and filter coordinates follow the axis order of bbox-crs / filter-crs,
 * lon,lat when absent: https://github.com/opengeospatial/ogcapi-features/issues/1095
 */
public class AxisOrderTest extends JerseyTest {

    private static final String EPSG_4326 = "http://www.opengis.net/def/crs/EPSG/0/4326";

    @Override
    protected Application configure() {
        File file = new File(getClass().getClassLoader().getResource("hakuna_axis_order/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        return new SimpleFeaturesApplication(sc);
    }

    @Test
    public void testBbox() {
        assertIds(items().queryParam("bbox", "36,32,37,33"), 1);
        assertIds(items().queryParam("bbox", "32,36,33,37").queryParam("bbox-crs", EPSG_4326), 1);
    }

    @Test
    public void testFilter() {
        assertIds(filter("S_INTERSECTS(geometry,BBOX(36,32,37,33))", null), 1);
        assertIds(filter("S_INTERSECTS(geometry,BBOX(32,36,33,37))", EPSG_4326), 1);

        assertIds(filter("S_INTERSECTS(geometry,POLYGON((36 32,37 32,37 33,36 33,36 32)))", null), 1);
        assertIds(filter("S_INTERSECTS(geometry,POLYGON((32 36,32 37,33 37,33 36,32 36)))", EPSG_4326), 1);

        assertIds(filter("S_INTERSECTS(geometry,POINT(36.074561 32.649691))", null), 1);
        assertIds(filter("S_INTERSECTS(geometry,POINT(32.649691 36.074561))", EPSG_4326), 1);
    }

    private WebTarget items() {
        return target("/collections/points/items");
    }

    private WebTarget filter(String filter, String filterCrs) {
        WebTarget t = items().queryParam("filter", filter);
        return filterCrs == null ? t : t.queryParam("filter-crs", filterCrs);
    }

    private static void assertIds(WebTarget t, int expectedId) {
        String response = t.request().get(String.class);
        List<Object> ids = JsonPath.read(response, "$.features[*].id");
        assertEquals(1, ids.size());
        assertEquals(String.valueOf(expectedId), String.valueOf(ids.get(0)));
    }

}
