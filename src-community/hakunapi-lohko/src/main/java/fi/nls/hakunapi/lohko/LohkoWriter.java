package fi.nls.hakunapi.lohko;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.FeatureWriter;
import fi.nls.hakunapi.core.FloatingPointFormatter;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.geom.HakunaGeometry;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.geojson.hakuna.HakunaGeoJSONGeometryXYZMWriter;
import fi.nls.hakunapi.geojson.hakuna.HakunaJsonWriter;

/**
 * Gathers the features into blocks and writes each when it is full. The bytes are described in the README.
 */
abstract class LohkoWriter implements FeatureWriter {

    static final int VERSION = 1;

    /** The most features in a block, and in the first one, which is small to be there soon. */
    static final int BLOCK = 1000;
    static final int FIRST = 100;
    /** A block is also full when its coordinates, or its texts, are this many bytes. */
    static final int COORDINATES = 256 * 1024;
    static final int TEXTS = 1024 * 1024;

    private static final double EXACT = 1L << 53;

    private final FloatingPointFormatter degrees;
    private final FloatingPointFormatter meters;

    private OutputStream out;
    private SRIDCode srid;
    private FloatingPointFormatter formatter;
    private Shapes shapes;
    private Column ids;
    private Column[] columns;
    private int nextColumn;
    private int count;
    private int limit = FIRST;
    private boolean headWritten;

    private final Bytes block = new Bytes(16 * 1024);

    // An array, an object or a geometry that is not the feature's own: written as GeoJSON has it
    private HakunaJsonWriter json;
    private int nested;
    private Column nestedColumn;
    private final Bytes nestedBytes = new Bytes(256);
    private final byte[] digits = new byte[64];

    LohkoWriter(FloatingPointFormatter degrees, FloatingPointFormatter meters) {
        this.degrees = degrees;
        this.meters = meters;
    }

    @Override
    public void init(OutputStream out, SRIDCode srid) {
        this.out = out;
        this.srid = srid;
        formatter = srid.isDegrees() ? degrees : meters;
        int dimension = 2 + (srid.getDimension().hasZ() ? 1 : 0) + (srid.getDimension().hasM() ? 1 : 0);
        shapes = new Shapes(dimension, formatter.maxDecimalsOrdinate());
    }

    protected void start(FeatureType ft) {
        if (columns != null) {
            throw new IllegalStateException("One collection in a response");
        }
        HakunaPropertyType idType = ft.getId().getType();
        ids = new Column("id", idType == HakunaPropertyType.INT || idType == HakunaPropertyType.LONG ? Column.Type.I64 : Column.Type.TEXT);
        List<Column> all = new ArrayList<>();
        for (HakunaProperty p : ft.getProperties()) {
            all.add(new Column(p.getName(), Column.Type.of(p.getType())));
        }
        columns = all.toArray(Column[]::new);
    }

    protected void id(String fid) {
        ids.write(count, fid);
    }

    protected void id(long fid) {
        ids.write(count, fid);
    }

    public void endFeature() throws Exception {
        shapes.endFeature();
        count++;
        nextColumn = 0;
        if (count == limit || shapes.coordinateBytes() >= COORDINATES || textBytes() >= TEXTS) {
            writeBlock();
            // What is ready goes to the client now, not when some buffer on the way is full
            out.flush();
        }
    }

    private int textBytes() {
        int n = 0;
        for (Column c : columns) {
            n += c.textBytes();
        }
        return n;
    }

    /** Nothing is written, so nothing is committed, before the first block is full: until then an error is an error response. */
    private void writeBlock() throws Exception {
        if (!headWritten) {
            writeHead();
        }
        if (count > 0) {
            Bytes b = block;
            b.n = 0;
            b.int32(0); // three bytes to make the frame's body begin at 8, then its kind and length
            b.b[3] = 'B';
            b.int32(0);
            b.int32(count);
            b.int32(shapes.points);
            int lengths = b.n;
            int present = 0;
            for (Column c : columns) {
                present += c.present ? 1 : 0;
            }
            for (int i = 0; i < 2 + shapes.ordinates.length + present; i++) {
                b.int32(0);
            }
            b.pad(0);
            int start = b.n;
            ids.section(b, count, true);
            lengths = endSection(lengths, start);
            start = b.n;
            b.write(shapes.shapes.b, 0, shapes.shapes.n);
            lengths = endSection(lengths, start);
            for (Bytes o : shapes.ordinates) {
                start = b.n;
                b.write(o.b, 0, o.n);
                lengths = endSection(lengths, start);
            }
            for (Column c : columns) {
                if (c.present) {
                    start = b.n;
                    c.section(b, count, false);
                    lengths = endSection(lengths, start);
                }
            }
            b.setInt32(4, b.n - 8);
            out.write(b.b, 3, b.n - 3);
            shapes.clear();
            count = 0;
            limit = BLOCK;
        }
    }

    private int endSection(int lengths, int start) {
        block.setInt32(lengths, block.n - start);
        block.pad(0);
        return lengths + 4;
    }

    private void writeHead() throws Exception {
        Bytes b = new Bytes(1024);
        try (HakunaJsonWriter w = new HakunaJsonWriter(b, formatter)) {
            w.writeStartObject();
            w.writeFieldName(utf8("version"));
            w.writeNumber(VERSION);
            w.writeFieldName(utf8("decimals"));
            w.writeNumber(formatter.maxDecimalsOrdinate());
            w.writeStringField(utf8("axes"), (srid.isLatLon() ? "yx" : "xy") + "zm".substring(0, shapes.ordinates.length - 2));
            w.writeStringField(utf8("id"), ids.type.name);
            w.writeFieldName(utf8("columns"));
            w.writeStartArray();
            for (Column c : columns) {
                if (c.present) {
                    w.writeStartObject();
                    w.writeStringField(utf8("name"), c.name);
                    w.writeStringField(utf8("type"), c.type.name);
                    w.writeEndObject();
                }
            }
            w.writeEndArray();
            w.writeEndObject();
        }
        writeFrame('H', b);
        headWritten = true;
    }

    private void writeFrame(char kind, Bytes body) throws Exception {
        Bytes start = new Bytes(8);
        start.write(kind);
        start.int32(body.n);
        out.write(start.b, 0, start.n);
        out.write(body.b, 0, body.n);
    }

    @Override
    public void end(boolean timeStamp, List<Link> links, int numberReturned) throws Exception {
        if (columns == null) {
            throw new IllegalStateException("No collection");
        }
        writeBlock();
        Bytes b = new Bytes(256);
        try (HakunaJsonWriter w = new HakunaJsonWriter(b, formatter)) {
            w.writeStartObject();
            w.writeFieldName(utf8("numberReturned"));
            w.writeNumber(numberReturned);
            for (Link l : links == null ? List.<Link>of() : links) {
                if ("next".equals(l.getRel())) {
                    w.writeStringField(utf8("next"), l.getHref());
                    break;
                }
            }
            w.writeEndObject();
        }
        writeFrame('E', b);
    }

    /** Without end() there is no E frame, from which the reader knows that the answer was cut. */
    @Override
    public void close() throws Exception {
        if (out != null) {
            out.flush();
        }
    }

    /** The properties of every feature come in the same order, by the same String instances. */
    private Column column(String name) {
        for (int i = nextColumn; i < columns.length; i++) {
            if (columns[i].name == name) {
                return found(i);
            }
        }
        for (int i = 0; i < columns.length; i++) {
            if (columns[i].name.equals(name)) {
                return found(i);
            }
        }
        throw new IllegalStateException("Property " + name + " is not in the schema");
    }

    private Column found(int i) {
        nextColumn = i + 1;
        Column c = columns[i];
        if (headWritten && !c.present) {
            throw new IllegalStateException("Property " + c.name + " came first after the first block");
        }
        return c;
    }

    @Override
    public void writeGeometry(String name, HakunaGeometry geometry) throws Exception {
        if (geometry != null) {
            geometry.write(shapes);
        }
    }

    @Override
    public void writeNullProperty(String name) throws Exception {
        if (nested > 0) {
            if (name != null && !json.insideArray()) {
                json.writeFieldName(utf8(name));
            }
            json.writeNull();
        } else {
            column(name).writeNull(count);
        }
    }

    @Override
    public void writeProperty(String name, String value) throws Exception {
        if (value == null) {
            writeNullProperty(name);
        } else if (nested > 0) {
            fieldName(name);
            json.writeString(value);
        } else {
            column(name).write(count, value);
        }
    }

    @Override
    public void writeAttribute(String name, String value) throws Exception {
        writeProperty(name, value);
    }

    @Override
    public void writeProperty(String name, LocalDate value) throws Exception {
        writeProperty(name, value == null ? null : value.toString());
    }

    @Override
    public void writeProperty(String name, Instant value) throws Exception {
        writeProperty(name, value == null ? null : value.toString());
    }

    @Override
    public void writeProperty(String name, boolean value) throws Exception {
        if (nested > 0) {
            fieldName(name);
            json.writeBoolean(value);
        } else {
            column(name).write(count, value);
        }
    }

    @Override
    public void writeProperty(String name, int value) throws Exception {
        writeProperty(name, (long) value);
    }

    @Override
    public void writeProperty(String name, long value) throws Exception {
        if (nested > 0) {
            fieldName(name);
            json.writeNumber(value);
        } else {
            column(name).write(count, value);
        }
    }

    @Override
    public void writeProperty(String name, float value) throws Exception {
        if (!Float.isFinite(value)) {
            writeNullProperty(name);
        } else if (nested > 0) {
            fieldName(name);
            json.writeNumber(value);
        } else {
            column(name).write(count, value == (long) value ? value + 0.0
                    : Double.parseDouble(text(formatter.writeFloat(value, digits, 0))));
        }
    }

    @Override
    public void writeProperty(String name, double value) throws Exception {
        if (!Double.isFinite(value)) {
            writeNullProperty(name);
        } else if (nested > 0) {
            fieldName(name);
            json.writeNumber(value);
        } else {
            column(name).write(count, rounded(value));
        }
    }

    /** The number that the digits written into GeoJSON are read as, mostly without writing them. */
    private double rounded(double v) {
        if (v == (long) v) {
            return v + 0.0; // no minus zero
        }
        int decimals = formatter.maxDecimalsDouble();
        if (decimals <= 8) {
            double a = Math.abs(v);
            double scale = POWERS[decimals];
            long whole = (long) a;
            double steps = whole * scale + (long) ((a - whole) * scale + 0.5);
            if (steps < EXACT) {
                // Both are exact, so the quotient is the double nearest to the decimal number, as when it is parsed
                return v < 0 ? 0.0 - steps / scale : steps / scale;
            }
        }
        return Double.parseDouble(text(formatter.writeDouble(v, digits, 0)));
    }

    private static final double[] POWERS = { 1, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8 };

    private String text(int len) {
        return new String(digits, 0, len, StandardCharsets.US_ASCII);
    }

    @Override
    public void writeJsonProperty(String name, byte[] value) throws Exception {
        if (value == null) {
            writeNullProperty(name);
        } else if (nested > 0) {
            fieldName(name);
            json.writeJson(value);
        } else {
            column(name).writeUTF8(count, value, 0, value.length);
        }
    }

    @Override
    public void writeProperty(String name, HakunaGeometry geometry) throws Exception {
        if (geometry == null) {
            writeNullProperty(name);
            return;
        }
        open(name);
        geometry.write(new HakunaGeoJSONGeometryXYZMWriter(json, formatter, null, !srid.isLatLon(), srid.getDimension()));
        close(name);
    }

    @Override
    public void writeStartObject(String name) throws Exception {
        open(name);
        json.writeStartObject();
    }

    @Override
    public void writeCloseObject() throws Exception {
        json.writeEndObject();
        close(null);
    }

    @Override
    public void writeStartArray(String name) throws Exception {
        open(name);
        json.writeStartArray();
    }

    @Override
    public void writeCloseArray() throws Exception {
        json.writeEndArray();
        close(null);
    }

    private void open(String name) throws Exception {
        if (nested++ == 0) {
            nestedColumn = column(name);
            nestedBytes.n = 0;
            json = new HakunaJsonWriter(nestedBytes, formatter);
        } else {
            fieldName(name);
        }
    }

    private void close(String name) throws Exception {
        if (--nested == 0) {
            json.close();
            json = null;
            nestedColumn.writeUTF8(count, nestedBytes.b, 0, nestedBytes.n);
        }
    }

    private void fieldName(String name) throws Exception {
        if (name != null && !json.insideArray()) {
            json.writeFieldName(utf8(name));
        }
    }

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public void writeTimeStamp() {
        // Not in the format
    }

    @Override
    public void writeLinks(List<Link> links) {
        // The next page is told by end
    }

    @Override
    public void writeNumberReturned(int numberReturned) {
        // Told by end
    }

}
