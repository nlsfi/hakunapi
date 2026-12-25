package fi.nls.hakunapi.simple.duckdb;

import java.sql.SQLException;
import java.sql.SQLTransientException;

public class QueryErrors {

    private QueryErrors() {
        // Block init
    }

    /**
     * DuckDB tells the kind of an error in its message only. Running out of memory passes when other queries end, so it
     * gets the JDBC type for that.
     */
    public static Exception typed(Exception e) {
        if (e instanceof SQLException && e.getMessage() != null && e.getMessage().startsWith("Out of Memory Error")) {
            return new SQLTransientException(e.getMessage(), e);
        }
        return e;
    }

}
