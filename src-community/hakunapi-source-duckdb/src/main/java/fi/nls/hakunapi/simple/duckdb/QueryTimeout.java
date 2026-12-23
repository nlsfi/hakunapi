package fi.nls.hakunapi.simple.duckdb;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import fi.nls.hakunapi.simple.duckdb.capi.DuckDBConnection;

/**
 * The longest a query may take, counted from its start until it is closed, the time a slow reader
 * takes between rows included. One daemon thread interrupts the connections that run out of time.
 */
public class QueryTimeout implements AutoCloseable {

    // DuckDB forgets an interrupt when the next statement starts, so one is not enough
    private static final long REPEAT_MS = 100;

    private final int seconds;
    private final ScheduledThreadPoolExecutor scheduler;

    /** @param seconds 0 for no limit */
    public QueryTimeout(int seconds) {
        if (seconds < 0) {
            throw new IllegalArgumentException("duckdb.query_timeout must be 0 or more seconds!");
        }
        this.seconds = seconds;
        this.scheduler = new ScheduledThreadPoolExecutor(1,
                Thread.ofPlatform().daemon().name("duckdb-query-timeout").factory());
        scheduler.setRemoveOnCancelPolicy(true);
        // The webapp does not close its sources, and an idle thread would outlive an undeploy
        scheduler.setKeepAliveTime(10, TimeUnit.SECONDS);
        scheduler.allowCoreThreadTimeOut(true);
    }

    /** Close the returned deadline before the connection */
    public Deadline start(DuckDBConnection c) {
        return new Deadline(c);
    }

    protected int getPendingCount() {
        return scheduler.getQueue().size();
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
    }

    public class Deadline implements AutoCloseable {

        private final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        private final ScheduledFuture<?> interrupt;

        private Deadline(DuckDBConnection c) {
            this.interrupt = seconds == 0 ? null : scheduler.scheduleWithFixedDelay(c::interrupt,
                    TimeUnit.SECONDS.toMillis(seconds), REPEAT_MS, TimeUnit.MILLISECONDS);
        }

        public boolean isExpired() {
            return interrupt != null && System.nanoTime() - end >= 0;
        }

        public IllegalStateException exceeded(Exception cause) {
            return new IllegalStateException("Query exceeded duckdb.query_timeout of " + seconds + " s!", cause);
        }

        @Override
        public void close() {
            if (interrupt != null) {
                interrupt.cancel(false);
            }
        }

    }

}
