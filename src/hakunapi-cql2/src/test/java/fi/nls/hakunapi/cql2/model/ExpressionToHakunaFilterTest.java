package fi.nls.hakunapi.cql2.model;

import static org.junit.Assert.assertEquals;

import java.util.Collections;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;

import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.PaginationStrategyOffset;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.projection.NOPProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformerFactory;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.cql2.text.CQL2Text;

public class ExpressionToHakunaFilterTest {

    private SimpleFeatureType ft;

    @Before
    public void init() {
        ft = new SimpleFeatureType() {

            @Override
            public FeatureProducer getFeatureProducer() {
                return null;
            }
        };
        ft.setName("myCollection");
        ft.setProperties(Collections.emptyList());
        ft.setStaticFilters(Collections.emptyList());
        HakunaPropertyGeometry geom = new HakunaPropertyGeometry("geometry", "table", null, false, null, new int[0], 84, 2, (__, ___, ____) -> {});
        ft.setGeom(geom);
        ft.setQueryableProperties(List.<HakunaProperty>of(geom));
        ft.setPaginationStrategy(PaginationStrategyOffset.INSTANCE);
        // CRS84 and EPSG:4326 are the same datum, internally both are XY
        ft.setProjectionTransformerFactory(new ProjectionTransformerFactory() {

            @Override
            public ProjectionTransformer getTransformer(int fromSRID, int toSRID) {
                return NOPProjectionTransformer.INSTANCE;
            }

            @Override
            public ProjectionTransformer toCRS84(int fromSRID) {
                return NOPProjectionTransformer.INSTANCE;
            }

            @Override
            public ProjectionTransformer fromCRS84(int toSRID) {
                return NOPProjectionTransformer.INSTANCE;
            }

            @Override
            public String getWKT(int srid) {
                return null;
            }
        });
    }

    @Test
    public void testLatLonFilterCrsIsSwappedToXY() throws Exception {
        assertCoordinates("S_INTERSECTS(geometry,POINT(36.07 32.65))", SRIDCode.CRS84, 36.07, 32.65);
        assertCoordinates("S_INTERSECTS(geometry,POINT(32.65 36.07))", SRIDCode.WGS84, 36.07, 32.65);

        assertCoordinates("S_INTERSECTS(geometry,POLYGON((36 32,37 32,37 33,36 33,36 32)))", SRIDCode.CRS84,
                36, 32, 37, 32, 37, 33, 36, 33, 36, 32);
        assertCoordinates("S_INTERSECTS(geometry,POLYGON((32 36,32 37,33 37,33 36,32 36)))", SRIDCode.WGS84,
                36, 32, 37, 32, 37, 33, 36, 33, 36, 32);

        assertCoordinates("S_INTERSECTS(geometry,BBOX(36,32,37,33))", SRIDCode.CRS84,
                36, 32, 37, 32, 37, 33, 36, 33, 36, 32);
        assertCoordinates("S_INTERSECTS(geometry,BBOX(32,36,33,37))", SRIDCode.WGS84,
                36, 32, 36, 33, 37, 33, 37, 32, 36, 32);
    }

    @Test
    public void testLatLonAntimeridianBbox() throws Exception {
        // lat,lon order: south, west, north, east with west > east
        Geometry geom = parse("S_INTERSECTS(geometry,BBOX(-55.95,160.6,-25.89,-170))", SRIDCode.WGS84);
        assertEquals("MultiPolygon", geom.getGeometryType());
        assertEquals(2, geom.getNumGeometries());
        assertEquals(160.6, geom.getGeometryN(0).getEnvelopeInternal().getMinX(), 0.0);
        assertEquals(180, geom.getGeometryN(0).getEnvelopeInternal().getMaxX(), 0.0);
        assertEquals(-180, geom.getGeometryN(1).getEnvelopeInternal().getMinX(), 0.0);
        assertEquals(-170, geom.getGeometryN(1).getEnvelopeInternal().getMaxX(), 0.0);
        assertEquals(-55.95, geom.getEnvelopeInternal().getMinY(), 0.0);
        assertEquals(-25.89, geom.getEnvelopeInternal().getMaxY(), 0.0);
    }

    private Geometry parse(String filter, SRIDCode filterSrid) {
        Filter f = CQL2Text.INSTANCE.parse(ft, filter, filterSrid);
        return (Geometry) f.getValue();
    }

    private void assertCoordinates(String filter, SRIDCode filterSrid, double... xy) {
        Coordinate[] coords = parse(filter, filterSrid).getCoordinates();
        assertEquals(xy.length / 2, coords.length);
        for (int i = 0; i < coords.length; i++) {
            assertEquals(xy[i * 2], coords[i].getX(), 0.0);
            assertEquals(xy[i * 2 + 1], coords[i].getY(), 0.0);
        }
    }

}
