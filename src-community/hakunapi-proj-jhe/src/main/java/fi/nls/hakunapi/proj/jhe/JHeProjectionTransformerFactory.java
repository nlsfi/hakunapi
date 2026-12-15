package fi.nls.hakunapi.proj.jhe;

/**
 * The default: JHS-197 term by term, with the iterative inverse of EUREFFIN.
 */
public class JHeProjectionTransformerFactory extends JHeProjectionTransformerFactoryBase {

    private static final JHeStages STAGES = new JHeStages(JHeExactAlgorithm.INSTANCE);

    public JHeProjectionTransformerFactory() {
        super(STAGES);
    }

}
