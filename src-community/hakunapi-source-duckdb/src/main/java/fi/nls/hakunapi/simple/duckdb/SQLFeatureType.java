package fi.nls.hakunapi.simple.duckdb;

import fi.nls.hakunapi.core.CaseInsensitiveStrategy;
import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBDatabase;

public class SQLFeatureType extends SimpleFeatureType {

    /**
     * Relation the queries run against. For DuckDB GeoParquet this is the table
     * alias the source assigns to {@code read_parquet(...)}.
     */
    private String primaryTable;

    /** Paths or globs of the backing GeoParquet file(s). */
    private String[] parquetPaths;

    /**
     * Name of the GeoParquet 1.1 covering bbox struct column, if present.
     * When set the BBOX filter emits a struct predicate for row-group pruning.
     */
    private String bboxColumn;

    /** Whether the rows can be told apart by {@code file_row_number}: one file, without a column of that name */
    private boolean rowNumbered;

    private DuckDBDatabase db;
    private QueryTimeout queryTimeout;
    private CaseInsensitiveStrategy caseInsensitiveStrategy;
    private boolean sourceWillProject;

    public String getPrimaryTable() {
        return primaryTable;
    }

    public void setPrimaryTable(String primaryTable) {
        this.primaryTable = primaryTable;
    }

    public String[] getParquetPaths() {
        return parquetPaths;
    }

    public void setParquetPaths(String[] parquetPaths) {
        this.parquetPaths = parquetPaths;
    }

    public String getBboxColumn() {
        return bboxColumn;
    }

    public void setBboxColumn(String bboxColumn) {
        this.bboxColumn = bboxColumn;
    }

    public boolean isRowNumbered() {
        return rowNumbered;
    }

    public void setRowNumbered(boolean rowNumbered) {
        this.rowNumbered = rowNumbered;
    }

    public DuckDBDatabase getDatabase() {
        return db;
    }

    public void setDatabase(DuckDBDatabase db) {
        this.db = db;
    }

    public void setQueryTimeout(QueryTimeout queryTimeout) {
        this.queryTimeout = queryTimeout;
    }

    @Override
    public FeatureProducer getFeatureProducer() {
        return new SimpleDuckDB(db, queryTimeout);
    }

    public CaseInsensitiveStrategy getCaseInsensitiveStrategy() {
        return caseInsensitiveStrategy;
    }

    public void setCaseInsensitiveStrategy(CaseInsensitiveStrategy caseInsensitiveStrategy) {
        this.caseInsensitiveStrategy = caseInsensitiveStrategy;
    }

    @Override
    public boolean isSourceWillProject() {
        return sourceWillProject;
    }

    public void setSourceShouldProject(boolean sourceWillProject) {
        this.sourceWillProject = sourceWillProject;
    }

}
