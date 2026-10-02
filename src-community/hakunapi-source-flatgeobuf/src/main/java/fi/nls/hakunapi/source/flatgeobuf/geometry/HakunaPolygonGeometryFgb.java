package fi.nls.hakunapi.source.flatgeobuf.geometry;

import java.lang.foreign.MemorySegment;

import org.locationtech.jts.geom.Geometry;

import fi.nls.hakunapi.core.GeometryWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;

public class HakunaPolygonGeometryFgb extends HakunaGeometryFgbBase {

    // The xy and ends vectors, looked up once per set() for every reader of the geometry
    private long xy;
    private long ends;

    public HakunaPolygonGeometryFgb(int srid) {
        super(srid);
    }

    @Override
    public void set(MemorySegment seg, long geometry) {
        super.set(seg, geometry);
        xy = geometry == 0 ? 0L : GeometryTable.vector(seg, geometry, GeometryTable.XY);
        ends = geometry == 0 ? 0L : GeometryTable.vector(seg, geometry, GeometryTable.ENDS);
    }

    @Override
    public void write(GeometryWriter writer) throws Exception {
        writer.init(HakunaGeometryType.POLYGON, srid, 2);
        GeometryTable.writePolygon(writer, seg, xy, ends);
        writer.end();
    }

    @Override
    public int getWKBLength() {
        return GeometryTable.polygonWKBLength(seg, xy, ends);
    }

    @Override
    public void toWKB(byte[] buf, int off) {
        GeometryTable.writePolygonWKB(seg, xy, ends, buf, off);
    }

    @Override
    public boolean intersectsRectangle(double minX, double minY, double maxX, double maxY) {
        return GeometryTable.polygonIntersects(seg, xy, ends, minX, minY, maxX, maxY);
    }

    @Override
    public boolean envelopeIntersects(double minX, double minY, double maxX, double maxY) {
        GeometryTable.clear(envelope);
        return GeometryTable.envelopeIntersects(seg, xy, ends, envelope, minX, minY, maxX, maxY);
    }

    @Override
    protected Geometry deserialize() {
        return GeometryTable.toPolygon(seg, xy, ends);
    }

}
