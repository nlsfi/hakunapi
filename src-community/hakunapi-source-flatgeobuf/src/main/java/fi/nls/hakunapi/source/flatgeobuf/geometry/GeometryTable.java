package fi.nls.hakunapi.source.flatgeobuf.geometry;

import java.lang.foreign.MemorySegment;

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
        long xy = vector(seg, geometry, XY);
        long ends = vector(seg, geometry, ENDS);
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

    private static void writeRing(GeometryWriter writer, MemorySegment seg, long p, int numCoords) throws Exception {
        writer.startRing();
        for (long end = p + 16L * numCoords; p < end; p += 16) {
            writer.writeCoordinate(seg.get(FlatBuffers.DOUBLE, p), seg.get(FlatBuffers.DOUBLE, p + 8));
        }
        writer.endRing();
    }

    public static Polygon toPolygon(MemorySegment seg, long geometry) {
        long xy = vector(seg, geometry, XY);
        long ends = vector(seg, geometry, ENDS);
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
