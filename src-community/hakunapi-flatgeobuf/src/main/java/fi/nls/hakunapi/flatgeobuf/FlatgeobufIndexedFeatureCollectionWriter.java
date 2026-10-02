package fi.nls.hakunapi.flatgeobuf;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.SRIDCode;

/**
 * Writes an indexed FlatGeobuf file: the features go to a temp file as they
 * arrive, with an item per feature (bbox, offset, length) to another. Once all
 * are written the items are sorted ({@link HilbertSort}), and the header, the
 * packed R-tree and the features in tree order go to the client
 * ({@link PackedRTreeWriter}). Nothing is sent before that, so an error thrown
 * while the features are written (a full temp disk, say) sends nothing. A source
 * that logs an error and ends its stream early still gets a complete file of
 * what it gave, as with every format.
 *
 * <p>The temp files are opened DELETE_ON_CLOSE and closed by {@link #close()}.
 */
public class FlatgeobufIndexedFeatureCollectionWriter extends FlatgeobufFeatureWriterBase implements FeatureCollectionWriter {

    private static final int ITEM_BUF = 64 * 1024 / FlatgeobufItem.LEN;

    private final Path dir;
    private final List<FileChannel> files = new ArrayList<>(4);
    private OutputStream out;
    private FileChannel features;
    private FileChannel items;
    private RecordWriter itemWriter;
    private FlatgeobufHeader header;
    private long numItems;
    // minX, minY, maxX, maxY of all features
    private final double[] extent = {
            Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY };
    private boolean closed;

    public FlatgeobufIndexedFeatureCollectionWriter(Path dir) {
        this.dir = dir;
    }

    @Override
    public void init(OutputStream out, SRIDCode srid) throws Exception {
        this.out = out;
        this.srid = srid;
        this.features = createTempFile();
        this.items = createTempFile();
        this.itemWriter = new RecordWriter(FlatgeobufItem.LEN, ITEM_BUF);
        itemWriter.reset(items, 0);
        this.fgb = new FlatgeobufEncoder(Channels.newOutputStream(features), true);
    }

    @Override
    public void startFeatureCollection(FeatureType ft, String layername) throws Exception {
        header = getHeader(ft, layername, 0L);
        fgb.start(header);
    }

    @Override
    public void startFeature(String fid) throws Exception {
        fgb.startFeature();
        writeId(fid);
    }

    @Override
    public void startFeature(long fid) throws Exception {
        fgb.startFeature();
        writeId(fid);
    }

    @Override
    public void startFeature(int fid) throws Exception {
        fgb.startFeature();
        writeId(fid);
    }

    @Override
    public void endFeature() throws Exception {
        fgb.endFeature();
        double minX = fgb.getMinX();
        double minY = fgb.getMinY();
        double maxX = fgb.getMaxX();
        double maxY = fgb.getMaxY();
        FlatgeobufItem.set(itemWriter.buf, itemWriter.next(), minX, minY, maxX, maxY, fgb.getFeatureOffset(), fgb.getFeatureLength());
        // The empty bbox of a feature without geometry changes nothing
        if (minX < extent[0]) {
            extent[0] = minX;
        }
        if (minY < extent[1]) {
            extent[1] = minY;
        }
        if (maxX > extent[2]) {
            extent[2] = maxX;
        }
        if (maxY > extent[3]) {
            extent[3] = maxY;
        }
        numItems++;
    }

    @Override
    public void endFeatureCollection() throws Exception {
        fgb.flush();
        itemWriter.flush();

        FlatgeobufEncoder headerEncoder = new FlatgeobufEncoder(out);
        if (numItems == 0) {
            headerEncoder.writeHeader(header.withIndex(0L, 0, null));
            headerEncoder.flush();
            return;
        }

        HilbertSort sort = new HilbertSort();
        FileChannel scratch = sort.needsScratch(numItems) ? createTempFile() : null;
        FileChannel sorted = sort.sort(items, scratch, numItems, extent);

        PackedRTreeWriter tree = new PackedRTreeWriter(numItems, PackedRTree.DEFAULT_NODE_SIZE);
        FileChannel nodes = createTempFile();
        tree.writeUpperLevels(sorted, nodes);

        // No feature has a geometry, there is no envelope
        double[] envelope = extent[0] <= extent[2] ? extent : null;
        headerEncoder.writeHeader(header.withIndex(numItems, PackedRTree.DEFAULT_NODE_SIZE, envelope));
        headerEncoder.flush();
        tree.writeIndex(sorted, nodes, out);
        tree.writeFeatures(sorted, features, out);
    }

    @Override
    public void close() throws Exception {
        if (closed) {
            return;
        }
        closed = true;
        for (FileChannel ch : files) {
            try {
                ch.close();
            } catch (IOException ignore) {
            }
        }
    }

    private FileChannel createTempFile() throws IOException {
        Path p = Files.createTempFile(dir, "hakunapi-", ".fgb.tmp");
        try {
            FileChannel ch = FileChannel.open(p, StandardOpenOption.READ, StandardOpenOption.WRITE, StandardOpenOption.DELETE_ON_CLOSE);
            files.add(ch);
            return ch;
        } catch (IOException e) {
            Files.deleteIfExists(p);
            throw e;
        }
    }

}
