package fi.nls.hakunapi.html;

import static org.junit.Assert.assertThrows;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.geom.HakunaGeometryDimension;
import freemarker.core.ParseException;

public class OutputFormatFactoryHTMLTest {

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    @Test
    public void brokenCollectionTemplateIsNotReplacedByTheBuiltInOne() throws Exception {
        Path template = dir.getRoot().toPath().resolve("featureCollection_roads.ftl");
        // Legacy escaping is a syntax error now that autoescaping is on
        Files.writeString(template, "${featureType.name?html}");
        OutputFormatHTML html = (OutputFormatHTML) new OutputFormatFactoryHTML()
                .create(Map.of("type", "html", "dir", dir.getRoot().getPath()));
        SimpleFeatureType roads = new SimpleFeatureType() {
            @Override
            public FeatureProducer getFeatureProducer() {
                return null;
            }
        };
        roads.setName("roads");
        FeatureCollectionWriter writer = html.getFeatureCollectionWriter();
        writer.init(new ByteArrayOutputStream(), new SRIDCode(84, false, true, HakunaGeometryDimension.XY));
        assertThrows(ParseException.class, () -> writer.startFeatureCollection(roads, "roads"));
    }

    @Test
    public void nonNumericTileOriginFailsAtStartup() {
        assertThrows(IllegalArgumentException.class, () -> new OutputFormatFactoryHTML()
                .create(Map.of("type", "html", "3067.tileOriginX", "west")));
    }

}
