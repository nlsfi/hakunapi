package fi.nls.hakunapi.source.flatgeobuf.geometry;

import org.locationtech.jts.geom.Geometry;

import fi.nls.hakunapi.core.GeometryWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;

public class HakunaPolygonGeometryFgb extends HakunaGeometryFgbBase {

    public HakunaPolygonGeometryFgb(int srid) {
        super(srid);
    }

    @Override
    public void write(GeometryWriter writer) throws Exception {
        writer.init(HakunaGeometryType.POLYGON, srid, 2);
        GeometryTable.writePolygon(writer, seg, geometry);
        writer.end();
    }

    @Override
    public boolean intersectsRectangle(double minX, double minY, double maxX, double maxY) {
        return GeometryTable.polygonIntersects(seg, geometry, minX, minY, maxX, maxY);
    }

    @Override
    public boolean envelopeIntersects(double minX, double minY, double maxX, double maxY) {
        GeometryTable.clear(envelope);
        return GeometryTable.envelopeIntersects(seg, geometry, envelope, minX, minY, maxX, maxY);
    }

    @Override
    protected Geometry deserialize() {
        return GeometryTable.toPolygon(seg, geometry);
    }

}
