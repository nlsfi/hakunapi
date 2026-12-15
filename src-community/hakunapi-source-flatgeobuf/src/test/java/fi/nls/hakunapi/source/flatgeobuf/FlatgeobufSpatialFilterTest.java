package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.BiPredicate;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.io.ByteOrderValues;
import org.locationtech.jts.io.WKBWriter;
import org.locationtech.jts.io.WKTReader;

import fi.nls.hakunapi.bytes.ByteReader;
import fi.nls.hakunapi.bytes.ByteSource;
import fi.nls.hakunapi.bytes.ByteWindow;
import fi.nls.hakunapi.bytes.PreadFile;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.geom.HakunaGeometry;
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
import fi.nls.hakunapi.core.util.EmptyFeatureStream;

/**
 * Spatial filters through the producer on countries.fgb, checked against JTS
 * over every feature (the oracle), in file order
 */
public class FlatgeobufSpatialFilterTest {

    private static final GeometryFactory GF = new GeometryFactory();
    // A fake response CRS whose transform moves every coordinate far away
    private static final int SHIFTED_SRID = 9999;

    private static ByteSource file;
    private static Flatgeobuf fgb;
    private static FlatgeobufFeatureType ft;
    private static HakunaPropertyGeometry geom;
    private static FlatgeobufFeatureProducer producer;
    private static List<String> ids;
    private static List<Geometry> geometries;

    @BeforeClass
    public static void setup() throws Exception {
        file = new PreadFile(FlatgeobufTestUtil.getTestFile("countries.fgb"));
        fgb = new Flatgeobuf(file);
        ft = new FlatgeobufFeatureType(fgb);
        ft.setName("countries");
        ft.setId(new HakunaPropertyString("id", "id", "id", false, true,
                HakunaPropertyWriters.getIdPropertyWriter(ft, "countries", "id", HakunaPropertyType.STRING)));
        geom = new HakunaPropertyGeometry("geometry", "geometry", "geometry", false,
                HakunaGeometryType.MULTIPOLYGON, new int[] { 4326 }, 4326, 2,
                HakunaPropertyWriters.getGeometryPropertyWriter("geometry", true));
        ft.setGeom(geom);
        ft.setProjectionTransformerFactory(new ProjectionTransformerFactory() {

            @Override
            public ProjectionTransformer getTransformer(int fromSRID, int toSRID) throws Exception {
                return toSRID == SHIFTED_SRID ? new Shift(fromSRID, toSRID) : NOPProjectionTransformer.INSTANCE;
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

        ids = new ArrayList<>();
        geometries = new ArrayList<>();
        FlatgeobufFeatureValueProvider provider = new FlatgeobufFeatureValueProvider(
                fgb.header.geometryType(), fgb.header.srid(), fgb.header.columns(), 4326, NOPProjectionTransformer.INSTANCE);
        int idColumn = 1 + indexOfId();
        try (ByteReader reader = file.open(); Arena arena = Arena.ofConfined()) {
            ByteWindow w = new ByteWindow(reader, arena, 4096, 4096);
            for (long off = fgb.featuresStart; off < fgb.fileSize;) {
                long pos = fgb.feature(w, off, 0L);
                MemorySegment seg = w.segment();
                provider.setFeature(seg, pos);
                ids.add(provider.getString(idColumn));
                geometries.add(provider.getStorageGeometry().toJTSGeometry());
                off += 4 + seg.get(FlatBuffers.INT, pos - 4);
            }
        }
    }

    @AfterClass
    public static void teardown() throws Exception {
        file.close();
    }

    @Test
    public void testWKB() throws Exception {
        // Every feature's WKB as JTS's WKB of its JTS geometry, see WKBTest
        FlatgeobufFeatureValueProvider provider = new FlatgeobufFeatureValueProvider(
                fgb.header.geometryType(), fgb.header.srid(), fgb.header.columns(), 4326, NOPProjectionTransformer.INSTANCE);
        int n = 0;
        try (ByteReader reader = file.open(); Arena arena = Arena.ofConfined()) {
            ByteWindow w = new ByteWindow(reader, arena, 4096, 4096);
            for (long off = fgb.featuresStart; off < fgb.fileSize;) {
                long pos = fgb.feature(w, off, 0L);
                MemorySegment seg = w.segment();
                provider.setFeature(seg, pos);
                HakunaGeometry g = provider.getStorageGeometry();
                byte[] expected = new WKBWriter(2, ByteOrderValues.LITTLE_ENDIAN).write(g.toJTSGeometry());
                assertEquals(expected.length, g.getWKBLength());
                assertArrayEquals(expected, g.toWKB());
                off += 4 + seg.get(FlatBuffers.INT, pos - 4);
                n++;
            }
        }
        assertEquals(179, n);
    }

    @Test
    public void testBboxDoesNotReturnFalsePositives() throws Exception {
        int falsePositives = 0;
        for (Envelope e : new Envelope[] {
                new Envelope(24, 26, 60, 62),
                new Envelope(-10, 40, 35, 70),
                new Envelope(10, 11, 55, 56),
                new Envelope(-5, 0, 60, 65),
                new Envelope(100, 110, -10, 0),
        }) {
            Geometry rect = rect(e);
            Result r = run(Filter.intersects(geom, rect));
            assertEquals(e.toString(), expected(rect, Geometry::intersects), r.ids);
            assertTrue(r.indexed);
            falsePositives += r.hits - r.ids.size();
        }
        // The index gave candidates whose geometry does not intersect, and they were dropped
        assertTrue(falsePositives > 0);
    }

    @Test
    public void testPolygonPredicatesUseIndex() throws Exception {
        Geometry europe = polygon("POLYGON ((-10 35, 40 35, 40 72, 5 72, -10 35))");
        Geometry nordic = polygon("POLYGON ((0 50, 35 50, 35 72, 0 72, 0 50))");
        Geometry insideFinland = polygon("POLYGON ((26 63, 27 63, 26.5 64, 26 63))");
        assertIndexed(Filter.intersects(geom, europe), expected(europe, Geometry::intersects));
        assertIndexed(Filter.within(geom, nordic), expected(nordic, (g, q) -> g.within(q)));
        assertIndexed(Filter.contains(geom, insideFinland), expected(insideFinland, (g, q) -> g.contains(q)));
        assertIndexed(Filter.overlaps(geom, europe), expected(europe, Geometry::overlaps));
        assertIndexed(Filter.touches(geom, europe), expected(europe, Geometry::touches));
        // The orientation matters: a country within the polygon, the polygon inside a country
        assertFalse(expected(nordic, (g, q) -> g.within(q)).isEmpty());
        assertEquals(List.of("FIN"), expected(insideFinland, (g, q) -> g.contains(q)));
    }

    @Test
    public void testSpatialInsideAndUsesIndex() throws Exception {
        Geometry europe = polygon("POLYGON ((-10 35, 40 35, 40 72, 5 72, -10 35))");
        List<Filter> and = new ArrayList<>();
        and.add(Filter.notEqualTo(ft.getId(), "FIN"));
        and.add(Filter.intersects(geom, europe));
        List<String> expected = new ArrayList<>(expected(europe, Geometry::intersects));
        expected.remove("FIN");
        assertIndexed(Filter.and(and), expected);
    }

    @Test
    public void testSeveralSpatialConjunctsIntersectEnvelopes() throws Exception {
        Geometry a = rect(new Envelope(0, 30, 50, 70));
        Geometry b = rect(new Envelope(20, 50, 40, 65));
        GetFeatureCollection c = collection();
        c.addFilter(Filter.intersects(geom, a));
        c.addFilter(Filter.intersects(geom, b));
        List<String> expected = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            if (geometries.get(i).intersects(a) && geometries.get(i).intersects(b)) {
                expected.add(ids.get(i));
            }
        }
        Result r = run(c, 0, LimitParam.UNLIMITED);
        assertTrue(r.indexed);
        assertEquals(expected, r.ids);
    }

    @Test
    public void testDisjointEnvelopesGiveEmptyResult() throws Exception {
        GetFeatureCollection c = collection();
        c.addFilter(Filter.intersects(geom, rect(new Envelope(0, 10, 0, 10))));
        c.addFilter(Filter.intersects(geom, rect(new Envelope(20, 30, 20, 30))));
        GetFeatureRequest request = request(0, 10);
        try (FeatureStream stream = producer.getFeatures(request, c)) {
            assertTrue(stream instanceof EmptyFeatureStream);
        }
        assertEquals(0, producer.getNumberMatched(request, c));
    }

    @Test
    public void testDisjointAndOrHaveNoIndexPath() throws Exception {
        Geometry nordic = polygon("POLYGON ((0 50, 35 50, 35 72, 0 72, 0 50))");
        Result r = run(Filter.disjoint(geom, nordic));
        assertFalse(r.indexed);
        assertEquals(expected(nordic, Geometry::disjoint), r.ids);

        Geometry a = rect(new Envelope(24, 26, 60, 62));
        Geometry b = rect(new Envelope(100, 110, -10, 0));
        r = run(Filter.or(Filter.intersects(geom, a), Filter.intersects(geom, b)));
        assertFalse(r.indexed);
        List<String> expected = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            if (geometries.get(i).intersects(a) || geometries.get(i).intersects(b)) {
                expected.add(ids.get(i));
            }
        }
        assertEquals(expected, r.ids);
    }

    @Test
    public void testIntersectsIndexComparesEnvelopes() throws Exception {
        // The polygon's envelope reaches countries the polygon itself does not
        Geometry triangle = polygon("POLYGON ((-10 35, 40 35, -10 70, -10 35))");
        List<String> expected = expected(triangle, (g, q) -> g.getEnvelopeInternal().intersects(q.getEnvelopeInternal()));
        assertTrue(expected.size() > expected(triangle, Geometry::intersects).size());
        Result r = run(Filter.intersectsIndex(geom, triangle));
        assertTrue(r.indexed);
        assertEquals(expected, r.ids);

        // A query covering the whole file skips the index, the residual runs on every feature
        Geometry all = rect(new Envelope(-180, 180, -90, 90));
        r = run(Filter.intersectsIndex(geom, all));
        assertFalse(r.indexed);
        assertEquals(ids, r.ids);
        // Under OR only a residual, on the sequential path
        GetFeatureCollection c = collection();
        c.addFilter(Filter.or(Filter.intersectsIndex(geom, triangle), Filter.intersectsIndex(geom, rect(new Envelope(-25, -20, -50, -45)))));
        r = run(c, 0, LimitParam.UNLIMITED);
        assertFalse(r.indexed);
        assertEquals(expected, r.ids);
    }

    @Test
    public void testEmptyResult() throws Exception {
        Result r = run(Filter.intersects(geom, rect(new Envelope(-25, -20, -50, -45))));
        assertTrue(r.indexed);
        assertEquals(List.of(), r.ids);
    }

    @Test
    public void testResidualIsTestedInStorageCRS() throws Exception {
        Geometry rect = rect(new Envelope(-10, 40, 35, 70));
        GetFeatureCollection c = collection();
        c.addFilter(Filter.intersects(geom, rect));
        GetFeatureRequest request = request(0, LimitParam.UNLIMITED);
        request.setSRID(SHIFTED_SRID);
        assertEquals(expected(rect, Geometry::intersects), ids(producer.getFeatures(request, c)));
        // Also on the sequential path
        c = collection();
        c.addFilter(Filter.disjoint(geom, rect));
        request = request(0, LimitParam.UNLIMITED);
        request.setSRID(SHIFTED_SRID);
        assertEquals(expected(rect, Geometry::disjoint), ids(producer.getFeatures(request, c)));
    }

    @Test
    public void testNumberMatchedEqualsReturned() throws Exception {
        Geometry europe = polygon("POLYGON ((-10 35, 40 35, 40 72, 5 72, -10 35))");
        for (Filter f : new Filter[] {
                Filter.intersects(geom, rect(new Envelope(-10, 40, 35, 70))),
                Filter.intersects(geom, rect(new Envelope(-170, 170, -80, 80))),
                Filter.intersects(geom, europe),
                Filter.disjoint(geom, europe),
                Filter.equalTo(ft.getId(), "FIN"),
        }) {
            GetFeatureCollection c = collection();
            c.addFilter(f);
            int matched = producer.getNumberMatched(request(0, LimitParam.UNLIMITED), c);
            c = collection();
            c.addFilter(f);
            assertEquals(f.getOp().toString(), run(c, 0, LimitParam.UNLIMITED).ids.size(), matched);
        }
    }

    @Test
    public void testOffsetAndLimit() throws Exception {
        Geometry large = rect(new Envelope(-170, 170, -80, 80));
        Geometry europe = polygon("POLYGON ((-10 35, 40 35, 40 72, 5 72, -10 35))");
        for (Geometry q : new Geometry[] { large, europe }) {
            List<String> all = expected(q, Geometry::intersects);
            for (int offset : new int[] { 0, 1, 5, 20, 100, all.size() - 1, all.size(), all.size() + 5 }) {
                for (int limit : new int[] { 1, 3, 10, 1000 }) {
                    GetFeatureCollection c = collection();
                    c.addFilter(Filter.intersects(geom, q));
                    List<String> expected = all.subList(Math.min(offset, all.size()), Math.min(offset + limit, all.size()));
                    assertEquals(offset + " " + limit, expected, run(c, offset, limit).ids);
                }
            }
        }
    }

    private static void assertIndexed(Filter f, List<String> expected) throws Exception {
        Result r = run(f);
        assertEquals(f.getOp().toString(), expected, r.ids);
        assertTrue(r.indexed);
        assertTrue(r.hits < ids.size());
    }

    private static List<String> expected(Geometry q, BiPredicate<Geometry, Geometry> p) {
        List<String> expected = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            if (p.test(geometries.get(i), q)) {
                expected.add(ids.get(i));
            }
        }
        return expected;
    }

    private static Result run(Filter f) throws Exception {
        GetFeatureCollection c = collection();
        c.addFilter(f);
        return run(c, 0, LimitParam.UNLIMITED);
    }

    private static Result run(GetFeatureCollection c, int offset, int limit) throws Exception {
        try (FeatureStream stream = producer.getFeatures(request(offset, limit), c)) {
            List<String> result = new ArrayList<>();
            // Like the writer: limit + 1, the last one only decides the next link
            while ((limit == LimitParam.UNLIMITED || result.size() <= limit) && stream.hasNext()) {
                result.add(stream.next().getString(0));
            }
            if (limit != LimitParam.UNLIMITED && result.size() > limit) {
                result.remove(limit);
            }
            boolean indexed = stream instanceof FlatgeobufIndexedFeatureStream;
            long hits = indexed ? ((FlatgeobufIndexedFeatureStream) stream).hits : -1;
            return new Result(result, indexed, hits);
        }
    }

    private static List<String> ids(FeatureStream stream) throws Exception {
        try (stream) {
            List<String> result = new ArrayList<>();
            while (stream.hasNext()) {
                result.add(stream.next().getString(0));
            }
            return result;
        }
    }

    private static GetFeatureCollection collection() {
        GetFeatureCollection c = new GetFeatureCollection(ft);
        c.setProperties(new ArrayList<>(Arrays.asList(ft.getId())));
        return c;
    }

    private static GetFeatureRequest request(int offset, int limit) {
        GetFeatureRequest request = new GetFeatureRequest();
        request.setSRID(4326);
        request.setOffset(offset);
        request.setLimit(limit);
        return request;
    }

    private static Geometry rect(Envelope e) {
        Geometry g = GF.toGeometry(e);
        g.setSRID(4326);
        return g;
    }

    private static Geometry polygon(String wkt) throws Exception {
        Geometry g = new WKTReader().read(wkt);
        g.setSRID(4326);
        return g;
    }

    private static int indexOfId() {
        List<FlatgeobufColumn> columns = fgb.header.columns();
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).name().equals("id")) {
                return i;
            }
        }
        throw new IllegalStateException();
    }

    private record Result(List<String> ids, boolean indexed, long hits) {}

    private static class Shift implements ProjectionTransformer {

        private final int from;
        private final int to;

        Shift(int from, int to) {
            this.from = from;
            this.to = to;
        }

        @Override
        public int getDimension() {
            return 2;
        }

        @Override
        public void transformInPlace(double[] coords, int off, int n) {
            for (int i = 0; i < n; i++) {
                coords[off + 2 * i] += 1000;
            }
        }

        @Override
        public int getFromSRID() {
            return from;
        }

        @Override
        public int getToSRID() {
            return to;
        }

    }

}
