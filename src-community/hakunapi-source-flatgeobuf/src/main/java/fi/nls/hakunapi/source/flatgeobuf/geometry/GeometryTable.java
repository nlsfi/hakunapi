package fi.nls.hakunapi.source.flatgeobuf.geometry;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;

import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.impl.PackedCoordinateSequence;

import fi.nls.hakunapi.core.GeometryWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometryFactory;
import fi.nls.hakunapi.source.flatgeobuf.FlatBuffers;

/**
 * Reads the Geometry table of the FlatGeobuf spec, see
 * https://github.com/flatgeobuf/flatgeobuf/blob/master/src/fbs/feature.fbs
 *
 * ends holds the end of each ring as an exclusive index into the xy pairs. Without
 * ends the whole xy vector is one ring.
 */
public final class GeometryTable {

    // Geometry vtable slots
    public static final int ENDS = 4;
    public static final int XY = 6;
    public static final int PARTS = 18;

    // ISO WKB type codes, written little-endian like the xy they are copied from
    public static final int WKB_POLYGON = 3;
    public static final int WKB_MULTIPOLYGON = 6;
    // Byte order + type + count
    private static final int WKB_HEADER_LEN = 1 + 4 + 4;

    private static final VarHandle INT_LE = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);

    private GeometryTable() {}

    /**
     * @return position of the vector field (its length), or 0 if absent
     */
    public static long vector(MemorySegment seg, long geometry, int slot) {
        long p = FlatBuffers.field(seg, geometry, slot);
        return p == 0 ? 0L : FlatBuffers.indirect(seg, p);
    }

    /**
     * @return position of the i:th part's Geometry table
     */
    public static long part(MemorySegment seg, long parts, int i) {
        return FlatBuffers.indirect(seg, parts + 4 + 4L * i);
    }

    public static void writePolygon(GeometryWriter writer, MemorySegment seg, long geometry) throws Exception {
        writePolygon(writer, seg, vector(seg, geometry, XY), vector(seg, geometry, ENDS));
    }

    /**
     * @param xy the Polygon's xy vector, 0 if absent
     * @param ends its ends vector, 0 if absent
     */
    public static void writePolygon(GeometryWriter writer, MemorySegment seg, long xy, long ends) throws Exception {
        writer.startRing();
        if (xy != 0) {
            long coords = xy + 4;
            if (ends == 0) {
                writeRing(writer, seg, coords, FlatBuffers.length(seg, xy) / 2);
            } else {
                int start = 0;
                for (int ring = 0, n = FlatBuffers.length(seg, ends); ring < n; ring++) {
                    int end = seg.get(FlatBuffers.INT, ends + 4 + 4L * ring);
                    writeRing(writer, seg, coords + 16L * start, end - start);
                    start = end;
                }
            }
        }
        writer.endRing();
    }

    /**
     * @return length of the Polygon at geometry as XY ISO WKB, rings as toPolygon() reads them
     */
    public static int polygonWKBLength(MemorySegment seg, long geometry) {
        return polygonWKBLength(seg, vector(seg, geometry, XY), vector(seg, geometry, ENDS));
    }

    /**
     * @param xy the Polygon's xy vector, 0 if absent
     * @param ends its ends vector, 0 if absent
     */
    public static int polygonWKBLength(MemorySegment seg, long xy, long ends) {
        if (xy == 0) {
            return WKB_HEADER_LEN;
        }
        int numRings = ends == 0 ? 0 : FlatBuffers.length(seg, ends);
        // Without ends the whole xy vector is one ring
        return WKB_HEADER_LEN + 4 * Math.max(numRings, 1) + 8 * FlatBuffers.length(seg, xy);
    }

    /**
     * Writes the Polygon at geometry as little-endian XY ISO WKB, each ring's
     * points copied as they are: FlatGeobuf xy has the layout of WKB points
     *
     * @return position in buf after the polygon
     */
    public static int writePolygonWKB(MemorySegment seg, long geometry, byte[] buf, int off) {
        return writePolygonWKB(seg, vector(seg, geometry, XY), vector(seg, geometry, ENDS), buf, off);
    }

    /**
     * @param xy the Polygon's xy vector, 0 if absent
     * @param ends its ends vector, 0 if absent
     */
    public static int writePolygonWKB(MemorySegment seg, long xy, long ends, byte[] buf, int off) {
        buf[off] = 1;
        INT_LE.set(buf, off + 1, WKB_POLYGON);
        if (xy == 0) {
            INT_LE.set(buf, off + 5, 0);
            return off + WKB_HEADER_LEN;
        }
        long coords = xy + 4;
        int numRings = ends == 0 ? 0 : FlatBuffers.length(seg, ends);
        int p = off + WKB_HEADER_LEN;
        if (numRings == 0) {
            INT_LE.set(buf, off + 5, 1);
            return writeRingWKB(seg, coords, FlatBuffers.length(seg, xy) / 2, buf, p);
        }
        INT_LE.set(buf, off + 5, numRings);
        int start = 0;
        for (int ring = 0; ring < numRings; ring++) {
            int end = seg.get(FlatBuffers.INT, ends + 4 + 4L * ring);
            p = writeRingWKB(seg, coords + 16L * start, end - start, buf, p);
            start = end;
        }
        return p;
    }

    /**
     * Writes the header of a MultiPolygon of n parts, the parts follow as Polygons
     *
     * @return position in buf after the header
     */
    public static int writeMultiPolygonWKBHeader(int n, byte[] buf, int off) {
        buf[off] = 1;
        INT_LE.set(buf, off + 1, WKB_MULTIPOLYGON);
        INT_LE.set(buf, off + 5, n);
        return off + WKB_HEADER_LEN;
    }

    public static int multiPolygonWKBHeaderLength() {
        return WKB_HEADER_LEN;
    }

    private static int writeRingWKB(MemorySegment seg, long p, int numCoords, byte[] buf, int off) {
        INT_LE.set(buf, off, numCoords);
        off += 4;
        MemorySegment.copy(seg, ValueLayout.JAVA_BYTE, p, buf, off, 16 * numCoords);
        return off + 16 * numCoords;
    }

    private static void writeRing(GeometryWriter writer, MemorySegment seg, long p, int numCoords) throws Exception {
        writer.startRing();
        for (long end = p + 16L * numCoords; p < end; p += 16) {
            writer.writeCoordinate(seg.get(FlatBuffers.DOUBLE, p), seg.get(FlatBuffers.DOUBLE, p + 8));
        }
        writer.endRing();
    }

    /**
     * Does the Polygon at geometry intersect the closed rectangle, as JTS
     * intersects() would (touching counts). One pass over the coordinates, no
     * objects: a ring segment meeting the rectangle means yes, otherwise the
     * rectangle is either wholly inside the polygon or wholly outside it, and an
     * even-odd crossing count of one corner over all rings (holes included) tells
     * which.
     */
    public static boolean polygonIntersects(MemorySegment seg, long geometry, double minX, double minY, double maxX, double maxY) {
        return polygonIntersects(seg, vector(seg, geometry, XY), vector(seg, geometry, ENDS), minX, minY, maxX, maxY);
    }

    /**
     * @param xy the Polygon's xy vector, 0 if absent
     * @param ends its ends vector, 0 if absent
     */
    public static boolean polygonIntersects(MemorySegment seg, long xy, long ends, double minX, double minY, double maxX, double maxY) {
        if (xy == 0) {
            return false;
        }
        long coords = xy + 4;
        int numCoords = FlatBuffers.length(seg, xy) / 2;
        int numRings = ends == 0 ? 1 : FlatBuffers.length(seg, ends);
        boolean inside = false;
        int start = 0;
        for (int ring = 0; ring < numRings; ring++) {
            int end = ends == 0 ? numCoords : seg.get(FlatBuffers.INT, ends + 4 + 4L * ring);
            if (end > start) {
                long p = coords + 16L * start;
                long last = coords + 16L * (end - 1);
                // Start from the last vertex so that the ring is closed even if the file does not repeat the first one
                double x0 = seg.get(FlatBuffers.DOUBLE, last);
                double y0 = seg.get(FlatBuffers.DOUBLE, last + 8);
                for (; p <= last; p += 16) {
                    double x1 = seg.get(FlatBuffers.DOUBLE, p);
                    double y1 = seg.get(FlatBuffers.DOUBLE, p + 8);
                    if (segmentIntersects(x0, y0, x1, y1, minX, minY, maxX, maxY)) {
                        return true;
                    }
                    // Ray from (minX, minY) towards +x
                    if ((y0 > minY) != (y1 > minY) && minX < x0 + (minY - y0) * (x1 - x0) / (y1 - y0)) {
                        inside = !inside;
                    }
                    x0 = x1;
                    y0 = y1;
                }
            }
            start = end;
        }
        return inside;
    }

    /**
     * Separating axis test of a segment and a closed rectangle: the bboxes overlap
     * and the line through the segment does not have all four corners strictly on
     * one side.
     */
    private static boolean segmentIntersects(double x0, double y0, double x1, double y1, double minX, double minY, double maxX, double maxY) {
        if (Math.max(x0, x1) < minX || Math.min(x0, x1) > maxX || Math.max(y0, y1) < minY || Math.min(y0, y1) > maxY) {
            return false;
        }
        double dx = x1 - x0;
        double dy = y1 - y0;
        double a = dx * (minY - y0) - dy * (minX - x0);
        double b = dx * (minY - y0) - dy * (maxX - x0);
        double c = dx * (maxY - y0) - dy * (minX - x0);
        double d = dx * (maxY - y0) - dy * (maxX - x0);
        return !(a > 0 && b > 0 && c > 0 && d > 0) && !(a < 0 && b < 0 && c < 0 && d < 0);
    }

    /**
     * Empties a running envelope [minX, minY, maxX, maxY], like a null JTS Envelope
     */
    public static void clear(double[] env) {
        env[0] = 0;
        env[1] = 0;
        env[2] = -1;
        env[3] = -1;
    }

    /**
     * Expands the running envelope env over the shell of the Polygon at geometry
     * (JTS takes a Polygon's envelope from its shell) and returns true as soon as
     * env intersects the closed rectangle: env only grows, so the rest of the
     * coordinates need not be read. NaN as in JTS Envelope.expandToInclude: a NaN
     * first coordinate gives an envelope that intersects everything, a later one
     * is ignored.
     */
    public static boolean envelopeIntersects(MemorySegment seg, long geometry, double[] env, double minX, double minY, double maxX, double maxY) {
        return envelopeIntersects(seg, vector(seg, geometry, XY), vector(seg, geometry, ENDS), env, minX, minY, maxX, maxY);
    }

    /**
     * @param xy the Polygon's xy vector, 0 if absent
     * @param ends its ends vector, 0 if absent
     */
    public static boolean envelopeIntersects(MemorySegment seg, long xy, long ends, double[] env, double minX, double minY, double maxX, double maxY) {
        if (xy == 0) {
            return false;
        }
        // Without ends the whole xy vector is the shell, as in toPolygon()
        int numCoords = ends == 0 || FlatBuffers.length(seg, ends) == 0
                ? FlatBuffers.length(seg, xy) / 2
                : seg.get(FlatBuffers.INT, ends + 4);
        double envMinX = env[0];
        double envMinY = env[1];
        double envMaxX = env[2];
        double envMaxY = env[3];
        for (long p = xy + 4, end = p + 16L * numCoords; p < end; p += 16) {
            double x = seg.get(FlatBuffers.DOUBLE, p);
            double y = seg.get(FlatBuffers.DOUBLE, p + 8);
            if (envMaxX < envMinX) {
                envMinX = envMaxX = x;
                envMinY = envMaxY = y;
            } else {
                if (x < envMinX) {
                    envMinX = x;
                }
                if (x > envMaxX) {
                    envMaxX = x;
                }
                if (y < envMinY) {
                    envMinY = y;
                }
                if (y > envMaxY) {
                    envMaxY = y;
                }
            }
            // As JTS Envelope.intersects
            if (!(minX > envMaxX || maxX < envMinX || minY > envMaxY || maxY < envMinY)) {
                return true;
            }
        }
        env[0] = envMinX;
        env[1] = envMinY;
        env[2] = envMaxX;
        env[3] = envMaxY;
        return false;
    }

    public static Polygon toPolygon(MemorySegment seg, long geometry) {
        return toPolygon(seg, vector(seg, geometry, XY), vector(seg, geometry, ENDS));
    }

    /**
     * @param xy the Polygon's xy vector, 0 if absent
     * @param ends its ends vector, 0 if absent
     */
    public static Polygon toPolygon(MemorySegment seg, long xy, long ends) {
        long coords = xy + 4;
        int numRings = ends == 0 ? 0 : FlatBuffers.length(seg, ends);

        if (numRings == 0) {
            int numCoords = xy == 0 ? 0 : FlatBuffers.length(seg, xy) / 2;
            return HakunaGeometryFactory.GF.createPolygon(toLinearRing(seg, coords, numCoords));
        }

        int start = 0;
        int end = seg.get(FlatBuffers.INT, ends + 4);
        LinearRing shell = toLinearRing(seg, coords, end);
        LinearRing[] holes = null;
        if (numRings > 1) {
            holes = new LinearRing[numRings - 1];
            for (int ring = 1; ring < numRings; ring++) {
                start = end;
                end = seg.get(FlatBuffers.INT, ends + 4 + 4L * ring);
                holes[ring - 1] = toLinearRing(seg, coords + 16L * start, end - start);
            }
        }
        return HakunaGeometryFactory.GF.createPolygon(shell, holes);
    }

    private static LinearRing toLinearRing(MemorySegment seg, long p, int numCoords) {
        double[] coords = new double[numCoords * 2];
        MemorySegment.copy(seg, FlatBuffers.DOUBLE, p, coords, 0, coords.length);
        return HakunaGeometryFactory.GF.createLinearRing(new PackedCoordinateSequence.Double(coords, 2, 0));
    }

}
