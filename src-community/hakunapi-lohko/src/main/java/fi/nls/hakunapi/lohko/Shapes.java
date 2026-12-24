package fi.nls.hakunapi.lohko;

import java.util.Arrays;

import fi.nls.hakunapi.core.GeometryWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;

/**
 * The geometries of a block: what they are, and their coordinates as whole steps of the last decimal, each ordinate as the
 * differences from the point before.
 */
final class Shapes implements GeometryWriter {

    private static final long[] POWERS = new long[16];
    static {
        POWERS[0] = 1;
        for (int i = 1; i < POWERS.length; i++) {
            POWERS[i] = POWERS[i - 1] * 10;
        }
    }

    final Bytes shapes = new Bytes(1024);
    /** x, y and, when the CRS has them, z and m. */
    final Bytes[] ordinates;
    int points;

    private final long scale;
    private final long[] before; // the point before, of the block
    private final long[] first; // of the ring
    private final long[] now;

    // The members of each level of the geometry being written, in the order the levels are opened
    private int[] members = new int[64];
    private int opened;
    private final int[] open = new int[4];
    private int depth;

    private HakunaGeometryType type;
    private int ringDepth; // of a ring that is closed, 0 = the geometry has none
    private boolean written;
    private boolean pointWritten;

    Shapes(int dimension, int decimals) {
        ordinates = new Bytes[dimension];
        for (int i = 0; i < dimension; i++) {
            ordinates[i] = new Bytes(4096);
        }
        before = new long[dimension];
        first = new long[dimension];
        now = new long[dimension];
        scale = POWERS[decimals];
    }

    /** Ends a feature: one that was not given a geometry has none. */
    void endFeature() {
        if (!written) {
            shapes.write(0);
        }
        written = false;
    }

    int coordinateBytes() {
        int n = 0;
        for (Bytes o : ordinates) {
            n += o.n;
        }
        return n;
    }

    void clear() {
        shapes.n = 0;
        for (Bytes o : ordinates) {
            o.n = 0;
        }
        Arrays.fill(before, 0);
        points = 0;
    }

    @Override
    public void init(HakunaGeometryType type, int srid, int dimension) {
        if (type == HakunaGeometryType.GEOMETRY || type == HakunaGeometryType.GEOMETRYCOLLECTION) {
            throw new IllegalArgumentException("Geometry type " + type + " is not supported");
        }
        if (written) {
            throw new IllegalStateException("A second geometry for a feature");
        }
        written = true;
        this.type = type;
        ringDepth = type == HakunaGeometryType.POLYGON ? 2 : type == HakunaGeometryType.MULTIPOLYGON ? 3 : 0;
        depth = 0;
        opened = 0;
    }

    @Override
    public void startRing() {
        if (depth > 0) {
            members[open[depth - 1]]++;
        }
        if (opened == members.length) {
            members = Arrays.copyOf(members, opened * 2);
        }
        open[depth++] = opened;
        members[opened++] = 0;
    }

    @Override
    public void endRing() {
        depth--;
        int n = members[open[depth]];
        if (depth + 1 == ringDepth && n > 1 && now[0] == first[0] && now[1] == first[1]) {
            // The last point is held until it is known not to be the closing one, which the reader puts back
            members[open[depth]]--;
        } else if (depth + 1 == ringDepth && n > 1) {
            add();
        }
    }

    @Override
    public void end() {
        if (type == HakunaGeometryType.POINT && opened == 0 && !pointWritten) {
            shapes.write(0); // POINT EMPTY
            return;
        }
        pointWritten = false;
        shapes.write(type.wkbType);
        for (int i = 0; i < opened; i++) {
            shapes.varint(members[i]);
        }
    }

    @Override
    public void writeCoordinate(double x, double y) {
        point(x, y, 0, 0);
    }

    @Override
    public void writeCoordinate(double x, double y, double z) {
        point(x, y, z, 0);
    }

    @Override
    public void writeCoordinate(double x, double y, double z, double m) {
        point(x, y, z, m);
    }

    private void point(double x, double y, double z, double m) {
        if (depth <= 1 && (type == HakunaGeometryType.POINT || type == HakunaGeometryType.MULTIPOINT)
                && Double.isNaN(x) && Double.isNaN(y)) {
            return; // How WKB tells POINT EMPTY
        }
        boolean ring = depth > 0 && depth == ringDepth;
        int n = depth > 0 ? members[open[depth - 1]]++ : 0;
        if (ring && n > 1) {
            add(); // the one before this was not the last
        }
        now[0] = steps(x);
        now[1] = steps(y);
        if (now.length > 2) {
            now[2] = steps(z);
        }
        if (now.length > 3) {
            now[3] = steps(m);
        }
        if (ring && n == 0) {
            System.arraycopy(now, 0, first, 0, now.length);
        }
        if (!ring || n == 0) {
            add();
        }
        pointWritten = depth == 0;
    }

    private void add() {
        for (int i = 0; i < now.length; i++) {
            ordinates[i].difference(now[i] - before[i]);
            before[i] = now[i];
        }
        points++;
    }

    /** Rounded as DToA rounds, so that the coordinate is the same as in GeoJSON. */
    private long steps(double v) {
        double a = Math.abs(v);
        if (!(a < 1e15 / scale * 1e3)) { // 2^63 is 9.2e18
            throw new IllegalArgumentException("Coordinate " + v + " cannot be written");
        }
        long whole = (long) a;
        long steps = whole * scale + (long) ((a - whole) * scale + 0.5);
        return v < 0 ? -steps : steps;
    }

}
