package fi.nls.hakunapi.geojson.hakuna;

import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.core.GeometryWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;

/** Collects the bounds of what is written, so any geometry that can be written has them, also one with empty parts */
public class EnvelopeGeometryWriter implements GeometryWriter {

    private final Envelope envelope = new Envelope();

    /** @return the bounds of the last geometry, the same instance every time */
    public Envelope getEnvelope() {
        return envelope;
    }

    @Override
    public void init(HakunaGeometryType type, int srid, int dimension) {
        envelope.setToNull();
    }

    @Override
    public void end() {
        // NOP
    }

    @Override
    public void writeCoordinate(double x, double y) {
        // WKB has an empty point as NaN
        if (!Double.isNaN(x) && !Double.isNaN(y)) {
            envelope.expandToInclude(x, y);
        }
    }

    @Override
    public void writeCoordinate(double x, double y, double z) {
        writeCoordinate(x, y);
    }

    @Override
    public void writeCoordinate(double x, double y, double z, double m) {
        writeCoordinate(x, y);
    }

    @Override
    public void startRing() {
        // NOP
    }

    @Override
    public void endRing() {
        // NOP
    }

}
