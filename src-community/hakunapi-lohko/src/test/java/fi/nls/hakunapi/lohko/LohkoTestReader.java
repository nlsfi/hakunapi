package fi.nls.hakunapi.lohko;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.ObjectMapper;

/**
 * Reads the format as the README tells it, into what Jackson makes of the GeoJSON of the same features.
 */
final class LohkoTestReader {

    static final ObjectMapper JSON = new ObjectMapper();

    Map<String, Object> head;
    Map<String, Object> end;
    final List<Map<String, Object>> features = new ArrayList<>();
    /** Features, and the encoding and the nulls byte of each section of values, of each block. */
    final List<Integer> counts = new ArrayList<>();
    final List<List<Integer>> encodings = new ArrayList<>();
    final List<Boolean> nulls = new ArrayList<>();

    private ByteBuffer body;

    @SuppressWarnings("unchecked")
    LohkoTestReader(byte[] response) {
        ByteBuffer in = ByteBuffer.wrap(response).order(ByteOrder.LITTLE_ENDIAN);
        while (in.hasRemaining()) {
            if (end != null) {
                throw new IllegalStateException("Something after the end");
            }
            char kind = (char) in.get();
            byte[] b = new byte[in.getInt()];
            in.get(b);
            if (kind == 'H') {
                if (head != null) {
                    throw new IllegalStateException("Second head");
                }
                head = JSON.readValue(b, Map.class);
            } else if (kind == 'B') {
                body = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
                block();
            } else if (kind == 'E') {
                end = JSON.readValue(b, Map.class);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void block() {
        List<Map<String, String>> columns = (List<Map<String, String>>) head.get("columns");
        String axes = (String) head.get("axes");
        int count = body.getInt();
        int points = body.getInt();
        ByteBuffer[] sections = new ByteBuffer[2 + axes.length() + columns.size()];
        int at = 8 + 4 * sections.length;
        for (int i = 0; i < sections.length; i++) {
            while (at % 8 != 0) {
                zero(body.get(at++));
            }
            int len = body.getInt(8 + 4 * i);
            sections[i] = body.slice(at, len).order(ByteOrder.LITTLE_ENDIAN);
            at += len;
        }
        while (at % 8 != 0) {
            zero(body.get(at++));
        }
        equal(at, body.limit());

        counts.add(count);
        List<Integer> used = new ArrayList<>();
        encodings.add(used);
        List<Object> ids = values(sections[0], (String) head.get("id"), count, used);
        double scale = Math.pow(10, (Integer) head.get("decimals"));
        double[][] ordinates = new double[axes.length()][points];
        for (int o = 0; o < ordinates.length; o++) {
            ByteBuffer s = sections[2 + o];
            long sum = 0;
            for (int i = 0; i < points; i++) {
                sum += difference(s);
                ordinates[o][i] = sum / scale;
            }
            equal(0, s.remaining());
        }
        if (axes.startsWith("yx")) {
            double[] x = ordinates[0];
            ordinates[0] = ordinates[1];
            ordinates[1] = x;
        }
        List<List<Object>> values = new ArrayList<>();
        for (int c = 0; c < columns.size(); c++) {
            values.add(values(sections[2 + ordinates.length + c], columns.get(c).get("type"), count, used));
        }
        point = 0;
        for (int i = 0; i < count; i++) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("type", "Feature");
            f.put("id", ids.get(i));
            f.put("geometry", shape(sections[1], ordinates));
            Map<String, Object> properties = new LinkedHashMap<>();
            for (int c = 0; c < columns.size(); c++) {
                properties.put(columns.get(c).get("name"), values.get(c).get(i));
            }
            f.put("properties", properties);
            features.add(f);
        }
        equal(0, sections[1].remaining());
        equal(points, point);
    }

    private int point;

    private Object shape(ByteBuffer s, double[][] ordinates) {
        int type = (int) varint(s);
        if (type == 0) {
            return null;
        }
        String name = List.of("Point", "LineString", "Polygon", "MultiPoint", "MultiLineString", "MultiPolygon").get(type - 1);
        int levels = List.of(0, 1, 2, 1, 2, 3).get(type - 1);
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("type", name);
        g.put("coordinates", members(s, ordinates, levels, type == 3 || type == 6));
        return g;
    }

    private Object members(ByteBuffer s, double[][] ordinates, int levels, boolean area) {
        List<Object> list = new ArrayList<>();
        if (levels == 0) {
            for (double[] o : ordinates) {
                // As Jackson reads what GeoJSON has: an integer without decimals
                list.add(o[point]);
            }
            point++;
            return list;
        }
        int n = (int) varint(s);
        for (int i = 0; i < n; i++) {
            list.add(members(s, ordinates, levels - 1, area));
        }
        if (levels == 1 && area && n > 0) {
            list.add(list.get(0));
        }
        return list;
    }

    private List<Object> values(ByteBuffer s, String type, int count, List<Integer> used) {
        int encoding = s.get();
        used.add(encoding);
        int hasNulls = s.get();
        nulls.add(hasNulls == 1);
        equal(0, s.getShort());
        int texts = s.getInt();
        byte[] bitmap = new byte[hasNulls == 1 ? (count + 63) / 64 * 8 : 0];
        s.get(bitmap);
        List<Object> values = new ArrayList<>();
        if (type.equals("text") || type.equals("json")) {
            int[] which = new int[count];
            for (int i = 0; i < count; i++) {
                which[i] = encoding == 1 ? s.getShort() & 0xffff : i;
            }
            while (s.position() % 8 != 0) {
                zero(s.get());
            }
            byte[][] all = new byte[texts][];
            for (int i = 0; i < texts; i++) {
                all[i] = new byte[s.getInt()];
            }
            for (byte[] t : all) {
                s.get(t);
            }
            for (int i = 0; i < count; i++) {
                boolean isNull = isNull(bitmap, i);
                values.add(isNull ? null : type.equals("json") ? JSON.readValue(all[which[i]], Object.class)
                        : new String(all[which[i]], StandardCharsets.UTF_8));
            }
        } else {
            equal(0, texts);
            long id = 0;
            for (int i = 0; i < count; i++) {
                Object v;
                if (encoding == 2) {
                    v = id += difference(s);
                } else {
                    v = switch (type) {
                    case "bool" -> s.get() == 1;
                    case "i32" -> s.getInt();
                    case "i64" -> s.getLong();
                    case "f64" -> s.getDouble();
                    default -> throw new IllegalStateException(type);
                    };
                }
                values.add(isNull(bitmap, i) ? null : v);
            }
        }
        equal(0, s.remaining());
        return values;
    }

    private static boolean isNull(byte[] bitmap, int i) {
        return bitmap.length > 0 && (bitmap[i / 8] >> i % 8 & 1) == 1;
    }

    private static long varint(ByteBuffer b) {
        long v = 0;
        for (int shift = 0;; shift += 7) {
            byte x = b.get();
            v |= (x & 0x7FL) << shift;
            if (x >= 0) {
                return v;
            }
        }
    }

    private static long difference(ByteBuffer b) {
        long z = varint(b);
        return z >>> 1 ^ -(z & 1);
    }

    private static void zero(byte b) {
        equal(0, b);
    }

    private static void equal(int expected, int actual) {
        if (expected != actual) {
            throw new IllegalStateException("Expected " + expected + ", was " + actual);
        }
    }

}
