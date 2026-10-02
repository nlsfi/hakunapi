package fi.nls.hakunapi.source.flatgeobuf.geometry;

import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Polygon;

import fi.nls.hakunapi.core.GeometryWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometryFactory;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.source.flatgeobuf.FlatBuffers;

/**
 * A MultiPolygon always uses parts, each part a Polygon Geometry table
 */
public class HakunaMultiPolygonGeometryFgb extends HakunaGeometryFgbBase {

    public HakunaMultiPolygonGeometryFgb(int srid) {
        super(srid);
    }

    @Override
    public void write(GeometryWriter writer) throws Exception {
        writer.init(HakunaGeometryType.MULTIPOLYGON, srid, 2);
        writer.startRing();
        long parts = GeometryTable.vector(seg, geometry, GeometryTable.PARTS);
        if (parts != 0) {
            for (int i = 0, n = FlatBuffers.length(seg, parts); i < n; i++) {
                GeometryTable.writePolygon(writer, seg, GeometryTable.part(seg, parts, i));
            }
        }
        writer.endRing();
        writer.end();
    }

    @Override
    public int getWKBLength() {
        int len = GeometryTable.multiPolygonWKBHeaderLength();
        long parts = GeometryTable.vector(seg, geometry, GeometryTable.PARTS);
        if (parts != 0) {
            for (int i = 0, n = FlatBuffers.length(seg, parts); i < n; i++) {
                len += GeometryTable.polygonWKBLength(seg, GeometryTable.part(seg, parts, i));
            }
        }
        return len;
    }

    @Override
    public void toWKB(byte[] buf, int off) {
        long parts = GeometryTable.vector(seg, geometry, GeometryTable.PARTS);
        int n = parts == 0 ? 0 : FlatBuffers.length(seg, parts);
        off = GeometryTable.writeMultiPolygonWKBHeader(n, buf, off);
        for (int i = 0; i < n; i++) {
            off = GeometryTable.writePolygonWKB(seg, GeometryTable.part(seg, parts, i), buf, off);
        }
    }

    @Override
    public boolean intersectsRectangle(double minX, double minY, double maxX, double maxY) {
        long parts = GeometryTable.vector(seg, geometry, GeometryTable.PARTS);
        if (parts == 0) {
            return false;
        }
        for (int i = 0, n = FlatBuffers.length(seg, parts); i < n; i++) {
            if (GeometryTable.polygonIntersects(seg, GeometryTable.part(seg, parts, i), minX, minY, maxX, maxY)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean envelopeIntersects(double minX, double minY, double maxX, double maxY) {
        GeometryTable.clear(envelope);
        long parts = GeometryTable.vector(seg, geometry, GeometryTable.PARTS);
        if (parts == 0) {
            return false;
        }
        for (int i = 0, n = FlatBuffers.length(seg, parts); i < n; i++) {
            if (GeometryTable.envelopeIntersects(seg, GeometryTable.part(seg, parts, i), envelope, minX, minY, maxX, maxY)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected Geometry deserialize() {
        long parts = GeometryTable.vector(seg, geometry, GeometryTable.PARTS);
        int n = parts == 0 ? 0 : FlatBuffers.length(seg, parts);
        Polygon[] polygons = new Polygon[n];
        for (int i = 0; i < n; i++) {
            polygons[i] = GeometryTable.toPolygon(seg, GeometryTable.part(seg, parts, i));
        }
        return HakunaGeometryFactory.GF.createMultiPolygon(polygons);
    }

}
