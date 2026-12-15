package fi.nls.hakunapi.csv;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import org.junit.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.io.WKTReader;

import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;
import fi.nls.hakunapi.core.util.DefaultFloatingPointFormatter;

public class CSVWriterTest {

    @Test
    public void testWKTSeparatesCoordinatesInEveryDimension() throws Exception {
        GeometryFactory gf = new GeometryFactory();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (CSVWriter csv = new CSVWriter(baos, DefaultFloatingPointFormatter.DEFAULT_METERS)) {
            csv.init(new String[] { "geom" });
            csv.writeGeometry(new HakunaGeometryJTS(gf.createLineString(new Coordinate[] {
                    new Coordinate(1.5, 2, 3),
                    new Coordinate(4, 5.25, 6)
            })));
        }
        assertEquals("geom\n\"LINESTRING Z(1.5 2 3,4 5.25 6)\"\n", baos.toString(StandardCharsets.UTF_8));
    }

    @Test
    public void testWKTRingsAndLongStrings() throws Exception {
        // A point first, so that a writer reused for the next geometry must not carry its state over
        String[] wkt = {
                "POINT (1 2)",
                "POLYGON ((0 0, 10 0, 10 10, 0 0), (1 1, 2 1, 2 2, 1 1))",
                "POLYGON Z ((0 0 1, 10 0 1, 10 10 1, 0 0 1), (1 1 2, 2 1 2, 2 2 2, 1 1 2), (3 3 3, 4 3 3, 4 4 3, 3 3 3))",
                "MULTILINESTRING ((1 2, 3 4), (5 6, 7 8))",
                "MULTIPOLYGON (((0 0, 10 0, 10 10, 0 0), (1 1, 2 1, 2 2, 1 1)), ((20 20, 30 20, 30 30, 20 20)))",
        };
        String expected = "g\n"
                + "'POINT(1 2)'\n"
                + "'POLYGON((0 0,10 0,10 10,0 0),(1 1,2 1,2 2,1 1))'\n"
                + "'POLYGON Z((0 0 1,10 0 1,10 10 1,0 0 1),(1 1 2,2 1 2,2 2 2,1 1 2),(3 3 3,4 3 3,4 4 3,3 3 3))'\n"
                + "'MULTILINESTRING((1 2,3 4),(5 6,7 8))'\n"
                + "'MULTIPOLYGON(((0 0,10 0,10 10,0 0),(1 1,2 1,2 2,1 1)),((20 20,30 20,30 30,20 20)))'\n";
        expected = expected.replace('\'', '"');

        WKTReader r = new WKTReader();
        r.setIsOldJtsCoordinateSyntaxAllowed(false);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (CSVWriter csv = new CSVWriter(baos, DefaultFloatingPointFormatter.DEFAULT_METERS)) {
            csv.init(new String[] { "g" });
            for (String s : wkt) {
                csv.writeGeometry(new HakunaGeometryJTS(r.read(s)));
            }
        }
        assertEquals(expected, baos.toString(StandardCharsets.UTF_8));

        // Longer than the buffer, with quotes and 1-4 byte characters. Each pad shifts the pattern so that the
        // first chunk boundary falls after each kind of character in turn, one of them inside a surrogate pair
        for (int pad = 0; pad < 5; pad++) {
            String longString = "x".repeat(pad) + "aé\"😀".repeat(3_000);
            baos = new ByteArrayOutputStream();
            try (CSVWriter csv = new CSVWriter(baos, DefaultFloatingPointFormatter.DEFAULT_METERS)) {
                csv.init(new String[] { "s", "n" });
                csv.writeString(longString);
                csv.writeNumber(7);
            }
            assertEquals("s,n\n\"" + longString.replace("\"", "\"\"") + "\",7\n", baos.toString(StandardCharsets.UTF_8));
        }
    }

}
