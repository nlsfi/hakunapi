package fi.nls.hakunapi.proj.jhe;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import fi.nls.hakunapi.core.projection.ProjectionTransformer;

/**
 * JHS-197 evaluated over DoubleVector lanes. Needs --add-modules jdk.incubator.vector at run time,
 * as JHeSeriesSimdProjectionTransformerFactory does; the two scalar factories do not, and load no
 * class that refers to it.
 */
public class JHeSimdProjectionTransformerFactory extends JHeProjectionTransformerFactoryBase {

    private static final JHeStages STAGES = new JHeStages(JHeSimdAlgorithm.INSTANCE);
    private static final Map<Long, ProjectionTransformer> CACHE = new ConcurrentHashMap<>();

    public JHeSimdProjectionTransformerFactory() {
        super(STAGES, CACHE);
    }

}
