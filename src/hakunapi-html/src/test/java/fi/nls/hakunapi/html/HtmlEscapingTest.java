package fi.nls.hakunapi.html;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.FeatureWriter;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.SingleFeatureWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometryDimension;
import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.schemas.CollectionInfo;
import fi.nls.hakunapi.core.schemas.CollectionsContent;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.schemas.Queryables;
import fi.nls.hakunapi.core.schemas.Root;
import fi.nls.hakunapi.html.model.HTMLContext;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.StringSchema;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

public class HtmlEscapingTest {

    private static final String EVIL = "\"><img src=x onerror=alert(1)></script><script>alert(2)</script>'\\";
    private static final Pattern DATA = Pattern.compile("var data = (.*?);\n", Pattern.DOTALL);
    private static final Pattern HREF = Pattern.compile("href=\"(https://example[^\"]*)\"");

    private static final Pattern ANY_HREF = Pattern.compile("href=\"([^\"]*)\"");

    @Test
    public void testHostileValuesStayText() throws Exception {
        OutputFormatHTML html = format(Map.of("type", "html", "tileUrl", EVIL, "tileAttribution", EVIL,
                "tileOriginX", " -548576 ", "tileOriginY", "8388608"));
        List<Link> links = List.of(new Link(EVIL, "describedby", "text/html", EVIL));
        ObjectMapper om = new ObjectMapper();

        List<String> pages = new ArrayList<>();
        String items = items(html, EVIL, links);
        String item = item(html, EVIL, links);
        pages.add(items);
        pages.add(item);

        CollectionInfo info = new CollectionInfo(EVIL, EVIL, EVIL, links, null, new String[] { EVIL }, EVIL);
        Queryables queryables = new Queryables(EVIL, EVIL, EVIL, EVIL);
        queryables.addProperty(EVIL, new StringSchema());
        pages.add(page(html, "collections.ftl", new CollectionsContent(links, List.of(info))));
        pages.add(page(html, "collectionInfo.ftl", info));
        pages.add(page(html, "queryables.ftl", queryables));
        pages.add(page(html, "root.ftl", new Root.Builder(EVIL, EVIL, EVIL, "", "text/html").build()));
        pages.add(page(html, "api.ftl", null));

        for (String page : pages) {
            assertFalse(page, page.contains(EVIL));
            assertFalse(page, page.contains("<img"));
            assertFalse(page, page.contains("<script>alert"));
        }

        assertEquals(EVIL, om.readTree(data(items)).get(0).get("id").asString());
        JsonNode feature = om.readTree(data(item));
        assertEquals(EVIL, feature.get("id").asString());
        assertEquals("Point", feature.get("geometry").get("type").asString());
        assertTrue(items.contains("crsConfig.origin = [-548576, 8388608];"));
    }

    @Test
    public void testOrdinaryLinksUnchanged() throws Exception {
        List<Link> links = List.of(
                new Link("https://example.org/items?f=html&limit=1", "self", "text/html", "This document"),
                new Link("https://example.org/items?f=html&limit=1&offset=1", "next", "text/html", "Next page"));

        Matcher m = HREF.matcher(items(format(Map.of("type", "html")), "1", links));
        List<String> hrefs = new ArrayList<>();
        while (m.find()) {
            hrefs.add(m.group(1).replace("&amp;", "&"));
        }

        // Both <link> elements in the head, then the pagination
        assertEquals(List.of(links.get(0).getHref(), links.get(1).getHref(), links.get(1).getHref()), hrefs);
    }

    @Test
    public void testScriptUrlsAreNotLinks() throws Exception {
        OutputFormatHTML html = format(Map.of("type", "html"));
        for (String bad : List.of("javascript:alert(1)", " JaVaScRiPt:alert(1)", "java\tscript:alert(1)")) {
            List<Link> links = new ArrayList<>();
            for (String rel : List.of("describedby", "prev", "next")) {
                links.add(new Link(bad, rel, "text/html", "bad " + rel));
            }
            links.add(new Link("http://example.org/a", "describedby", "text/html", "http"));
            links.add(new Link("HTTPS://example.org/b", "describedby", "text/html", "https"));
            links.add(new Link("//example.org/c", "describedby", "text/html", "host"));
            links.add(new Link("mailto:a@example.org", "describedby", "text/html", "mail"));
            links.add(new Link("d/e:f", "describedby", "text/html", "relative"));
            CollectionInfo info = new CollectionInfo("a b", "t", "d", links, null, new String[] { bad }, bad);

            String collectionInfo = page(html, "collectionInfo.ftl", info);
            List<String> pages = List.of(
                    items(html, "1", links),
                    item(html, "1", links),
                    collectionInfo,
                    page(html, "collections.ftl", new CollectionsContent(links, List.of(info))),
                    page(html, "root.ftl", new Root.Builder("t", "d", "", "", "text/html").additionalLinks(links).build()),
                    page(html, "conformance.ftl", Map.of("conformsTo", List.of(bad))),
                    page(html, "queryables.ftl", new Queryables("q", "t", "d", "a b"), bad));
            for (String page : pages) {
                Matcher m = ANY_HREF.matcher(page);
                while (m.find()) {
                    String href = m.group(1).replaceAll("&#\\d+;|\\s", "").toLowerCase(Locale.ROOT);
                    assertFalse(page, href.startsWith("javascript:"));
                }
            }
            for (String href : List.of("http://example.org/a", "HTTPS://example.org/b", "//example.org/c",
                    "mailto:a@example.org", "d/e:f")) {
                assertTrue(collectionInfo.contains("href=\"" + href + "\""));
            }
            assertTrue(collectionInfo.contains("bad describedby"));
            assertTrue(collectionInfo.contains("href=\"collections/a%20b/items\""));
        }
    }

    private static OutputFormatHTML format(Map<String, String> params) {
        return (OutputFormatHTML) new OutputFormatFactoryHTML().create(params);
    }

    private static String data(String page) {
        Matcher m = DATA.matcher(page);
        assertTrue(m.find());
        return m.group(1);
    }

    private static String items(OutputFormatHTML html, String value, List<Link> links) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (FeatureCollectionWriter w = html.getFeatureCollectionWriter()) {
            w.init(out, srid());
            w.startFeatureCollection(featureType(value), value);
            w.startFeature(value);
            write(w, value);
            w.endFeature();
            w.endFeatureCollection();
            w.end(true, links, 1);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static String item(OutputFormatHTML html, String value, List<Link> links) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (SingleFeatureWriter w = html.getSingleFeatureWriter()) {
            w.init(out, srid());
            w.startFeature(featureType(value), value, value);
            write(w, value);
            w.endFeature();
            w.end(true, links, 1);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static void write(FeatureWriter w, String value) throws Exception {
        w.writeGeometry("geometry", new HakunaGeometryJTS(new GeometryFactory().createPoint(new Coordinate(1, 2))));
        w.writeProperty(value, value);
        w.writeStartArray("array");
        w.writeProperty("array", value);
        w.writeCloseArray();
    }

    private static SRIDCode srid() {
        return new SRIDCode(3067, false, false, HakunaGeometryDimension.XY, null, null, EVIL);
    }

    private static FeatureType featureType(String value) {
        SimpleFeatureType ft = new SimpleFeatureType() {
            @Override
            public FeatureProducer getFeatureProducer() {
                return null;
            }
        };
        ft.setName(value);
        ft.setTitle(value);
        ft.setDescription(value);
        ft.setGeom(new HakunaPropertyGeometry("geometry", "t", "geometry", true, HakunaGeometryType.POINT,
                new int[] { 3067 }, 3067, 2, false));
        return ft;
    }

    private static <T> String page(OutputFormatHTML html, String template, T model) throws Exception {
        return page(html, template, model, EVIL);
    }

    private static <T> String page(OutputFormatHTML html, String template, T model, String basePath) throws Exception {
        FeatureServiceConfig service = new FeatureServiceConfig() {
            @Override
            public Collection<FeatureType> getCollections() {
                return Collections.emptyList();
            }

            @Override
            public FeatureType getCollection(String name) {
                return null;
            }

            @Override
            public OutputFormat getOutputFormat(String f) {
                return null;
            }

            @Override
            public Collection<OutputFormat> getOutputFormats() {
                return Collections.emptyList();
            }
        };
        service.setInfo(new Info().title(EVIL));

        StringWriter out = new StringWriter();
        html.getConfiguration().getTemplate(template).process(new HTMLContext<>(service, basePath, model), out);
        return out.toString();
    }

}
