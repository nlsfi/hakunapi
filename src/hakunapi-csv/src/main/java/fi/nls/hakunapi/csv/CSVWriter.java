package fi.nls.hakunapi.csv;

import java.io.Flushable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;

import tools.jackson.core.io.NumberOutput;

import fi.nls.hakunapi.core.FloatingPointFormatter;
import fi.nls.hakunapi.core.GeometryWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometry;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;

public class CSVWriter implements AutoCloseable, Flushable {

    private static final int BUF_LEN = 65536;

    // Every value except a string fits in SLACK bytes with what follows it, so
    // those write paths check pos against FLUSH_AT once instead of each
    // computing its own worst case. The widest is a 4D coordinate of doubles below
    // 2^63 in magnitude (DToA's limit) with 15 decimals, zeros padded (minDecimals 15):
    // sign + 19 digits + '.' + 15 = 36 each, so ',' + 4 x 36 + 3 separators = 148
    private static final int SLACK = 152;
    private static final int FLUSH_AT = BUF_LEN - SLACK;

    // A char is at most 3 bytes as UTF-8 (a '"' is 2, a surrogate pair 4 for 2 chars)
    private static final int MAX_CHAR_BYTES = 3;
    // Chars per chunk at MAX_CHAR_BYTES each, with the closing quote and separator still below BUF_LEN
    private static final int STRING_CHUNK = (BUF_LEN - 3) / MAX_CHAR_BYTES;

    private static final byte[] FALSE = "FALSE".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] TRUE = "TRUE".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] NULL = "NULL".getBytes(StandardCharsets.US_ASCII);

    private static final byte QUOTE = '"';
    private static final byte COMMA = ',';
    private static final byte LF = '\n';
    private static final byte SPACE = ' ';

    private static final byte[] POINT = "POINT".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] LINESTRING = "LINESTRING".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] POLYGON = "POLYGON".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] MULTIPOINT = "MULTIPOINT".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] MULTILINESTRING = "MULTILINESTRING".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] MULTIPOLYGON = "MULTIPOLYGON".getBytes(StandardCharsets.US_ASCII);

    private static final byte[] Z = " Z".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] ZM = " ZM".getBytes(StandardCharsets.US_ASCII);

    private static final byte L_PAREN = '(';
    private static final byte R_PAREN = ')';

    private final OutputStream out;
    private final FloatingPointFormatter formatter;
    private final WKT wkt;

    private final byte[] buf;
    private int pos;

    private int columnCount;
    private int column;

    private final WKT wkt = new WKT(false);

    public CSVWriter(OutputStream out, FloatingPointFormatter formatter) {
        this.out = out;
        this.formatter = formatter;
        this.wkt = new WKT(); 
        this.buf = new byte[BUF_LEN];
    }

    public void init(String[] columns) throws IOException {
        this.columnCount = columns.length;
        for (int i = 0; i < columnCount; i++) {
            String column = columns[i];
            byte[] utf8 = column.getBytes(StandardCharsets.UTF_8);
            int len = utf8.length;
            if (pos + 1 + len >= BUF_LEN) {
                flush();
            }
            System.arraycopy(utf8, 0, buf, pos, len);
            pos += len;
            buf[pos++] = i + 1 == columnCount ? LF : COMMA;
        }
    }

    @Override
    public void flush() throws IOException {
        int n = pos;
        if (n > 0) {
            pos = 0;
            out.write(buf, 0, n);
        }
    }

    @Override
    public void close() throws IOException {
        flush();
    }

    void writeCommaOrLineFeed() {
        if (++column == columnCount) {
            buf[pos++] = LF;
            column = 0;
        } else {
            buf[pos++] = COMMA;
        }
    }

    public void writeNull() throws IOException {
        if (pos >= FLUSH_AT) {
            flush();
        }
        System.arraycopy(NULL, 0, buf, pos, 4);
        writeCommaOrLineFeed();
    }

    public void writeBoolean(boolean b) throws IOException {
        if (pos >= FLUSH_AT) {
            flush();
        }
        byte[] a = b ? TRUE : FALSE;
        int len = a.length;
        System.arraycopy(a, 0, buf, pos, len);
        pos += len;
        writeCommaOrLineFeed();
    }

    public void writeNumber(int v) throws IOException {
        if (pos >= FLUSH_AT) {
            flush();
        }
        pos = NumberOutput.outputInt(v, buf, pos);
        writeCommaOrLineFeed();
    }

    public void writeNumber(long v) throws IOException {
        if (pos >= FLUSH_AT) {
            flush();
        }
        pos = NumberOutput.outputLong(v, buf, pos);
        writeCommaOrLineFeed();
    }

    public void writeNumber(float v) throws IOException {
        if (pos >= FLUSH_AT) {
            flush();
        }
        pos = formatter.writeFloat(v, buf, pos);
        writeCommaOrLineFeed();
    }

    public void writeNumber(double v) throws IOException {
        if (pos >= FLUSH_AT) {
            flush();
        }
        pos = formatter.writeDouble(v, buf, pos);
        writeCommaOrLineFeed();
    }

    public void writeGeometry(HakunaGeometry geometry) throws Exception {
        geometry.write(wkt);
    }

    public void writeString(String s) throws IOException {
        // The opening quote, and for an empty string also the closing quote and separator
        if (pos + 3 >= BUF_LEN) {
            flush();
        }
        buf[pos++] = QUOTE;
        // Each chunk is checked against pos at MAX_CHAR_BYTES per char, so a string longer than the buffer is written too
        int n = s.length();
        for (int off = 0; off < n;) {
            int end = Math.min(n, off + STRING_CHUNK);
            if (end < n && Character.isHighSurrogate(s.charAt(end - 1))) {
                // Keep the pair together
                end--;
            }
            // +2 is the closing quote and the separator after it
            if (pos + MAX_CHAR_BYTES * (end - off) + 2 >= BUF_LEN) {
                flush();
            }
            writeUTF8Escape(s, off, end);
            off = end;
        }
        buf[pos++] = QUOTE;
        writeCommaOrLineFeed();
    }

    protected void writeUTF8Escape(String s, int off, int end) {
        int i = off;

        for (; i < end; i++) {
            int ch = s.charAt(i);
            if (ch >= 0x80 || ch == '"') {
                break;
            }
            buf[pos++] = (byte) ch;
        }

        for (; i < end; i++) {
            char ch = s.charAt(i);
            if (ch < 0x80) {
                if (ch == '"') {
                    buf[pos++] = '"';
                    buf[pos++] = '"';
                } else {
                    buf[pos++] = (byte) ch;
                }
            } else if (ch < 0x800) {
                buf[pos++] = (byte) (0xc0 | (ch >> 6));
                buf[pos++] = (byte) (0x80 | (ch & 0x3f));
            } else {
                // A lone surrogate at the very end of the string has no second half to read
                if (Character.isSurrogate(ch) && i + 1 < end) {
                    int c = Character.toCodePoint(ch, s.charAt(++i));
                    buf[pos++] = (byte) (0xf0 | (c >> 18));
                    buf[pos++] = (byte) (0x80 | ((c >> 12) & 0x3f));
                    buf[pos++] = (byte) (0x80 | ((c >> 6) & 0x3f));
                    buf[pos++] = (byte) (0x80 | (c & 0x3f));
                } else {
                    buf[pos++] = (byte) (0xe0 | (ch >> 12));
                    buf[pos++] = (byte) (0x80 | ((ch >> 6) & 0x3f));
                    buf[pos++] = (byte) (0x80 | (ch & 0x3f));
                }
            }
        }
    }
    
    public void writeLocalDate(LocalDate value) throws IOException {
        // quotes and last char (3)
        if (pos + 3 + LocalDateOutput.MAX_BYTE_LEN >= BUF_LEN) {
            flush();
        }

        buf[pos++] = QUOTE;
        pos = LocalDateOutput.outputLocalDate(value, buf, pos);
        buf[pos++] = QUOTE;
        writeCommaOrLineFeed();
    }

    public void writeLocalDateTime(LocalDateTime value) throws IOException {
        writeLocalDateTime(value.getHour(), value.getMonthValue(), value.getDayOfMonth(), value.getHour(), value.getMinute(), value.getSecond(), value.getNano());
    }

    public void writeLocalDateTime(int year, int month, int day, int hour, int minutes, int seconds, int nanos) throws IOException {
        // quotes, T, Z and last char (5)
        if (pos + 5 + LocalDateOutput.MAX_BYTE_LEN + LocalDateOutput.MAX_BYTE_LEN_TIME >= BUF_LEN) {
            flush();
        }

        buf[pos++] = QUOTE;
        pos = LocalDateOutput.outputLocalDate(year, month, day, buf, pos);
        buf[pos++] = 'T';
        pos = LocalDateOutput.outputLocalTime(hour, minutes, seconds, nanos, buf, pos);
        buf[pos++] = 'Z';
        buf[pos++] = QUOTE;
        writeCommaOrLineFeed();
    }

    public void writeASCIIString(CharSequence s) throws IOException {
        int len = s.length();
        if (pos + len + 3 >= BUF_LEN) {
            flush();
        }
        buf[pos++] = QUOTE;
        writeASCII(s, len);
        buf[pos++] = QUOTE;
        writeCommaOrLineFeed();
    }

    private void writeASCII(byte[] ascii) throws IOException {
        int len = ascii.length;
        if (pos + len >= BUF_LEN) {
            flush();
        }
        System.arraycopy(ascii, 0, buf, pos, len);
        pos += len;
    }

    private void writeASCII(byte ascii) throws IOException {
        if (pos >= FLUSH_AT) {
            flush();
        }
        buf[pos++] = ascii;
    }

    private class WKT implements GeometryWriter {

        private boolean isPoint;
        private boolean comma;
        private int estimatedNumBytesPerCoordinate;

        @Override
        public void init(HakunaGeometryType type, int srid, int dimension) throws Exception {
            // The writer is reused for every geometry, so a geometry starts with no state
            isPoint = false;
            comma = false;
            writeASCII(QUOTE);

            if (extended) {
                String extension = "SRID=" + srid + ";";
                writeASCII(extension.getBytes(StandardCharsets.US_ASCII));
            }

            writeASCII(QUOTE);
            switch (type) {
            case POINT:
                writeASCII(POINT);
                this.isPoint = true;
                break;
            case LINESTRING:
                writeASCII(LINESTRING);
                break;
            case POLYGON:
                writeASCII(POLYGON);
                break;
            case MULTIPOINT:
                writeASCII(MULTIPOINT);
                break;
            case MULTILINESTRING:
                writeASCII(MULTILINESTRING);
                break;
            case MULTIPOLYGON:
                writeASCII(MULTIPOLYGON);
                break;
            case GEOMETRY:
            case GEOMETRYCOLLECTION:
                throw new IllegalArgumentException("Not supported");
            }

            switch (dimension) {
            case 3:
                writeASCII(Z);
                break;
            case 4:
                writeASCII(ZM);
                break;
            }

            if (isPoint) {
                startRing();
            }
        }

        @Override
        public void end() throws Exception {
            if (isPoint) {
                endRing();
            }
            writeASCII(QUOTE);
            writeCommaOrLineFeed();
        }

        @Override
        public void writeCoordinate(double x, double y) throws Exception {
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = ',';
            }
            pos = formatter.writeOrdinates(x, y, SPACE, buf, pos);
            comma = true;
        }

        @Override
        public void writeCoordinate(double x, double y, double z) throws Exception {
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = ',';
            }
            pos = formatter.writeOrdinates(x, y, z, SPACE, buf, pos);
            comma = true;
        }

        @Override
        public void writeCoordinate(double x, double y, double z, double m) throws Exception {
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = ',';
            }
            pos = formatter.writeOrdinates(x, y, z, m, SPACE, buf, pos);
            comma = true;
        }

        @Override
        public void startRing() throws Exception {
            // A ring after a closed sibling, e.g. a hole after the shell
            if (comma) {
                writeASCII(COMMA);
            }
            writeASCII(L_PAREN);
            comma = false;
        }

        @Override
        public void endRing() throws Exception {
            writeASCII(R_PAREN);
            comma = true;
        }

    }

}
