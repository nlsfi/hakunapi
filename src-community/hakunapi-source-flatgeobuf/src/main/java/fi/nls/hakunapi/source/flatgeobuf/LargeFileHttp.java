package fi.nls.hakunapi.source.flatgeobuf;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.lang.foreign.MemorySegment;
import java.net.URL;

public class LargeFileHttp implements LargeFile {

    private static final int PAGE_SIZE = 1024 * 1024; // 1MB pages

    private final URL url;
    private final String urlString;
    private final int lastPageIndex;
    private final long fileSize;

    public LargeFileHttp(URL url) throws IOException {
        this.url = url;
        this.urlString = url.toString();
        this.fileSize = getFileSize(url);
        int numPages = (int) (fileSize / PAGE_SIZE);
        if (numPages * PAGE_SIZE != fileSize) {
            numPages++;
        }
        this.lastPageIndex = numPages - 1;
    }

    private static long getFileSize(URL url) {
        try {
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            c.setRequestMethod("HEAD");
            return c.getContentLengthLong();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static byte[] getHttpBytes(URL url, long offset, int len) {
        try {
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            c.setRequestMethod("GET");
            String bytes = String.format("bytes=%d-%d", offset, offset + len - 1);
            c.setRequestProperty("Range", bytes);
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[len];
                in.readNBytes(buf, 0, len);
                return buf;
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private MemorySegment loadPage(int pageIndex) {
        return HttpPageCache.getOrLoad(urlString, pageIndex, this::fetchPageSync);
    }

    private MemorySegment fetchPageSync(int pageIndex) {
        int size = (pageIndex == lastPageIndex)
                ? (int) (fileSize - (long) pageIndex * PAGE_SIZE)
                : PAGE_SIZE;
        byte[] arr = getHttpBytes(url, (long) pageIndex * PAGE_SIZE, size);
        return MemorySegment.ofArray(arr).asReadOnly();
    }

    @Override
    public int getInt(long offset) {
        int pageIndex = (int) (offset >>> 20);
        int pageOffset = (int) (offset & 0xFFFFF);
        if (pageOffset > PAGE_SIZE - Integer.BYTES) {
            // Value straddles two pages
            MutableLong pos = new MutableLong();
            return getBytes(offset, Integer.BYTES, pos).get(FlatBuffers.INT, pos.v);
        }
        return loadPage(pageIndex).get(FlatBuffers.INT, pageOffset);
    }

    @Override
    public long getLong(long offset) {
        int pageIndex = (int) (offset >>> 20);
        int pageOffset = (int) (offset & 0xFFFFF);
        if (pageOffset > PAGE_SIZE - Long.BYTES) {
            // Value straddles two pages
            MutableLong pos = new MutableLong();
            return getBytes(offset, Long.BYTES, pos).get(FlatBuffers.LONG, pos.v);
        }
        return loadPage(pageIndex).get(FlatBuffers.LONG, pageOffset);
    }

    @Override
    public double getDouble(long offset) {
        int pageIndex = (int) (offset >>> 20);
        int pageOffset = (int) (offset & 0xFFFFF);
        if (pageOffset > PAGE_SIZE - Double.BYTES) {
            // Value straddles two pages
            MutableLong pos = new MutableLong();
            return getBytes(offset, Double.BYTES, pos).get(FlatBuffers.DOUBLE, pos.v);
        }
        return loadPage(pageIndex).get(FlatBuffers.DOUBLE, pageOffset);
    }

    @Override
    public void close() {
        // Don't invalidate shared cache on close - other requests may be using it
    }

    @Override
    public long getSize() {
        return fileSize;
    }

    @Override
    public MemorySegment getBytes(long offset, int len, MutableLong posOut) {
        int startPage = (int) (offset >>> 20);
        // Page of the last byte read, len == 0 gives startPage - 1
        int endPage = (int) ((offset + len - 1) >>> 20);
        int off = (int) (offset & 0xFFFFF);

        if (endPage <= startPage) {
            posOut.v = off;
            return loadPage(startPage);
        }

        // Cross-page read - need to allocate a new segment
        MemorySegment seg = MemorySegment.ofArray(new byte[len]);

        // First page
        int firstPageBytes = PAGE_SIZE - off;
        MemorySegment.copy(loadPage(startPage), off, seg, 0, firstPageBytes);
        int segOff = firstPageBytes;

        // Full pages
        for (int pageIdx = startPage + 1; pageIdx < endPage; pageIdx++) {
            MemorySegment.copy(loadPage(pageIdx), 0, seg, segOff, PAGE_SIZE);
            segOff += PAGE_SIZE;
        }

        // Last page
        MemorySegment.copy(loadPage(endPage), 0, seg, segOff, len - segOff);

        posOut.v = 0;
        return seg;
    }

}
