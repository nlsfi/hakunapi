package fi.nls.hakunapi.proj.jhe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

import fi.nls.hakunapi.core.projection.ProjectionTransformer;
import fi.nls.hakunapi.core.projection.ProjectionTransformerFactory;

/**
 * Runs only in the second surefire execution of this module, without --add-modules
 * jdk.incubator.vector (see pom.xml). The absence check is what makes it a proof rather than
 * a test that happens to pass: with the module present it would fail, which is why the default
 * execution excludes this class. Nothing here may refer to a vector class either.
 */
public class JHeIsolationTest {

    @Test
    public void testNonVectorFactoriesWorkWithoutTheVectorModule() throws Exception {
        assertFalse("jdk.incubator.vector is in the module graph",
                ModuleLayer.boot().findModule("jdk.incubator.vector").isPresent());

        int n = 100;
        ProjectionTransformerFactory[] factories = {
                new JHeProjectionTransformerFactory(),
                new JHeSeriesProjectionTransformerFactory(),
        };
        for (ProjectionTransformerFactory factory : factories) {
            ProjectionTransformer transform = factory.getTransformer(4258, 3067);

            double[] block = new double[2 * n];
            for (int i = 0; i < n; i++) {
                block[2 * i] = 24.0 + 0.01 * i;
                block[2 * i + 1] = 60.0 + 0.01 * i;
            }
            double[] single = block.clone();
            transform.transformInPlace(block, 0, n);
            for (int i = 0; i < n; i++) {
                transform.transformInPlace(single, 2 * i, 1);
            }

            // EPSG:4258 (24, 60) is EPSG:3067 (332705.1789, 6655205.4835) in PROJ
            assertEquals(332705.1789, block[0], 1e-3);
            assertEquals(6655205.4835, block[1], 1e-3);
            for (int i = 0; i < 2 * n; i++) {
                assertEquals("block against single points at " + i, single[i], block[i], 0.0);
            }
        }
    }

}
