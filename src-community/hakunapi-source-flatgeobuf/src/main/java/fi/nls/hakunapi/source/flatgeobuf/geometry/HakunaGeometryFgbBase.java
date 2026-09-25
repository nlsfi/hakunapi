package fi.nls.hakunapi.source.flatgeobuf.geometry;

import java.lang.foreign.MemorySegment;

import fi.nls.hakunapi.core.geom.HakunaGeometry;
import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;

/**
 * A reusable view of one feature's Geometry table, repointed with set() per feature.
 * Coordinates are read straight from the segment, so the view is only valid until
 * the next set().
 */
public abstract class HakunaGeometryFgbBase implements HakunaGeometry {

    protected final int srid;
    // Running envelope of envelopeIntersects(), see GeometryTable.envelopeIntersects()
    protected final double[] envelope = new double[4];
    protected MemorySegment seg;
    protected long geometry;

    protected HakunaGeometryFgbBase(int srid) {
        this.srid = srid;
    }

    public void set(MemorySegment seg, long geometry) {
        this.seg = seg;
        this.geometry = geometry;
    }

    /**
     * Does this geometry intersect the closed rectangle, as JTS intersects() would.
     * Reads the coordinates straight from the segment.
     */
    public abstract boolean intersectsRectangle(double minX, double minY, double maxX, double maxY);

    /**
     * Does the envelope of this geometry intersect the closed rectangle, as
     * toJTSGeometry().getEnvelopeInternal().intersects() would. Reads the
     * coordinates straight from the segment.
     */
    public abstract boolean envelopeIntersects(double minX, double minY, double maxX, double maxY);

    @Override
    public byte[] toEWKB() {
        return new HakunaGeometryJTS(toJTSGeometry()).toEWKB();
    }

    @Override
    public org.locationtech.jts.geom.Geometry toJTSGeometry() {
        org.locationtech.jts.geom.Geometry g = deserialize();
        g.setSRID(srid);
        return g;
    }

    protected abstract org.locationtech.jts.geom.Geometry deserialize();

}
