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
    protected Geometry deserialize() {
        return GeometryTable.toPolygon(seg, geometry);
    }

}
