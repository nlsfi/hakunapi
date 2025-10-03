package fi.nls.hakunapi.esbulk;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.core.JsonEncoding;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.ObjectWriteContext;
import tools.jackson.core.SerializableString;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.json.JsonFactory;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.FeatureWriter;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.geom.HakunaGeometry;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.schemas.Link;

public abstract class ESbulkFeatureWriterBase implements FeatureWriter {

    private static final JsonFactory FACTORY = JsonFactory.builder()
        .rootValueSeparator(Strings.NEW_LINE)
        .build();

    private OutputStream out;
    protected JsonGenerator w;

    private ESbulkGeometryWriter cachedGeometryWriter;

    private Map<String, SerializableString> propertyNameCache = new HashMap<>();

    @Override
    public void init(OutputStream out, SRIDCode srid) throws Exception {
        if (out instanceof BufferedOutputStream || out instanceof ByteArrayOutputStream) {
            this.out = out;
        } else {
            this.out = new BufferedOutputStream(out);
        }
        this.w = FACTORY.createGenerator(ObjectWriteContext.empty(), out, JsonEncoding.UTF8);
    }

    @Override
    public void close() throws Exception {
        w.close();
        out.close();
    }

    public void initGeometryWriter(FeatureType ft) {
        String name = ft.getGeom().getName();
        if (ft.getGeom().getGeometryType() == HakunaGeometryType.POINT) {
            cachedGeometryWriter = new ESbulkPointGeometryWriter(name);
        } else {
            cachedGeometryWriter = new ESbulkGeometryWriter(name);
        }
    }

    @Override
    public void writeGeometry(String name, HakunaGeometry geometry) throws Exception {
        if (geometry != null) {
            cachedGeometryWriter.setJsonGenerator(w);
            geometry.write(cachedGeometryWriter);
        }
    }

    @Override
    public void writeProperty(String name, HakunaGeometry geometry) throws Exception {
        // NOP - single geometry per index
    }

    @Override
    public void writeAttribute(String name, String value) throws Exception {
        writeProperty(name, value);
    }

    @Override
    public void writeProperty(String name, String value) throws Exception {
        if (value != null) {
            if (name != null) {
                w.writeName(getProperty(name));
            }
            w.writeString(value);
        }
    }

    @Override
    public void writeProperty(String name, LocalDate value) throws Exception {
        if (value != null) {
            if (name != null) {
                w.writeName(getProperty(name));
            }
            w.writeString(value.toString());
        }
    }

    @Override
    public void writeProperty(String name, LocalDateTime value) throws Exception {
        if (value != null) {
            if (name != null) {
                w.writeFieldName(getProperty(name));
            }
            w.writeString(value.toString());
        }
    }

    @Override
    public void writeProperty(String name, Instant value) throws Exception {
        if (value != null) {
            if (name != null) {
                w.writeName(getProperty(name));
            }
            w.writeString(value.toString());
        }
    }

    @Override
    public void writeProperty(String name, boolean value) throws Exception {
        if (name != null) {
            w.writeName(getProperty(name));
        }
        w.writeBoolean(value);
    }

    @Override
    public void writeProperty(String name, int value) throws Exception {
        if (name != null) {
            w.writeName(getProperty(name));
        }
        w.writeNumber(value);
    }

    @Override
    public void writeProperty(String name, long value) throws Exception {
        if (name != null) {
            w.writeName(getProperty(name));
        }
        w.writeNumber(value);
    }

    @Override
    public void writeProperty(String name, float value) throws Exception {
        if (name != null) {
            w.writeName(getProperty(name));
        }
        w.writeNumber(value);
    }

    @Override
    public void writeProperty(String name, double value) throws Exception {
        if (name != null) {
            w.writeName(getProperty(name));
        }
        w.writeNumber(value);
    }

    @Override
    public void writeNullProperty(String name) throws Exception {
        // NOP
    }

    @Override
    public void writeStartObject(String name) throws Exception {
        if (name != null) {
            w.writeName(getProperty(name));
        }
        w.writeStartObject();
    }

    @Override
    public void writeCloseObject() throws Exception {
        w.writeEndObject();
    }

    @Override
    public void writeStartArray(String name) throws Exception {
        if (name != null) {
            w.writeName(getProperty(name));
        }
        w.writeStartArray();
    }

    @Override
    public void writeCloseArray() throws Exception {
        w.writeEndArray();
    }

    private SerializableString getProperty(String name) {
        return propertyNameCache.computeIfAbsent(name, __ -> new SerializedString(name));
    }

    protected void writeHeader(SerializedString layername) throws IOException {
        w.writeStartObject();
        w.writeName(Strings.INDEX);
        w.writeStartObject();
        w.writeName(Strings._INDEX);
        w.writeString(layername);
        w.writeEndObject();
        w.writeEndObject();
    }

    @Override
    public void end(boolean timeStamp, List<Link> links, int numberReturned) throws Exception {
        // NOP
    }

    @Override
    public void writeTimeStamp() throws Exception {
        // NOP
    }

    @Override
    public void writeLinks(List<Link> links) throws Exception {
        // NOP
    }

    @Override
    public void writeNumberReturned(int numberReturned) throws Exception {
        // NOP
    }

}
