package fi.nls.hakunapi.simple.duckdb;

import java.sql.SQLTimeoutException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import fi.nls.hakunapi.simple.duckdb.capi.DuckDBConnection;

/**
 * The longest DuckDB may work on a query, the time a slow reader takes between rows not included. One
 * daemon thread interrupts the connections that run out of time.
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

    /** The time runs from here. Close the returned deadline before the connection */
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

        private final DuckDBConnection c;
        private long remaining = TimeUnit.SECONDS.toNanos(seconds);
        private long started;
        // null when the time is not running
        private ScheduledFuture<?> interrupt;

        private Deadline(DuckDBConnection c) {
            this.c = c;
            resume();
        }

        /** Call before DuckDB is asked for more */
        public void resume() {
            if (seconds == 0) {
                return;
            }
            started = System.nanoTime();
            interrupt = scheduler.scheduleWithFixedDelay(c::interrupt, Math.max(0, remaining),
                    TimeUnit.MILLISECONDS.toNanos(REPEAT_MS), TimeUnit.NANOSECONDS);
        }

        /** Call when DuckDB has answered */
        public void pause() {
            if (interrupt != null) {
                interrupt.cancel(false);
                interrupt = null;
                remaining -= System.nanoTime() - started;
            }
        }

        public boolean isExpired() {
            return seconds != 0 && remaining - (interrupt == null ? 0 : System.nanoTime() - started) <= 0;
        }

        public IllegalStateException exceeded(Exception cause) {
            return new IllegalStateException("Query exceeded duckdb.query_timeout of " + seconds + " s!",
                    new SQLTimeoutException(cause));
        }

        @Override
        public void close() {
            pause();
        }

    }

}
