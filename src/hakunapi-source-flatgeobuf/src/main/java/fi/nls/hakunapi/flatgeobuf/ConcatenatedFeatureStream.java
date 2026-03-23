package fi.nls.hakunapi.flatgeobuf;

import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.ValueProvider;

public class ConcatenatedFeatureStream implements FeatureStream {

    private final Iterator<FeatureStream> streamIterator;
    private FeatureStream currentStream;
    private boolean hasBuffered;
    private int offset;

    public ConcatenatedFeatureStream(List<FeatureStream> streams, int offset) {
        this.streamIterator = streams.iterator();
        this.offset = offset;
        this.hasBuffered = false;
        try {
            advanceToNextStream();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public boolean hasNext() {
        try {
            if (hasBuffered) {
                return true;
            }
            while (currentStream != null) {
                if (currentStream.hasNext()) {
                    return true;
                }
                advanceToNextStream();
            }
            return false;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public ValueProvider next() {
        try {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            ValueProvider vp = currentStream.next();
            return vp;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private void advanceToNextStream() throws Exception {
        if (currentStream != null) {
            currentStream.close();
        }
        if (streamIterator.hasNext()) {
            currentStream = streamIterator.next();
            // Skip offset features in the first stream only
            if (offset > 0 && currentStream != null) {
                for (int i = 0; i < offset && currentStream.hasNext(); i++) {
                    currentStream.next();
                }
                offset = 0;
            }
        } else {
            currentStream = null;
        }
    }

    @Override
    public void close() throws Exception {
        if (currentStream != null) {
            currentStream.close();
        }
        // Close all remaining streams in the iterator
        while (streamIterator.hasNext()) {
            streamIterator.next().close();
        }
    }

}
