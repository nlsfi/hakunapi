package fi.nls.hakunapi.tiles.servlet.jakarta;

import static org.junit.Assert.assertNotEquals;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import fi.nls.hakunapi.tiles.AcceleratedTilesets;
import fi.nls.hakunapi.tiles.TileLocator;

public class AcceleratedTileETagTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void etagFollowsTheArchiveVersion() throws Exception {
        Path file = folder.newFile().toPath();
        assertNotEquals(etag(file, new byte[1]), etag(file, new byte[2]));
    }

    private static String etag(Path file, byte[] archive) throws Exception {
        Files.write(file, archive);
        TileLocator locator = new TileLocator() {
            @Override
            public long find(int z, long x, long y) {
                return TileLocator.pack(0, 1);
            }

            @Override
            public String getMediaType() {
                return "application/vnd.mapbox-vector-tile";
            }

            @Override
            public String getContentEncoding() {
                return null;
            }
        };
        return new GetDatasetTileImpl()
                .range(new AcceleratedTilesets.Entry(locator, "/_tiles", file), "0", 0, 0, "max-age=3600", null)
                .getHeaderString("ETag");
    }
}
