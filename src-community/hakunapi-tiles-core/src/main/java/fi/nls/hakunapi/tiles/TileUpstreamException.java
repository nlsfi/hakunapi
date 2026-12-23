package fi.nls.hakunapi.tiles;

/**
 * Thrown by a tile source whose upstream failed. The tile operations answer with {@link #getStatus()} (e.g. 502,
 * 504, 429) and a fixed description; the message is only logged, never sent to the client.
 */
public class TileUpstreamException extends Exception {

    private static final long serialVersionUID = 1L;

    private final int status;
    private final Long retryAfterSeconds;

    public TileUpstreamException(int status, String message) {
        this(status, message, null, null);
    }

    /** {@code retryAfterSeconds}: sent as {@code Retry-After}, null for none. */
    public TileUpstreamException(int status, String message, Long retryAfterSeconds, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public int getStatus() {
        return status;
    }

    public Long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

}
