package fi.nls.hakunapi.proj.jhe;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import fi.nls.hakunapi.core.projection.ProjectionTransformer;

/**
 * The default: JHS-197 term by term, with the iterative inverse of EUREFFIN.
 */
public class JHeProjectionTransformerFactory extends JHeProjectionTransformerFactoryBase {

    private static final JHeStages STAGES = new JHeStages(JHeExactAlgorithm.INSTANCE);
    private static final Map<Long, ProjectionTransformer> CACHE = new ConcurrentHashMap<>();

    public JHeProjectionTransformerFactory() {
        super(STAGES, CACHE);
    }

}
