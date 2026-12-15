package fi.nls.hakunapi.proj.jhe;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import fi.nls.hakunapi.core.projection.ProjectionTransformer;

/**
 * The same projections as JHeProjectionTransformerFactory, computed with the direct
 * inverse series and Clenshaw summation (EUREFFINSeries).
 */
public class JHeSeriesProjectionTransformerFactory extends JHeProjectionTransformerFactoryBase {

    private static final JHeStages STAGES = new JHeStages(JHeSeriesAlgorithm.INSTANCE);
    private static final Map<Long, ProjectionTransformer> CACHE = new ConcurrentHashMap<>();

    public JHeSeriesProjectionTransformerFactory() {
        super(STAGES, CACHE);
    }

}
