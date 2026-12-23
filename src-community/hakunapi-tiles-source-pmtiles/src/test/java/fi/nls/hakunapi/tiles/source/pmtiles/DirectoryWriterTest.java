package fi.nls.hakunapi.tiles.source.pmtiles;

import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class DirectoryWriterTest {
    @Test
    public void refusesToEncodeDirectoryPastTheLimit() {
        // Four bytes per entry at minimum: one entry over the limit, however well it gzips.
        List<Directory.Entry> entries = Collections.nCopies((4 << 20) / 4 + 1, new Directory.Entry(0, 1, 0, 1));
        assertThrows(IOException.class, () -> DirectoryWriter.encode(entries, Compression.GZIP));
    }
}
