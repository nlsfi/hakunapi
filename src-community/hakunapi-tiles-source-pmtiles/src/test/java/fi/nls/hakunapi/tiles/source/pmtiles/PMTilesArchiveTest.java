package fi.nls.hakunapi.tiles.source.pmtiles;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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

    @Test
    public void openWithAKnownRootDirectoryReadsOnlyTheTile() throws Exception {
        Path path = Paths.get("src/test/resources/test_fixture_1.pmtiles");
        try (FileRangeReader file = new FileRangeReader(path)) {
            PMTilesHeader header = PMTilesHeader.parse(file.readRange(0, PMTilesHeader.LENGTH));
            Directory root = Directory.parse(Compression.decode(header.internalCompression(),
                    file.readRange(header.rootDirOffset(), (int) header.rootDirLength())));
            List<Long> reads = new ArrayList<>();
            PMTilesArchive archive = PMTilesArchive.open((offset, length) -> {
                reads.add(offset);
                return file.readRange(offset, length);
            }, header, root);
            assertEquals(0, reads.size());

            byte[] tile = archive.getTile(0, 0, 0).get();
            assertEquals(1, reads.size());
            assertArrayEquals(PMTilesArchive.open(file).getTile(0, 0, 0).get(), tile);
        }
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
