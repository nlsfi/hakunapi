package fi.nls.hakunapi.simple.servlet.jakarta;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Lets nothing through once abandoned. A writer is closed also after a failure, and some formats write the whole
 * document then (HTML, GeoPackage), or close the response: neither may happen to a result that is not whole.
 *
 * Use {@link #abandonUnlessWritten()} as the last resource of the try that has the writer, so it runs before the
 * writer is closed.
 */
public class AbandonableOutputStream extends FilterOutputStream {

    private boolean written;
    private boolean abandoned;

    public AbandonableOutputStream(OutputStream out) {
        super(out);
    }

    /** The writer has been given everything */
    public void setWritten() {
        written = true;
    }

    public void abandonUnlessWritten() {
        abandoned = !written;
    }

    @Override
    public void write(int b) throws IOException {
        if (!abandoned) {
            out.write(b);
        }
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
        if (!abandoned) {
            out.write(b, off, len);
        }
    }

    @Override
    public void flush() throws IOException {
        if (!abandoned) {
            out.flush();
        }
    }

    @Override
    public void close() throws IOException {
        if (!abandoned) {
            out.close();
        }
    }

}
