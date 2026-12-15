package fi.nls.hakunapi.geojson.hakuna;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Random;

import org.junit.Test;

import fi.nls.hakunapi.core.FloatingPointFormatter;
import fi.nls.hakunapi.core.util.DefaultFloatingPointFormatter;

public class HakunaJsonWriterTest {

    @Test
    public void testWriteString() throws IOException {
        String kosme = "κόσμε";
        assertArrayEquals(kosme.getBytes(StandardCharsets.UTF_8), writeString(kosme));

        String foo = "äöäÄÖÅ";
        assertArrayEquals(foo.getBytes(StandardCharsets.UTF_8), writeString(foo));

        String bar = "©®";
        assertArrayEquals(bar.getBytes(StandardCharsets.UTF_8), writeString(bar));

        String baz = "🤦🏼‍♂️";
        assertArrayEquals(baz.getBytes(StandardCharsets.UTF_8), writeString(baz));
    }

    private byte[] writeString(String s) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(64);
        try (HakunaJsonWriter json = new HakunaJsonWriter(baos, null)) {
            json.writeUTF8(s);
        }
        return baos.toByteArray();
    }

    @Test
    public void testWriteStringShortAndLong() throws IOException {
        String mixed = "plain \"quoted\" back\\slash\nnewline\ttab äöå κόσμε 🤦🏼‍♂️ ";
        String escaped = "plain \\\"quoted\\\" back\\\\slash\\nnewline\\ttab äöå κόσμε 🤦🏼‍♂️ ";
        // One chunk, several chunks, and longer than the 64 kB buffer
        for (int repeat : new int[] { 1, 10, 400, 1000 }) {
            String s = mixed.repeat(repeat);
            assertEquals(quoted(escaped.repeat(repeat)), writeValue(json -> json.writeString(s)));
        }
        // A pair where a chunk would end is kept together
        String pair = "a".repeat(8191) + "🤦b";
        assertEquals(quoted(pair), writeValue(json -> json.writeString(pair)));
    }

    @Test
    public void testWriteStringEscapesControlCharacters() throws IOException {
        // RFC 8259 7: every char below 0x20 escaped, short forms where JSON has them
        StringBuilder s = new StringBuilder();
        StringBuilder expected = new StringBuilder();
        for (char c = 0; c < 0x20; c++) {
            s.append(c);
            switch (c) {
            case '\b': expected.append("\\b"); break;
            case '\t': expected.append("\\t"); break;
            case '\n': expected.append("\\n"); break;
            case '\f': expected.append("\\f"); break;
            case '\r': expected.append("\\r"); break;
            default: expected.append(String.format("\\u%04X", (int) c)); break;
            }
        }
        String value = s.toString();
        assertEquals(quoted(expected.toString()), writeValue(json -> json.writeString(value)));

        // Worst case for the space reserved per chunk: every char 6 bytes, several chunks
        String controls = "\u0001".repeat(20000);
        assertEquals(quoted("\\u0001".repeat(20000)), writeValue(json -> json.writeString(controls)));
    }

    @Test
    public void testWriteLocalDateMatchesToString() throws IOException {
        long min = LocalDate.MIN.toEpochDay();
        long max = LocalDate.MAX.toEpochDay();
        Random random = new Random(42);
        for (int i = 0; i < 1000; i++) {
            LocalDate date = LocalDate.ofEpochDay(random.nextLong(min, max));
            assertEquals(quoted(date.toString()), writeValue(json -> json.writeLocalDate(date)));
        }
    }

    @Test
    public void testWriteInstantMatchesToString() throws IOException {
        Instant[] instants = {
                Instant.EPOCH,
                Instant.parse("2026-09-02T12:00:00Z"),
                // Instant#toString elides seconds on a whole minute, so this one
                // renders as "2026-09-02T12:00Z" - the elision must be preserved
                Instant.parse("2026-09-02T12:00:00Z").truncatedTo(ChronoUnit.MINUTES),
                Instant.parse("2026-09-02T12:00:00.123Z"),
                Instant.parse("2026-09-02T12:00:00.123456789Z"),
                Instant.parse("1969-12-31T23:59:59Z"),
                Instant.MIN,
                Instant.MAX
        };
        for (Instant instant : instants) {
            assertEquals(quoted(instant.toString()), writeValue(json -> json.writeInstant(instant)));
        }
        // The widest rendering there is, so the reused StringBuilder never grows
        assertEquals(37, Instant.MAX.toString().length());
    }

    @Test
    public void testWriteDatesInsideArrayAddCommas() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(64);
        try (HakunaJsonWriter json = new HakunaJsonWriter(baos, null)) {
            json.writeStartArray();
            json.writeLocalDate(LocalDate.of(1987, 12, 31));
            json.writeLocalDate(LocalDate.of(1988, 1, 1));
            json.writeInstant(Instant.parse("2026-09-02T12:00:00Z"));
            json.writeEndArray();
        }
        assertEquals("[\"1987-12-31\",\"1988-01-01\",\"2026-09-02T12:00:00Z\"]",
                baos.toString(StandardCharsets.UTF_8));
    }

    @Test
    public void testWriteDatesFlushWhenBufferIsNearlyFull() throws IOException {
        // The value must not straddle the buffer boundary: 46 bytes per round,
        // so 3000 rounds cross the 64 kB write buffer twice
        ByteArrayOutputStream baos = new ByteArrayOutputStream(1 << 18);
        LocalDate date = LocalDate.of(1987, 12, 31);
        Instant instant = Instant.parse("2026-09-02T12:00:00.123456789Z");
        StringBuilder expected = new StringBuilder("[");
        try (HakunaJsonWriter json = new HakunaJsonWriter(baos, null)) {
            json.writeStartArray();
            for (int i = 0; i < 3000; i++) {
                json.writeLocalDate(date);
                json.writeInstant(instant);
                if (i > 0) {
                    expected.append(',');
                }
                expected.append('"').append(date).append("\",\"").append(instant).append('"');
            }
            json.writeEndArray();
        }
        assertEquals(expected.append(']').toString(), baos.toString(StandardCharsets.UTF_8));
    }

    @Test
    public void testWriteCoordinateUsesTheGivenFormatter() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(64);
        try (HakunaJsonWriter json = new HakunaJsonWriter(baos, DefaultFloatingPointFormatter.DEFAULT_METERS)) {
            json.writeStartArray();
            json.writeCoordinate(24.1234567, 60.1234567, 1.1234567, 2.1234567, DefaultFloatingPointFormatter.DEFAULT_DEGREES);
            json.writeCoordinate(24.1234567, 60.1234567, 1.1234567, DefaultFloatingPointFormatter.DEFAULT_DEGREES);
            json.writeCoordinate(24.1234567, 60.1234567, 1.1234567, 2.1234567);
            json.writeEndArray();
        }
        assertEquals("[[24.1234567,60.1234567,1.1234567,2.1234567],[24.1234567,60.1234567,1.1234567],[24.123,60.123,1.123,2.123]]",
                baos.toString(StandardCharsets.UTF_8));
    }

    @Test
    public void testWriteCoordinatesAcrossFlushes() throws IOException {
        // Ordinates store whole 8-byte words past their end, so the coordinate
        // closest to the buffer end must still fit and nothing may straddle it
        FloatingPointFormatter[] formatters = {
                DefaultFloatingPointFormatter.DEFAULT_METERS,
                DefaultFloatingPointFormatter.DEFAULT_DEGREES,
                new DefaultFloatingPointFormatter(0, 5, 0, 8, 0, 8)
        };
        Random random = new Random(7);
        for (FloatingPointFormatter f : formatters) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream(1 << 20);
            StringBuilder expected = new StringBuilder("[");
            byte[] tmp = new byte[64];
            try (HakunaJsonWriter json = new HakunaJsonWriter(baos, f)) {
                json.writeStartArray();
                for (int i = 0; i < 20_000; i++) {
                    double x = random.nextDouble(-35_000_000, 35_000_000);
                    double y = random.nextDouble(-180, 180);
                    double z = random.nextDouble(-1000, 1000);
                    double m = random.nextInt(1000);
                    json.writeCoordinate(x, y, z, m);
                    if (i > 0) {
                        expected.append(',');
                    }
                    expected.append('[')
                            .append(new String(tmp, 0, f.writeOrdinate(x, tmp, 0), StandardCharsets.US_ASCII)).append(',')
                            .append(new String(tmp, 0, f.writeOrdinate(y, tmp, 0), StandardCharsets.US_ASCII)).append(',')
                            .append(new String(tmp, 0, f.writeOrdinate(z, tmp, 0), StandardCharsets.US_ASCII)).append(',')
                            .append(new String(tmp, 0, f.writeOrdinate(m, tmp, 0), StandardCharsets.US_ASCII)).append(']');
                }
                json.writeEndArray();
            }
            assertEquals(expected.append(']').toString(), baos.toString(StandardCharsets.UTF_8));
        }
    }

    private String quoted(String s) {
        return '"' + s + '"';
    }

    @Test
    public void testWritersOpenAtOnceOnOneThreadDoNotShareBuffer() throws IOException {
        ByteArrayOutputStream outA = new ByteArrayOutputStream();
        ByteArrayOutputStream outB = new ByteArrayOutputStream();
        try (HakunaJsonWriter a = new HakunaJsonWriter(outA, null);
                HakunaJsonWriter b = new HakunaJsonWriter(outB, null)) {
            a.writeStartArray();
            b.writeStartArray();
            a.writeNumber(1);
            b.writeNumber(2);
            a.writeEndArray();
            b.writeEndArray();
        }
        assertEquals("[1]", outA.toString(StandardCharsets.UTF_8));
        assertEquals("[2]", outB.toString(StandardCharsets.UTF_8));
    }

    @Test
    public void testReusedBufferDoesNotCarryPreviousOutput() throws IOException {
        String longer = "x".repeat(1000);
        assertEquals(quoted(longer), writeValue(json -> json.writeString(longer)));
        assertEquals(quoted("y"), writeValue(json -> json.writeString("y")));
    }

    private String writeValue(ValueWriter w) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(64);
        try (HakunaJsonWriter json = new HakunaJsonWriter(baos, null)) {
            json.writeStartArray();
            w.write(json);
            json.writeEndArray();
        }
        String s = baos.toString(StandardCharsets.UTF_8);
        return s.substring(1, s.length() - 1);
    }

    private interface ValueWriter {
        void write(HakunaJsonWriter json) throws IOException;
    }

}
