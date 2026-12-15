package fi.nls.hakunapi.source.flatgeobuf;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.Test;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.geom.HakunaGeometryDimension;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.projection.NOPProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformerFactory;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.flatgeobuf.OutputFormatFactoryFlatgeobuf;

/**
 * The indexed output of hakunapi-flatgeobuf read back through this source:
 * countries.fgb (written by GDAL) is read and written, the result read and
 * written again, and the two writes must be the same bytes. Bbox queries,
 * which go through the index, must find the same features in the original and
 * in the written file.
 */
public class FlatgeobufRoundTripTest {

    private static final SRIDCode SRID = new SRIDCode(4326, true, false, HakunaGeometryDimension.XY);
    private static final GeometryFactory GF = new GeometryFactory();

    @Test
    public void testRoundTrip() throws Exception {
        Path dir = Files.createTempDirectory("fgb");
        Path written = dir.resolve("countries-written.fgb");
        FlatgeobufSource source = new FlatgeobufSource();
        try {
            OutputFormat format = new OutputFormatFactoryFlatgeobuf().create(Map.of("type", "fgb", "dir", dir.toString()));
            SimpleFeatureType original = parse(source, FlatgeobufTestUtil.getTestFile("countries.fgb").toString());
            byte[] first = write(format, original);
            Files.write(written, first);

            SimpleFeatureType reread = parse(source, written.toString());
            assertEquals(179L, ((FlatgeobufFeatureType) reread).fgb.header.featuresCount());
            assertEquals(16, ((FlatgeobufFeatureType) reread).fgb.header.indexNodeSize());
            // GDAL's extent of the geometries
            assertEquals(((FlatgeobufFeatureType) original).fgb.header.envelope(), ((FlatgeobufFeatureType) reread).fgb.header.envelope());
            byte[] second = write(format, reread);
            assertArrayEquals(first, second);

            Envelope[] queries = {
                    new Envelope(20, 32, 59, 71),
                    new Envelope(-10, 40, 35, 72),
                    new Envelope(-180, 180, -90, 90),
                    new Envelope(100, 101, 0, 1),
                    new Envelope(170, 180, -50, -30),
            };
            for (Envelope e : queries) {
                List<String> expected = ids(original, e);
                List<String> actual = ids(reread, e);
                assertTrue(!expected.isEmpty() || e.getMinX() == 170);
                Collections.sort(expected);
                Collections.sort(actual);
                assertEquals(expected, actual);
            }
        } finally {
            source.close();
            Files.deleteIfExists(written);
            Files.delete(dir);
        }
    }

    private static byte[] write(OutputFormat format, SimpleFeatureType ft) throws Exception {
        GetFeatureCollection c = new GetFeatureCollection(ft);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (FeatureStream features = ft.getFeatureProducer().getFeatures(request(), c);
                FeatureCollectionWriter w = format.getFeatureCollectionWriter()) {
            w.init(baos, SRID);
            w.startFeatureCollection(ft, ft.getName());
            while (features.hasNext()) {
                ValueProvider vp = features.next();
                for (int i = 0; i < c.getProperties().size(); i++) {
                    c.getProperties().get(i).write(vp, i, w);
                }
                w.endFeature();
            }
            w.endFeatureCollection();
        }
        return baos.toByteArray();
    }

    private static List<String> ids(SimpleFeatureType ft, Envelope e) throws Exception {
        GetFeatureCollection c = new GetFeatureCollection(ft);
        c.setProperties(new ArrayList<>(List.of(ft.getId())));
        Geometry rect = GF.toGeometry(e);
        rect.setSRID(4326);
        c.addFilter(Filter.intersects(ft.getGeom(), rect));
        List<String> ids = new ArrayList<>();
        try (FeatureStream features = ft.getFeatureProducer().getFeatures(request(), c)) {
            // A query covering every feature is a scan
            assertEquals(!e.covers(((FlatgeobufFeatureType) ft).fgb.header.envelope()), features instanceof FlatgeobufIndexedFeatureStream);
            while (features.hasNext()) {
                ids.add(features.next().getString(0));
            }
        }
        return ids;
    }

    private static GetFeatureRequest request() {
        GetFeatureRequest request = new GetFeatureRequest();
        request.setSRID(4326);
        request.setLimit(LimitParam.UNLIMITED);
        return request;
    }

    private static SimpleFeatureType parse(FlatgeobufSource source, String db) throws Exception {
        Properties props = new Properties();
        props.setProperty("collections.countries.db", db);
        props.setProperty("collections.countries.id.mapping", "id");
        Path cfgPath = FlatgeobufTestUtil.getTestFile("countries.fgb").resolveSibling("service.properties");
        SimpleFeatureType ft = source.parse(new HakunaConfigParser(props), cfgPath, "countries", new int[] { 4326 });
        ft.setName("countries");
        ft.setStaticFilters(Collections.emptyList());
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
        return ft;
    }

}
