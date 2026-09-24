package fi.nls.hakunapi.source.flatgeobuf;

import java.lang.foreign.MemorySegment;
import java.nio.ByteOrder;

import org.locationtech.jts.geom.Envelope;

import fi.nls.hakunapi.source.flatgeobuf.FlatgeobufGeometryIndex.NodeFilter;
import jdk.incubator.vector.DoubleVector;
import jdk.incubator.vector.VectorMask;
import jdk.incubator.vector.VectorOperators;
import jdk.incubator.vector.VectorSpecies;

/**
 * Tests a node's (minX, minY, maxX, maxY) against the query in one 4-lane load and
 * two compares. Only loaded after FlatgeobufGeometryIndex has checked that the
 * incubator module is present.
 */
public class VectorNodeFilter implements NodeFilter {

    private static final VectorSpecies<Double> SPECIES = DoubleVector.SPECIES_256;
    // Lanes minX, minY
    private static final VectorMask<Double> MIN_LANES = VectorMask.fromLong(SPECIES, 0b0011);
    // Lanes maxX, maxY
    private static final VectorMask<Double> MAX_LANES = VectorMask.fromLong(SPECIES, 0b1100);

    private final DoubleVector max;
    private final DoubleVector min;

    public VectorNodeFilter(Envelope rect) {
        double minX = rect.getMinX();
        double minY = rect.getMinY();
        double maxX = rect.getMaxX();
        double maxY = rect.getMaxY();
        this.max = DoubleVector.fromArray(SPECIES, new double[] { maxX, maxY, maxX, maxY }, 0);
        this.min = DoubleVector.fromArray(SPECIES, new double[] { minX, minY, minX, minY }, 0);
    }

    /**
     * A 256-bit species the hardware does not have is emulated in Java, far slower
     * than the scalar test
     */
    public static boolean isSupported() {
        return DoubleVector.SPECIES_PREFERRED.vectorBitSize() >= SPECIES.vectorBitSize();
    }

    @Override
    public int test(MemorySegment seg, long pos) {
        DoubleVector node = DoubleVector.fromMemorySegment(SPECIES, seg, pos, ByteOrder.LITTLE_ENDIAN);
        VectorMask<Double> leMax = node.compare(VectorOperators.LE, max);
        VectorMask<Double> geMin = node.compare(VectorOperators.GE, min);
        // Intersects: node min <= query max and node max >= query min
        if (!leMax.or(MAX_LANES).and(geMin.or(MIN_LANES)).allTrue()) {
            return DISJOINT;
        }
        // Within: every node value inside [query min, query max]
        if (leMax.and(geMin).allTrue()) {
            return WITHIN;
        }
        return INTERSECTS;
    }

}
