package fi.nls.hakunapi.tiles.source.pmtiles;

import static org.junit.Assert.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.zip.GZIPOutputStream;

import org.junit.Test;

public class PMTilesArchiveTest {

    @Test
    public void gzippedRootDirectoryInflatingPastTheLimitIsRefused() throws Exception {
        byte[] root = gzip(new byte[(4 << 20) + 1]);
        byte[] file = concat(header(root.length, Compression.GZIP), root);
        assertThrows(IOException.class, () -> PMTilesArchive.open(
                (offset, length) -> Arrays.copyOfRange(file, (int) offset, (int) offset + length)));
    }

    @Test
    public void rootDirectoryLengthPastTheLimitIsRefusedBeforeItIsFetched() throws Exception {
        byte[] header = header((4 << 20) + 1, Compression.NONE);
        assertThrows(IOException.class, () -> PMTilesArchive.open((offset, length) -> {
            if (offset != 0) {
                throw new AssertionError("fetched " + length + " bytes at " + offset);
            }
            return header;
        }));
    }

    private static byte[] header(long rootDirLength, byte internalCompression) {
        long leafDirs = PMTilesHeader.LENGTH + rootDirLength;
        return HeaderWriter.build(PMTilesHeader.LENGTH, rootDirLength,
                leafDirs, 0, leafDirs, 0, leafDirs, 0,
                0, 0, 0, true,
                internalCompression, Compression.NONE, (byte) 1, 0, 0,
                new int[4], new int[2], 0);
    }

    private static byte[] gzip(byte[] bytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(bytes);
        }
        return out.toByteArray();
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
