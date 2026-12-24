package fi.nls.hakunapi.geojson.hakuna;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import org.junit.Test;
import org.locationtech.jts.io.WKBWriter;
import org.locationtech.jts.io.WKTReader;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.geom.HakunaGeometryEWKB;

public class GeometryBboxTest {

    /** From WKB, as the databases give them */
    @Test
    public void testBboxOfWKB() throws Exception {
        assertEquals("'bbox':[1,2,3,4],", bbox("LINESTRING (1 4, 3 2)"));
        assertEquals("'bbox':[1,2,1,2],", bbox("POINT (1 2)"));
        assertEquals("", bbox("POINT EMPTY"));
        assertEquals("", bbox("POLYGON EMPTY"));
        assertEquals("'bbox':[0,0,1,1],", bbox("MULTIPOLYGON (EMPTY, ((0 0, 1 0, 1 1, 0 0)))"));
    }

    private static String bbox(String wkt) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (FeatureCollectionWriter writer = OutputFormatGeoJSON.INSTANCE.getFeatureCollectionWriter()) {
            writer.init(baos, SRIDCode.CRS84);
            writer.startFeatureCollection(null, null);
            writer.startFeature(1);
            writer.writeGeometryBbox("geom", new HakunaGeometryEWKB(new WKBWriter().write(new WKTReader().read(wkt))));
            writer.endFeature();
            writer.endFeatureCollection();
            writer.end(false, null, 1);
        }
        String json = baos.toString(StandardCharsets.UTF_8).replace('"', '\'');
        String start = "{'type':'FeatureCollection','features':[{'type':'Feature','id':1,";
        String end = "'properties':{},'geometry':null}],'numberReturned':1}";
        assertEquals(start, json.substring(0, start.length()));
        assertEquals(end, json.substring(json.length() - end.length()));
        return json.substring(start.length(), json.length() - end.length());
    }

}
