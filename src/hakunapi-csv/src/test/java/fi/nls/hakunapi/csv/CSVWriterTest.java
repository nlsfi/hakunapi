package fi.nls.hakunapi.csv;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;

import org.junit.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.CoordinateXYZM;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.io.WKTReader;

import fi.nls.hakunapi.core.FloatingPointFormatter;
import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;
import fi.nls.hakunapi.core.util.DToA;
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

    @Test
    public void testWidestValuesAcrossManyFlushes() throws Exception {
        // 15 decimals, zeros padded (minDecimals 15, above the default 0), on negative
        // values of 2^60..2^61: the widest a double below 2^63 gets (36 bytes), so a
        // 4D coordinate is 148 bytes. Mixed with shorter ones so they land at every
        // offset relative to the flush point
        FloatingPointFormatter f = new DefaultFloatingPointFormatter(0, 5, 15, 15, 15, 15);
        GeometryFactory gf = new GeometryFactory();
        Random r = new Random(1);
        StringBuilder expected = new StringBuilder("id,geom,d,s\n");
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (CSVWriter csv = new CSVWriter(baos, f)) {
            csv.init(new String[] { "id", "geom", "d", "s" });
            for (int i = 0; i < 20_000; i++) {
                double[] v = new double[5];
                for (int k = 0; k < v.length; k++) {
                    v[k] = r.nextInt(4) == 0 ? r.nextDouble() : -Math.scalb(1 + r.nextDouble(), 60);
                }
                String s = "x".repeat(r.nextInt(300));

                csv.writeNumber((long) i);
                csv.writeGeometry(new HakunaGeometryJTS(gf.createPoint(new CoordinateXYZM(v[0], v[1], v[2], v[3]))));
                csv.writeNumber(v[4]);
                csv.writeString(s);

                expected.append(i).append(",\"POINT ZM(")
                        .append(format(v[0])).append(' ')
                        .append(format(v[1])).append(' ')
                        .append(format(v[2])).append(' ')
                        .append(format(v[3])).append(")\",")
                        .append(format(v[4])).append(",\"")
                        .append(s).append("\"\n");
            }
        }
        assertEquals(expected.toString(), baos.toString(StandardCharsets.UTF_8));
    }

    private static String format(double v) {
        byte[] b = new byte[64];
        return new String(b, 0, DToA.dtoa(v, b, 0, 15, 15), StandardCharsets.US_ASCII);
    }

}
