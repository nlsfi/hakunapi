package fi.nls.hakunapi.proj.jhe;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import fi.nls.hakunapi.core.projection.ProjectionTransformer;

/**
 * The series algorithm evaluated over DoubleVector lanes. Needs --add-modules jdk.incubator.vector
 * at run time; the other two factories do not, and load no class that refers to it.
 */
public class JHeVectorProjectionTransformerFactory extends JHeProjectionTransformerFactoryBase {

    private static final JHeStages STAGES = new JHeStages(JHeVectorAlgorithm.INSTANCE);
    private static final Map<Long, ProjectionTransformer> CACHE = new ConcurrentHashMap<>();

    public JHeVectorProjectionTransformerFactory() {
        super(STAGES, CACHE);
    }

}
