package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;

import org.junit.BeforeClass;
import org.junit.Test;
import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.bytes.ByteSource;
import fi.nls.hakunapi.bytes.PreadFile;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.projection.NOPProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformerFactory;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.core.property.HakunaPropertyWriters;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyString;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;

public class FlatgeobufFeatureProducerTest {

    private static Flatgeobuf fgb;
    private static FlatgeobufFeatureType ft;
    private static FlatgeobufFeatureProducer producer;

    @BeforeClass
    public static void setup() throws Exception {
        Path testFile = FlatgeobufTestUtil.getTestFile("countries.fgb");
        ByteSource file = new PreadFile(testFile);
        fgb = new Flatgeobuf(file);

        ft = new FlatgeobufFeatureType(fgb);
        ft.setName("countries");

        // Set up minimal id property
        String idCol = "id";
        ft.setId(new HakunaPropertyString("id", idCol, idCol, false, true,
                HakunaPropertyWriters.getIdPropertyWriter(ft, "countries", "id", HakunaPropertyType.STRING)));

        // Set up geometry property
        ft.setGeom(new HakunaPropertyGeometry("geometry", "geometry", "geometry", false,
                HakunaGeometryType.MULTIPOLYGON, new int[]{4326}, 4326, 2,
                HakunaPropertyWriters.getGeometryPropertyWriter("geometry", true)));

        ft.setProjectionTransformerFactory(new ProjectionTransformerFactory() {

            @Override
            public ProjectionTransformer getTransformer(int fromSRID, int toSRID) throws Exception {
                return NOPProjectionTransformer.INSTANCE;
            }

            @Override
            public ProjectionTransformer toCRS84(int fromSRID) throws Exception {
                return NOPProjectionTransformer.INSTANCE;
            }

            @Override
            public ProjectionTransformer fromCRS84(int toSRID) throws Exception {
                return NOPProjectionTransformer.INSTANCE;
            }

            @Override
            public String getWKT(int srid) {
                throw new UnsupportedOperationException();
            }

        });

        ft.setProperties(new ArrayList<>());
        ft.setStaticFilters(Collections.emptyList());

        producer = new FlatgeobufFeatureProducer();
    }

    @Test
    public void testGetNumberMatchedNoFilters() throws Exception {
        GetFeatureRequest request = new GetFeatureRequest();
        request.setSRID(4326);

        GetFeatureCollection collection = new GetFeatureCollection(ft);

        int count = producer.getNumberMatched(request, collection);

        // countries.fgb should have 179 countries
        assertEquals(179, count);
    }

    @Test
    public void testGetNumberMatchedWithDenyFilter() throws Exception {
        GetFeatureRequest request = new GetFeatureRequest();
        request.setSRID(4326);

        GetFeatureCollection collection = new GetFeatureCollection(ft);
        collection.addFilter(Filter.DENY);

        int count = producer.getNumberMatched(request, collection);

        assertEquals(0, count);
    }

    @Test
    public void testSequentialStreamCountsAllFeatures() throws Exception {
        int count = 0;
        try (FeatureStream stream = new FlatgeobufSequentialFeatureStream(fgb, 0, vp -> true, new int[0], 0, NOPProjectionTransformer.INSTANCE)) {
            while (stream.hasNext()) {
                stream.next();
                count++;
            }
        }

        assertEquals(179, count);
    }

    @Test
    public void testSequentialStreamWithOffset() throws Exception {
        int count = 0;
        int offset = 10;
        try (FeatureStream stream = new FlatgeobufSequentialFeatureStream(fgb, offset, vp -> true, new int[0],0,  NOPProjectionTransformer.INSTANCE)) {
            while (stream.hasNext()) {
                stream.next();
                count++;
            }
        }

        assertEquals(179 - offset, count);
    }

    @Test
    public void testSequentialStreamWithFilter() throws Exception {
        // Filter that accepts only every other feature
        int[] counter = {0};
        int count = 0;
        try (FeatureStream stream = new FlatgeobufSequentialFeatureStream(fgb, 0, vp -> (counter[0]++ % 2 == 0), new int[0],0,  NOPProjectionTransformer.INSTANCE)) {
            while (stream.hasNext()) {
                stream.next();
                count++;
            }
        }

        // Should be roughly half (90 features: 0, 2, 4, ... 178)
        assertEquals(90, count);
    }

    @Test
    public void testGetFeaturesReturnsStream() throws Exception {
        GetFeatureRequest request = new GetFeatureRequest();
        request.setSRID(4326);
        request.setLimit(10);

        GetFeatureCollection collection = new GetFeatureCollection(ft);

        try (FeatureStream stream = producer.getFeatures(request, collection)) {
            int count = 0;
            while (stream.hasNext()) {
                stream.next();
                count++;
            }
            assertTrue(count > 0);
        }
    }

    @Test
    public void testIndexedStreamWithBbox() throws Exception {
        // Bbox covering Europe (roughly)
        Envelope europeBbox = new Envelope(-10, 40, 35, 70);

        int count = 0;
        try (FlatgeobufIndexedFeatureStream stream = new FlatgeobufIndexedFeatureStream(fgb, europeBbox, 0, LimitParam.UNLIMITED, null, null, new int[0], 0,  NOPProjectionTransformer.INSTANCE)) {
            while (stream.hasNext()) {
                stream.next();
                count++;
            }
        }

        // Should find some but not all countries
        assertTrue("Should find some countries in Europe bbox", count > 0);
        assertTrue("Should not find all countries in Europe bbox", count < 179);
    }

    @Test
    public void testIndexedStreamWithSmallBbox() throws Exception {
        // Small bbox that should match very few countries
        Envelope smallBbox = new Envelope(24, 26, 60, 62); // Around Finland

        int count = 0;
        try (FlatgeobufIndexedFeatureStream stream = new FlatgeobufIndexedFeatureStream(fgb, smallBbox, 0, LimitParam.UNLIMITED, null, null, new int[0], 0,  NOPProjectionTransformer.INSTANCE)) {
            while (stream.hasNext()) {
                stream.next();
                count++;
            }
        }

        // Should find at least 1 (Finland)
        assertTrue("Should find at least one country", count >= 1);
        // Should find much fewer than total
        assertTrue("Should find much fewer than all countries", count < 20);
    }

    @Test
    public void testFilterById() throws Exception {
        GetFeatureRequest req = new GetFeatureRequest();
        GetFeatureCollection c = new GetFeatureCollection(ft);
        c.addFilter(Filter.equalTo(ft.getId(), "FIN"));
        req.addCollection(c);

        int count = 0;
        try (FeatureStream stream = new FlatgeobufFeatureProducer().getFeatures(req, c)) {
            while (stream.hasNext()) {
                stream.next();
                count++;
            }
        }

        assertEquals("Should find exactly one feature with that ID", 1, count);
    }

    @Test
    public void testFilterByIdString() throws Exception {
        // The filter predicate receives the RAW provider
        // In countries.fgb, the ID column is a String type (e.g., "ATA", "ARG", etc.)
        int idColumnIndex = 1;

        // Get first ID
        final Object[] firstId = {null};
        try (FlatgeobufSequentialFeatureStream stream = new FlatgeobufSequentialFeatureStream(fgb, 0, vp -> {
            if (firstId[0] == null) {
                firstId[0] = vp.getObject(idColumnIndex);
            }
            return true;
        }, new int[0],0,  NOPProjectionTransformer.INSTANCE)) {
            if (stream.hasNext()) {
                stream.next();
            }
        }

        assertTrue("Should have found first ID", firstId[0] != null);
        assertTrue("ID should be a String in countries.fgb", firstId[0] instanceof String);

        // Test filtering with exact String match (this should work for String IDs)
        final String targetIdString = (String) firstId[0];
        int countString = 0;
        try (FlatgeobufSequentialFeatureStream stream = new FlatgeobufSequentialFeatureStream(fgb, 0,
                vp -> !vp.isNull(idColumnIndex) && targetIdString.equals(vp.getObject(idColumnIndex)), new int[0],0,  NOPProjectionTransformer.INSTANCE)) {
            while (stream.hasNext()) {
                stream.next();
                countString++;
            }
        }

        System.out.println("Target ID: " + targetIdString);
        System.out.println("Count with String comparison: " + countString);

        // String comparison should find exactly one match
        assertEquals("Should find exactly one feature with String comparison", 1, countString);
    }

    @Test
    public void testMultiPolygonGeometry() throws Exception {
        // Test reading MultiPolygon geometries directly from FlatGeobuf file
        int[] indexMap = {0}; // Map index 0 to provider index 0 (geometry)
        int count = 0;
        try (FlatgeobufSequentialFeatureStream stream = new FlatgeobufSequentialFeatureStream(fgb, 0, vp -> true, indexMap, 4326, NOPProjectionTransformer.INSTANCE)) {
            while (stream.hasNext() && count < 5) {
                fi.nls.hakunapi.core.ValueProvider vp = stream.next();

                Object geomObj = vp.getHakunaGeometry(0);
                if (geomObj != null) {
                    System.out.println("\n=== Feature " + count + " ===");
                    System.out.println("Geometry type: " + geomObj.getClass().getSimpleName());

                    if (geomObj instanceof fi.nls.hakunapi.source.flatgeobuf.geometry.HakunaMultiPolygonGeometryFgb) {
                        fi.nls.hakunapi.source.flatgeobuf.geometry.HakunaMultiPolygonGeometryFgb mpg =
                            (fi.nls.hakunapi.source.flatgeobuf.geometry.HakunaMultiPolygonGeometryFgb) geomObj;

                        org.locationtech.jts.geom.Geometry jtsGeom = mpg.toJTSGeometry();
                        System.out.println("JTS Geometry type: " + jtsGeom.getGeometryType());
                        System.out.println("Num geometries: " + jtsGeom.getNumGeometries());
                        System.out.println("Is valid: " + jtsGeom.isValid());

                        if (jtsGeom instanceof org.locationtech.jts.geom.MultiPolygon) {
                            org.locationtech.jts.geom.MultiPolygon mp = (org.locationtech.jts.geom.MultiPolygon) jtsGeom;
                            for (int i = 0; i < Math.min(mp.getNumGeometries(), 3); i++) {
                                org.locationtech.jts.geom.Polygon poly = (org.locationtech.jts.geom.Polygon) mp.getGeometryN(i);
                                System.out.println("  Polygon " + i + ": " + poly.getNumInteriorRing() + " holes, "
                                    + poly.getExteriorRing().getNumPoints() + " points in exterior");
                            }
                        }
                    }
                }
                count++;
            }
        }

        assertTrue("Should have processed some features", count > 0);
    }

}
