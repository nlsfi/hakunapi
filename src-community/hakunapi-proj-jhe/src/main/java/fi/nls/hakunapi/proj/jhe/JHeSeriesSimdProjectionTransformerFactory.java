package fi.nls.hakunapi.proj.jhe;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import fi.nls.hakunapi.core.projection.ProjectionTransformer;

/**
 * The series algorithm evaluated over DoubleVector lanes. Needs --add-modules jdk.incubator.vector
 * at run time, as JHeSimdProjectionTransformerFactory does; the two scalar factories do not, and load
 * no class that refers to it.
 */
public class JHeSeriesSimdProjectionTransformerFactory extends JHeProjectionTransformerFactoryBase {

    private static final JHeStages STAGES = new JHeStages(JHeSeriesSimdAlgorithm.INSTANCE);
    private static final Map<Long, ProjectionTransformer> CACHE = new ConcurrentHashMap<>();

    public JHeSeriesSimdProjectionTransformerFactory() {
        super(STAGES, CACHE);
    }

}
