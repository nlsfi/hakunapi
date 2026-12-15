package fi.nls.hakunapi.proj.jhe;

/**
 * The same projections as JHeProjectionTransformerFactory, computed with the direct
 * inverse series and Clenshaw summation (EUREFFINSeries).
 */
public class JHeSeriesProjectionTransformerFactory extends JHeProjectionTransformerFactoryBase {

    private static final JHeStages STAGES = new JHeStages(JHeSeriesAlgorithm.INSTANCE);

    public JHeSeriesProjectionTransformerFactory() {
        super(STAGES);
    }

}
