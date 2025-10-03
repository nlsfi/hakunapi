package fi.nls.hakunapi.geojson.hakuna;

import java.io.Flushable;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;

import tools.jackson.core.io.NumberOutput;

import fi.nls.hakunapi.core.FloatingPointFormatter;
import fi.nls.hakunapi.core.util.LocalDateOutput;
import fi.nls.hakunapi.core.util.UTF8;

public class HakunaJsonWriter implements AutoCloseable, Flushable {

    private static final int BUF_LEN = 65536;

    // Every value except a string is shorter than this - the longest is a 4D
    // coordinate, four doubles at their widest plus the separators - so those
    // write paths check pos against FLUSH_AT once instead of each computing
    // its own worst case. Flushing up to SLACK bytes early costs one write
    // syscall in every few hundred.
    private static final int SLACK = 128;
    private static final int FLUSH_AT = BUF_LEN - SLACK;

    // Chars of a string written per buffer space check, at most MAX_CHAR_BYTES each
    private static final int STRING_CHUNK = 8192;
    // \\u00XX, the longest a char can get; UTF-8 is at most 3 (a surrogate pair 4 for 2 chars)
    private static final int MAX_CHAR_BYTES = 6;

    private static final byte[] HEX = { '0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'A', 'B', 'C', 'D', 'E', 'F' };

    // Most responses are far smaller than BUF_LEN, so a buffer per writer
    // dominated their allocation. The writer borrows its thread's buffer and
    // empties the slot, so two writers open on one thread never share one.
    private static final ThreadLocal<byte[]> BUFFERS = new ThreadLocal<>();

    private static final byte QUOTE = '"';
    private static final byte COLON = ':';
    private static final byte COMMA = ',';
    private static final byte START_OBJ = '{';
    private static final byte END_OBJ = '}';
    private static final byte START_ARR = '[';
    private static final byte END_ARR = ']';

    private static final byte[] NULL = { 'n', 'u', 'l', 'l' };
    private static final byte[] TRUE = { 't', 'r', 'u', 'e' };
    private static final byte[] FALSE = { 'f', 'a', 'l', 's', 'e' };

    // 'u' writes \\u00XX, which writeString's MAX_CHAR_BYTES reservation relies on
    private static final byte[] ESCAPE;
    static {
        ESCAPE = new byte[128];
        // RFC 8259 7: control characters must be escaped, the ones with no short form as \\u00XX
        for (int c = 0; c < 0x20; c++) {
            ESCAPE[c] = 'u';
        }
        ESCAPE['"'] = '"';
        ESCAPE['\\'] = '\\';
        ESCAPE[0x08] = 'b';
        ESCAPE[0x09] = 't';
        ESCAPE[0x0C] = 'f';
        ESCAPE[0x0A] = 'n';
        ESCAPE[0x0D] = 'r';
    }

    private static final int STATE_ARRAY = 0;
    private static final int STATE_OBJ_KEY = 1;
    private static final int STATE_OBJ_VALUE = 2;
    private static final int STATE_INIT = 3;

    // Instant.MAX renders as "+1000000000-12-31T23:59:59.999999999Z"
    private static final int INSTANT_MAX_LEN = 37;

    private final OutputStream out;
    private final FloatingPointFormatter numberPropertyFormatter;

    // null once closed: a write after close fails instead of writing into a
    // buffer another writer may have borrowed
    private byte[] buf;
    private int pos;

    private int state;
    private long stack;
    private boolean comma;

    // Reused by writeInstant, which cannot format straight into buf
    private final StringBuilder instantBuf;

    public HakunaJsonWriter(OutputStream out, FloatingPointFormatter formatter) {
        this.out = out;
        this.numberPropertyFormatter = formatter;
        this.buf = borrowBuffer();
        this.pos = 0;
        this.state = STATE_INIT;
        this.stack = state;
        this.comma = false;
        this.instantBuf = new StringBuilder(INSTANT_MAX_LEN);
    }

    public FloatingPointFormatter getFormatter() {
        return numberPropertyFormatter;
    }

    public boolean insideArray() {
        return state == 0;
    }

    public void writeStartObject() throws IOException {
        if (pos >= FLUSH_AT) {
            flush();
        }
        if (comma && state == STATE_ARRAY) {
            buf[pos++] = COMMA;
        }
        buf[pos++] = START_OBJ;
        state = STATE_OBJ_KEY;
        stack = (stack << 2) | state;
        comma = false;
    }

    public void writeEndObject() throws IOException {
        if (state != STATE_OBJ_KEY) {
            throw new IllegalStateException();
        }
        if (pos >= FLUSH_AT) {
            flush();
        }
        buf[pos++] = END_OBJ;
        comma = true;
        stack >>>= 2;
        state = (int) (stack & 3L);
    }

    public void writeStartArray() throws IOException {
        if (pos >= FLUSH_AT) {
            flush();
        }
        if (comma && state == STATE_ARRAY) {
            buf[pos++] = COMMA;
        }
        buf[pos++] = START_ARR;
        state = STATE_ARRAY;
        stack = stack << 2;
        comma = false;
    }

    public void writeEndArray() throws IOException {
        if (state != STATE_ARRAY) {
            throw new IllegalStateException();
        }
        if (pos >= FLUSH_AT) {
            flush();
        }
        buf[pos++] = END_ARR;
        comma = true;
        stack >>>= 2;
        state = (int) (stack & 3L);
    }

    public void writeStringField(byte[] key, String value) throws IOException {
        writeFieldName(key);
        writeString(value);
    }

    /**
     * The bytes writeFieldName(key) followed by the write of value would produce, to be written later
     * with {@link #writeRawField(byte[])}. Encoded with this writer's own code and formatter, so the
     * bytes are exactly the normal path's. Neither the output nor the writer's state changes.
     *
     * @return null when value is too long to be worth keeping, or not a String, Integer, Long,
     *         Double, Boolean or null
     */
    public byte[] encodeField(byte[] key, Object value) throws IOException {
        // Upper bound, so that nothing below flushes the half-encoded field out: a char takes at most
        // 6 bytes (a \\u00XX escape), any other value fits in SLACK
        int maxLen = key.length + 4 + (value instanceof String s ? 2 + 6 * s.length() : SLACK);
        if (maxLen >= BUF_LEN / 2) {
            return null;
        }
        if (pos + maxLen >= FLUSH_AT) {
            flush();
        }
        int start = pos;
        int savedState = state;
        boolean savedComma = comma;
        state = STATE_OBJ_KEY;
        comma = false;
        try {
            writeFieldName(key);
            if (value == null) {
                writeNull();
            } else if (value instanceof String s) {
                writeString(s);
            } else if (value instanceof Integer i) {
                writeNumber(i.intValue());
            } else if (value instanceof Long l) {
                writeNumber(l.longValue());
            } else if (value instanceof Double d) {
                writeNumber(d.doubleValue());
            } else if (value instanceof Boolean b) {
                writeBoolean(b.booleanValue());
            } else {
                return null;
            }
            return Arrays.copyOfRange(buf, start, pos);
        } catch (RuntimeException e) {
            // e.g. an unpaired surrogate: left to fail where the value is written, as it did before
            return null;
        } finally {
            pos = start;
            state = savedState;
            comma = savedComma;
        }
    }

    /** Writes a field encoded by {@link #encodeField(byte[], Object)}. */
    public void writeRawField(byte[] field) throws IOException {
        if (state != STATE_OBJ_KEY) {
            throw new IllegalStateException();
        }
        int len = field.length;
        if (pos + len + 1 >= BUF_LEN) {
            flush();
        }
        if (comma) {
            buf[pos++] = COMMA;
        }
        System.arraycopy(field, 0, buf, pos, len);
        pos += len;
        comma = true;
    }

    public void writeFieldName(byte[] utf8) throws IOException {
        if (state != STATE_OBJ_KEY) {
            throw new IllegalStateException();
        }
        int len = utf8.length;
        if (pos + len + 4 >= BUF_LEN) {
            flush();
        }
        if (comma) {
            buf[pos++] = COMMA;
        }
        buf[pos++] = QUOTE;
        System.arraycopy(utf8, 0, buf, pos, len);
        pos += len;
        buf[pos++] = QUOTE;
        buf[pos++] = COLON;
        comma = false;
        state = STATE_OBJ_VALUE;
    }

    public void writeString(String s) throws IOException {
        switch (state) {
        case STATE_ARRAY:
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = COMMA;
            }
        case STATE_OBJ_VALUE:
            if (pos + 2 >= BUF_LEN) {
                flush();
            }
            buf[pos++] = QUOTE;
            // A char is at most MAX_CHAR_BYTES, in UTF-8 or escaped, so each chunk is written in one pass
            // without counting its exact length and escapes first. Chunks, so that a string longer
            // than the buffer is written too
            int n = s.length();
            for (int off = 0; off < n;) {
                int end = Math.min(n, off + STRING_CHUNK);
                if (end < n && Character.isHighSurrogate(s.charAt(end - 1))) {
                    // Keep the pair together
                    end--;
                }
                if (pos + MAX_CHAR_BYTES * (end - off) + 1 >= BUF_LEN) {
                    flush();
                }
                writeUTF8Escape(s, off, end);
                off = end;
            }
            buf[pos++] = QUOTE;
            comma = true;
            state >>>= 1; // STATE_ARRAY => STATE_ARRAY, STATE_OBJ_VALUE => STATE_OBJ_KEY
        break;
        default:
            throw new IllegalStateException();
        }
    }

    public void writeStringUnsafe(String s) throws IOException {
        switch (state) {
        case STATE_ARRAY:
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = COMMA;
            }
        case STATE_OBJ_VALUE:
            int len = UTF8.getLength(s);
            if (pos + len + 2 >= BUF_LEN) {
                flush();
            }
            buf[pos++] = QUOTE;
            if (len == s.length()) {
                writeASCII(s, len);
            } else {
                writeUTF8(s);
            }
            buf[pos++] = QUOTE;
            comma = true;
            state >>>= 1; // STATE_ARRAY => STATE_ARRAY, STATE_OBJ_VALUE => STATE_OBJ_KEY
        break;
        default:
            throw new IllegalStateException();
        }
    }

    public void writeStringUnsafe(byte[] utf8) throws IOException {
        writeStringUnsafe(utf8, 0, utf8.length);
    }

    public void writeStringUnsafe(byte[] utf8, int off, int len) throws IOException {
        switch (state) {
        case STATE_ARRAY:
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = COMMA;
            }
        case STATE_OBJ_VALUE:
            if (pos + len + 2 >= BUF_LEN) {
                flush();
            }
            buf[pos++] = QUOTE;
            System.arraycopy(utf8, off, buf, pos, len);
            pos += len;
            buf[pos++] = QUOTE;
            comma = true;
            state >>>= 1; // STATE_ARRAY => STATE_ARRAY, STATE_OBJ_VALUE => STATE_OBJ_KEY
        break;
        default:
            throw new IllegalStateException();
        }
    }

    public void writeNullField(byte[] name) throws IOException {
        writeFieldName(name);
        writeNull();
    }

    public void writeNull() throws IOException {
        switch (state) {
        case STATE_ARRAY:
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = COMMA;
            }
        case STATE_OBJ_VALUE:
            if (pos >= FLUSH_AT) {
                flush();
            }
            System.arraycopy(NULL, 0, buf, pos, 4);
            pos += 4;
            comma = true;
            state >>>= 1; // STATE_ARRAY => STATE_ARRAY, STATE_OBJ_VALUE => STATE_OBJ_KEY
            break;
        default:
            throw new IllegalStateException();
        }
    }

    public void writeBoolean(boolean b) throws IOException {
        switch (state) {
        case STATE_ARRAY:
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = COMMA;
            }
        case STATE_OBJ_VALUE:
            if (pos >= FLUSH_AT) {
                flush();
            }
            byte[] a = b ? TRUE : FALSE;
            int len = a.length;
            System.arraycopy(a, 0, buf, pos, len);
            pos += len;
            comma = true;
            state >>>= 1; // STATE_ARRAY => STATE_ARRAY, STATE_OBJ_VALUE => STATE_OBJ_KEY
            break;
        default:
            throw new IllegalStateException();
        }
    }

    public void writeNumber(int v) throws IOException {
        switch (state) {
        case STATE_ARRAY:
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = COMMA;
            }
        case STATE_OBJ_VALUE:
            if (pos >= FLUSH_AT) {
                flush();
            }
            pos = NumberOutput.outputInt(v, buf, pos);
            comma = true;
            state >>>= 1; // STATE_ARRAY => STATE_ARRAY, STATE_OBJ_VALUE => STATE_OBJ_KEY
            break;
        default:
            throw new IllegalStateException();
        }
    }

    public void writeNumber(long v) throws IOException {
        switch (state) {
        case STATE_ARRAY:
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = COMMA;
            }
        case STATE_OBJ_VALUE:
            if (pos >= FLUSH_AT) {
                flush();
            }
            pos = NumberOutput.outputLong(v, buf, pos);
            comma = true;
            state >>>= 1; // STATE_ARRAY => STATE_ARRAY, STATE_OBJ_VALUE => STATE_OBJ_KEY
            break;
        default:
            throw new IllegalStateException();
        }
    }

    public void writeNumber(float v) throws IOException {
        switch (state) {
        case STATE_ARRAY:
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = COMMA;
            }
        case STATE_OBJ_VALUE:
            // max char length for long (21) + dot (1) + maxDecimals
            if (pos >= FLUSH_AT) {
                flush();
            }
            pos = numberPropertyFormatter.writeFloat(v, buf, pos);
            comma = true;
            state >>>= 1; // STATE_ARRAY => STATE_ARRAY, STATE_OBJ_VALUE => STATE_OBJ_KEY
            break;
        default:
            throw new IllegalStateException();
        }
    }

    public void writeNumber(double v) throws IOException {
        switch (state) {
        case STATE_ARRAY:
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = COMMA;
            }
        case STATE_OBJ_VALUE:
            // max char length for long (21) + dot (1) + maxDecimals
            if (pos >= FLUSH_AT) {
                flush();
            }
            pos = numberPropertyFormatter.writeDouble(v, buf, pos);
            comma = true;
            state >>>= 1; // STATE_ARRAY => STATE_ARRAY, STATE_OBJ_VALUE => STATE_OBJ_KEY
            break;
        default:
            throw new IllegalStateException();
        }
    }

    public void writeLocalDate(LocalDate date) throws IOException {
        switch (state) {
        case STATE_ARRAY:
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = COMMA;
            }
        case STATE_OBJ_VALUE:
            if (pos >= FLUSH_AT) {
                flush();
            }
            buf[pos++] = QUOTE;
            pos = LocalDateOutput.outputLocalDate(date, buf, pos);
            buf[pos++] = QUOTE;
            comma = true;
            state >>>= 1; // STATE_ARRAY => STATE_ARRAY, STATE_OBJ_VALUE => STATE_OBJ_KEY
            break;
        default:
            throw new IllegalStateException();
        }
    }

    public void writeLocalDateTime(LocalDateTime dateTime) throws IOException {
        switch (state) {
        case STATE_ARRAY:
            if (pos + 1 >= BUF_LEN) {
                flush();
            }
            if (comma) {
                buf[pos++] = COMMA;
            }
        case STATE_OBJ_VALUE:
            // quotes, T, Z
            if (pos + 4 + LocalDateOutput.MAX_BYTE_LEN + LocalDateOutput.MAX_BYTE_LEN_TIME >= BUF_LEN) {
                flush();
            }
            buf[pos++] = QUOTE;
            pos = LocalDateOutput.outputLocalDate(dateTime.toLocalDate(), buf, pos);
            buf[pos++] = 'T';
            pos = LocalDateOutput.outputLocalTime(dateTime.toLocalTime(), buf, pos);
            buf[pos++] = 'Z';
            buf[pos++] = QUOTE;
            comma = true;
            state >>>= 1; // STATE_ARRAY => STATE_ARRAY, STATE_OBJ_VALUE => STATE_OBJ_KEY
            break;
        default:
            throw new IllegalStateException();
        }
    }

    public void writeInstant(Instant instant) throws IOException {
        // ISO_INSTANT is what Instant#toString uses
        instantBuf.setLength(0);
        DateTimeFormatter.ISO_INSTANT.formatTo(instant, instantBuf);
        int len = instantBuf.length();

        switch (state) {
        case STATE_ARRAY:
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = COMMA;
            }
        case STATE_OBJ_VALUE:
            if (pos >= FLUSH_AT) {
                flush();
            }
            buf[pos++] = QUOTE;
            writeASCII(instantBuf, len);
            buf[pos++] = QUOTE;
            comma = true;
            state >>>= 1; // STATE_ARRAY => STATE_ARRAY, STATE_OBJ_VALUE => STATE_OBJ_KEY
            break;
        default:
            throw new IllegalStateException();
        }
    }

    public void writeCoordinate(double x, double y) throws IOException {
        writeCoordinate(x, y, numberPropertyFormatter);
    }
    public void writeCoordinate(double x, double y, FloatingPointFormatter f) throws IOException {
        if (pos >= FLUSH_AT) {
            flush();
        }
        if (comma && state == STATE_ARRAY) {
            buf[pos++] = COMMA;
        }
        buf[pos++] = START_ARR;
        pos = f.writeOrdinates(x, y, COMMA, buf, pos);
        buf[pos++] = END_ARR;
        comma = true;
        state = (int) (stack & 1L);
    }

    public void writeCoordinate(double x, double y, double z) throws IOException {
        writeCoordinate( x, y, z, numberPropertyFormatter);
    }
    public void writeCoordinate(double x, double y, double z, FloatingPointFormatter f) throws IOException {
        if (pos >= FLUSH_AT) {
            flush();
        }
        if (comma && state == STATE_ARRAY) {
            buf[pos++] = COMMA;
        }
        buf[pos++] = START_ARR;
        pos = f.writeOrdinates(x, y, z, COMMA, buf, pos);
        buf[pos++] = END_ARR;
        comma = true;
        state = (int) (stack & 1L);
    }

    public void writeCoordinate(double x, double y, double z, double m) throws IOException {
        writeCoordinate(x, y, z, m, numberPropertyFormatter);
    }
    public void writeCoordinate(double x, double y, double z, double m, FloatingPointFormatter f) throws IOException {
        if (pos >= FLUSH_AT) {
            flush();
        }
        if (comma && state == STATE_ARRAY) {
            buf[pos++] = COMMA;
        }
        buf[pos++] = START_ARR;
        pos = f.writeOrdinates(x, y, z, m, COMMA, buf, pos);
        buf[pos++] = END_ARR;
        comma = true;
        state = (int) (stack & 1L);
    }

    protected void writeUTF8(String s) {
        int len = s.length();
        int i = 0;

        for (; i < len; i++) {
            char ch = s.charAt(i);
            if (ch >= 0x80) {
                break;
            }
            buf[pos++] = (byte) ch;
        }

        for (; i < len; i++) {
            char ch = s.charAt(i);
            if (ch < 0x80) {
                buf[pos++] = (byte) ch;
            } else if (ch < 0x800) {
                buf[pos++] = (byte) (0xc0 | (ch >> 6));
                buf[pos++] = (byte) (0x80 | (ch & 0x3f));
            } else {
                if (Character.isSurrogate(ch)) {
                    char low = s.charAt(++i);
                    int c = Character.toCodePoint(ch, low);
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

    protected void writeUTF8Escape(String s, int from, int to) {
        int i = from;

        for (; i < to; i++) {
            int ch = s.charAt(i);
            if (ch >= 0x80 || ESCAPE[ch] != 0) {
                break;
            }
            buf[pos++] = (byte) ch;
        }

        for (; i < to; i++) {
            char ch = s.charAt(i);
            if (ch < 0x80) {
                byte escape = ESCAPE[ch];
                if (escape == 0) {
                    buf[pos++] = (byte) ch;
                } else {
                    buf[pos++] = '\\';
                    buf[pos++] = escape;
                    if (escape == 'u') {
                        buf[pos++] = '0';
                        buf[pos++] = '0';
                        buf[pos++] = HEX[ch >> 4];
                        buf[pos++] = HEX[ch & 0xF];
                    }
                }
            } else if (ch < 0x800) {
                buf[pos++] = (byte) (0xc0 | (ch >> 6));
                buf[pos++] = (byte) (0x80 | (ch & 0x3f));
            } else {
                // A pair never straddles the range (see writeString), so a surrogate at its end is
                // unpaired and written alone rather than taking the next range's first char
                if (Character.isSurrogate(ch) && i + 1 < to) {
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

    protected void writeASCII(CharSequence s, int len) {
        for (int i = 0; i < len; i++) {
            buf[pos++] = (byte) s.charAt(i);
        }
    }

    public void writeRecordSeparator(byte b) throws IOException {
        if (pos >= FLUSH_AT) {
            flush();
        }
        buf[pos++] = b;
    }
    
    public void writeJson(byte[] bytes) throws IOException {
        // write as is
        switch (state) {
        case STATE_ARRAY:
            if (pos >= FLUSH_AT) {
                flush();
            }
            if (comma) {
                buf[pos++] = COMMA;
            }
        case STATE_OBJ_VALUE:
            flush();
            byte[] a = bytes;
            int len = a.length;
            out.write(a,0,len);
            comma = true;
            state >>>= 1; // STATE_ARRAY => STATE_ARRAY, STATE_OBJ_VALUE => STATE_OBJ_KEY
            break;
        default:
            throw new IllegalStateException();
        }
    }

    public void flush() throws IOException {
        int n = pos;
        if (n > 0) {
            pos = 0;
            out.write(buf, 0, n);
        }
    }

    public void close() throws IOException {
        if (buf == null) {
            return;
        }
        try {
            flush();
        } finally {
            BUFFERS.set(buf);
            buf = null;
        }
    }

    private static byte[] borrowBuffer() {
        byte[] b = BUFFERS.get();
        if (b == null) {
            return new byte[BUF_LEN];
        }
        BUFFERS.set(null);
        return b;
    }

}
