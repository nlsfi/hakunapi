package fi.nls.hakunapi.html;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.StringWriter;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.html.model.HTMLFeature;
import fi.nls.hakunapi.html.model.HTMLFeatureCollection;

/** The items pages of a collection without a geometry property have no map and no CRS picker. */
public class NoGeometryTemplateTest {

    @Test
    public void testItemsWithoutGeometry() throws Exception {
        String html = renderItems(collection(false));
        assertNoMap(html);
        // The links of the rows are set by the script
        assertTrue(html.contains("feature-link-7"));
        assertTrue(html.contains("var data = ["));
        assertTrue(html.contains("data.forEach("));
        assertTrue(html.contains("Askola"));
    }

    @Test
    public void testItemsWithGeometry() throws Exception {
        String html = renderItems(collection(true));
        assertMap(html);
        assertTrue(html.contains("data.forEach("));
        assertTrue(html.contains("function bboxToMapBounds()"));
    }

    @Test
    public void testItemWithoutGeometry() throws Exception {
        String html = renderItem(collection(false));
        assertNoMap(html);
        assertTrue(html.contains("Askola"));
    }

    @Test
    public void testItemWithGeometry() throws Exception {
        assertMap(renderItem(collection(true)));
    }

    private static void assertNoMap(String html) {
        assertFalse(html.contains("Switch CRS"));
        assertFalse(html.contains("id=\"map\""));
        assertFalse(html.contains("L.map("));
        assertFalse(html.contains("L.geoJSON("));
        assertFalse(html.contains("fitBounds"));
    }

    private static void assertMap(String html) {
        assertTrue(html.contains("Switch CRS"));
        assertTrue(html.contains("EPSG:3067"));
        assertTrue(html.contains("id=\"map\""));
        assertTrue(html.contains("L.map("));
        assertTrue(html.contains("L.geoJSON("));
    }

    private static SimpleFeatureType collection(boolean geometry) {
        SimpleFeatureType ft = new SimpleFeatureType() {
            @Override
            public FeatureProducer getFeatureProducer() {
                return null;
            }
        };
        ft.setName("codes");
        if (geometry) {
            ft.setGeom(new HakunaPropertyGeometry("geom", "t", "geom", true, HakunaGeometryType.POINT, new int[] { 3067 }, 3067, 2, true));
        }
        return ft;
    }

    private static HTMLFeature feature(SimpleFeatureType ft) {
        HTMLFeature f = new HTMLFeature();
        f.setId("7");
        f.getProperties().put("name", "Askola");
        f.setFeatureType(ft);
        f.setSrid(84);
        f.setSridCode(SRIDCode.CRS84);
        f.setSettings(new OutputFormatHTMLSettings());
        f.setLinks(List.of());
        if (ft.getGeom() != null) {
            f.setGeometry("{\"type\":\"Point\",\"coordinates\":[25,60]}");
        }
        return f;
    }

    private static String renderItem(SimpleFeatureType ft) throws Exception {
        return render("feature.ftl", feature(ft));
    }

    private static String renderItems(SimpleFeatureType ft) throws Exception {
        HTMLFeatureCollection fc = new HTMLFeatureCollection();
        fc.setFeatureType(ft);
        fc.setSrid(84);
        fc.setSridCode(SRIDCode.CRS84);
        fc.setSettings(new OutputFormatHTMLSettings());
        fc.setLinks(List.of());
        fc.add(feature(ft));
        return render("featureCollection.ftl", fc);
    }

    private static String render(String template, Object model) throws Exception {
        OutputFormatHTML html = (OutputFormatHTML) new OutputFormatFactoryHTML().create(Map.of("type", "html"));
        StringWriter out = new StringWriter();
        html.getConfiguration().getTemplate(template).process(model, out);
        return out.toString();
    }

}
