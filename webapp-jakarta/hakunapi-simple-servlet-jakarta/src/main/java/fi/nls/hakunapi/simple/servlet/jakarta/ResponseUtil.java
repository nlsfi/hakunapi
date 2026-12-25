package fi.nls.hakunapi.simple.servlet.jakarta;

import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.sql.SQLTransientException;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;

import fi.nls.hakunapi.core.schemas.FeaturesException;

public class ResponseUtil {

    private static final int RETRY_AFTER_SECONDS = 5;

    // PostgreSQL's driver has no exception types for these, only the SQLSTATE
    private static final String QUERY_CANCELED = "57014"; // statement_timeout
    private static final String INSUFFICIENT_RESOURCES = "53"; // class
    private static final String CANNOT_CONNECT_NOW = "57P03";

    public static Response exception(Status status, String message) {
        return Response
                .status(status)
                .entity(new FeaturesException(status.getStatusCode(), message))
                .type(MediaType.APPLICATION_JSON)
                .build();
    }

    /**
     * The answer to a failure of ours: 504 when a query ran out of time, 503 when trying again may help, otherwise 500.
     * The reason is for the log, it may have a file's address or a piece of SQL.
     */
    public static Response failure(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            String sqlState = t instanceof SQLException e && e.getSQLState() != null ? e.getSQLState() : "";
            if (t instanceof SQLTimeoutException || QUERY_CANCELED.equals(sqlState)) {
                return exception(Status.GATEWAY_TIMEOUT, "The query took too long");
            }
            if (t instanceof SQLTransientException || sqlState.startsWith(INSUFFICIENT_RESOURCES)
                    || CANNOT_CONNECT_NOW.equals(sqlState)) {
                return Response.fromResponse(exception(Status.SERVICE_UNAVAILABLE, "The service is overloaded, try again later"))
                        .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
                        .build();
            }
        }
        return exception(Status.INTERNAL_SERVER_ERROR, "Unexpected error occured");
    }

}
