package fi.nls.hakunapi.source.flatgeobuf;

import java.io.File;
import java.net.URL;
import java.nio.file.Path;

public class FlatgeobufTestUtil {

    public static Path getTestFile(String name) {
        URL url = FlatgeobufTestUtil.class.getClassLoader().getResource(name);
        if (url == null) {
            throw new RuntimeException("Test resource not found: " + name);
        }
        return new File(url.getFile()).toPath();
    }
}
