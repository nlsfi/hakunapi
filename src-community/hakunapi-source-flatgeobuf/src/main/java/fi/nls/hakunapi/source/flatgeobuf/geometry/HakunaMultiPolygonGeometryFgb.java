package fi.nls.hakunapi.source.flatgeobuf.geometry;

import org.locationtech.jts.geom.CoordinateSequence;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.impl.PackedCoordinateSequence;
import org.wololo.flatgeobuf.generated.Geometry;

import com.google.flatbuffers.DoubleVector;
import com.google.flatbuffers.IntVector;

import fi.nls.hakunapi.core.GeometryWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometry;
import fi.nls.hakunapi.core.geom.HakunaGeometryFactory;
import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;

public class HakunaMultiPolygonGeometryFgb implements HakunaGeometry {

    private final int srid;
    private final Geometry g;
    private final Geometry part;
    private final IntVector ends;
    private final DoubleVector xy;

    public HakunaMultiPolygonGeometryFgb(int srid, Geometry g) {
        this.srid = srid;
        this.g = g;
        this.part = new Geometry();
        this.ends = new IntVector();
        this.xy = new DoubleVector();
    }

    @Override
    public byte[] toEWKB() {
        return new HakunaGeometryJTS(toJTSGeometry()).toEWKB();
    }

    @Override
    public void write(GeometryWriter writer) throws Exception {
        int numPolygons = g.partsLength();

        writer.init(HakunaGeometryType.MULTIPOLYGON, srid, 2);

        writer.startRing();
        // MultiPolygons always use parts array - each part is a sub-geometry (polygon)
        for (int p = 0; p < numPolygons; p++) {
            g.parts(part, p);
            writePolygonFromGeometry(writer, part);
        }
        writer.endRing();

        writer.end();
    }

    private void writePolygonFromGeometry(GeometryWriter writer, Geometry geom) throws Exception {
        boolean hasEnds = geom.endsVector(ends) != null;
        geom.xyVector(xy);

        writer.startRing();

        if (!hasEnds) {
            // Single ring
            writer.startRing();
            for (int i = 0, n = xy.length(); i < n;) {
                writer.writeCoordinate(xy.get(i++), xy.get(i++));
            }
            writer.endRing();
        } else {
            int i = 0;
            for (int ring = 0, n = ends.length(); ring < n; ring++) {
                int endCoord = ends.get(ring) * 2;
                writer.startRing();
                for (; i < endCoord;) {
                    writer.writeCoordinate(xy.get(i++), xy.get(i++));
                }
                writer.endRing();
            }
        }

        writer.endRing();
    }

    @Override
    public org.locationtech.jts.geom.Geometry toJTSGeometry() {
        org.locationtech.jts.geom.Geometry geometry = deserializeGeometry();
        geometry.setSRID(srid);
        return geometry;
    }

    private org.locationtech.jts.geom.Geometry deserializeGeometry() {
        int partsLength = g.partsLength();

        // MultiPolygons always use parts array - no flat representation exists
        if (partsLength == 0) {
            // Empty MultiPolygon
            return HakunaGeometryFactory.GF.createMultiPolygon(new Polygon[0]);
        }

        // Each part is a polygon
        Polygon[] polygons = new Polygon[partsLength];
        for (int p = 0; p < partsLength; p++) {
            g.parts(part, p);
            polygons[p] = deserializePolygonFromGeometry(part);
        }

        return HakunaGeometryFactory.GF.createMultiPolygon(polygons);
    }

    private Polygon deserializePolygonFromGeometry(Geometry geom) {
        int endsLength = geom.endsLength();

        LinearRing shell;
        if (endsLength == 0) {
            shell = HakunaGeometryFactory.GF.createLinearRing(deserializeCoordinateSeq(geom, 0, geom.xyLength()));
        } else {
            int e = (int) geom.ends(0) * 2;
            shell = HakunaGeometryFactory.GF.createLinearRing(deserializeCoordinateSeq(geom, 0, e));
        }

        LinearRing[] holes = null;
        if (endsLength > 1) {
            holes = new LinearRing[endsLength - 1];
            int s = (int) geom.ends(0) * 2;
            for (int i = 1; i < endsLength; i++) {
                int e = (int) geom.ends(i) * 2;
                holes[i - 1] = HakunaGeometryFactory.GF.createLinearRing(deserializeCoordinateSeq(geom, s, e - s));
                s = e;
            }
        }
        return HakunaGeometryFactory.GF.createPolygon(shell, holes);
    }

    private static CoordinateSequence deserializeCoordinateSeq(Geometry geom, int off, int len) {
        double[] coords = new double[len];
        for (int i = 0; i < len; i++) {
            coords[i] = geom.xy(off + i);
        }
        return new PackedCoordinateSequence.Double(coords, 2, 0);
    }

}
