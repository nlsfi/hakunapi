package fi.nls.hakunapi.gpkg.extension;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

import fi.nls.hakunapi.gpkg.GPKG;

public class RtreeIndexExtension extends GPKGExtension {

    public static final String EXTENSION_NAME = "gpkg_rtree_index";
    public static final String SCOPE = "write-only";
    public static final String DEFINITION = "https://www.geopackage.org/spec121/index.html#extension_rtree";

    // Quoted once here, the SQL below only places them
    private final String qTable;
    private final String qColumn;
    private final String qId;
    private final String qRtree;

    public RtreeIndexExtension(String tableName, String columnName, String idColumn) {
        super(Objects.requireNonNull(tableName), Objects.requireNonNull(columnName), EXTENSION_NAME, DEFINITION, SCOPE);
        this.qTable = GPKG.quote(tableName);
        this.qColumn = GPKG.quote(columnName);
        this.qId = GPKG.quote(Objects.requireNonNull(idColumn));
        this.qRtree = GPKG.quote(getRtreeName(tableName, columnName));
    }

    @Override
    public void createExtension(Connection c) throws SQLException {
        GPKG.insertExtension(c, this);
        createVirtualTable(c);
        load(c);
        createTriggers(c);
    }

    public static String getRtreeName(String tableName, String columnName) {
        return String.format("rtree_%s_%s", tableName, columnName);
    }

    private String qTriggerName(String suffix) {
        return GPKG.quote(getRtreeName(tableName, columnName) + suffix);
    }

    private void createVirtualTable(Connection c) throws SQLException {
        String sql = String.format("CREATE VIRTUAL TABLE %s USING rtree(id, minx, maxx, miny, maxy)",
                qRtree);
        execute(c, sql);
    }

    private void load(Connection c) throws SQLException {
        String sql = String.format("INSERT OR REPLACE INTO %s" +
                " SELECT %s, st_minx(%s), st_maxx(%s), st_miny(%s), st_maxy(%s) FROM %s",
                qRtree,
                qId, qColumn, qColumn, qColumn, qColumn, qTable);
        execute(c, sql);
    }

    private void createTriggers(Connection c) throws SQLException {
        createTriggerInsert(c);
        createTriggerUpdate1(c);
        createTriggerUpdate2(c);
        createTriggerUpdate3(c);
        createTriggerUpdate4(c);
        createTriggerDelete(c);
    }

    private void createTriggerInsert(Connection c) throws SQLException {
        /* Conditions: Insertion of non-empty geometry
           Actions   : Insert record into rtree */
        String sql = String.format("CREATE TRIGGER %s AFTER INSERT ON %s"
                + " WHEN (new.%s NOT NULL AND NOT ST_IsEmpty(NEW.%s))"
                + "BEGIN"
                + " INSERT OR REPLACE INTO %s VALUES ("
                + " NEW.%s,"
                + " ST_MinX(NEW.%s), ST_MaxX(NEW.%s),"
                + " ST_MinY(NEW.%s), ST_MaxY(NEW.%s)"
                + ");"
                + "END;",
                qTriggerName("_insert"), qTable,
                qColumn, qColumn,
                qRtree,
                qId,
                qColumn, qColumn,
                qColumn, qColumn);
        execute(c, sql);
    }

    private void createTriggerUpdate1(Connection c) throws SQLException {
        /* Conditions: Update of geometry column to non-empty geometry
                       No row ID change
           Actions   : Update record in rtree */
        String sql = String.format(""
                + "CREATE TRIGGER %s AFTER UPDATE OF %s ON %s\r\n"
                + "  WHEN OLD.%s = NEW.%s AND\r\n"
                + "       (NEW.%s NOTNULL AND NOT ST_IsEmpty(NEW.%s))\r\n"
                + "BEGIN\r\n"
                + "  INSERT OR REPLACE INTO %s VALUES (\r\n"
                + "    NEW.%s,\r\n"
                + "    ST_MinX(NEW.%s), ST_MaxX(NEW.%s),\r\n"
                + "    ST_MinY(NEW.%s), ST_MaxY(NEW.%s)\r\n"
                + "  );\r\n"
                + "END;",
                qTriggerName("_update1"), qColumn, qTable,
                qId, qId,
                qColumn, qColumn,
                qRtree,
                qId,
                qColumn, qColumn,
                qColumn, qColumn);
        execute(c, sql);
    }

    private void createTriggerUpdate2(Connection c) throws SQLException {
        /* Conditions: Update of geometry column to empty geometry
                       No row ID change
           Actions   : Remove record from rtree */
        String sql = String.format("CREATE TRIGGER %s AFTER UPDATE OF %s ON %s"
                + " WHEN OLD.%s = NEW.%s AND"
                + " (NEW.%s ISNULL OR ST_IsEmpty(NEW.%s))"
                + "BEGIN"
                + " DELETE FROM %s WHERE id = OLD.%s;"
                + "END;",
                qTriggerName("_update2"), qColumn, qTable,
                qId, qId,
                qColumn, qColumn,
                qRtree, qId);
        execute(c, sql);
    }

    private void createTriggerUpdate3(Connection c) throws SQLException {
        /* Conditions: Update of any column
                       Row ID change
                       Non-empty geometry
           Actions   : Remove record from rtree for old <i>
                       Insert record into rtree for new <i> */
        String sql = String.format("CREATE TRIGGER %s AFTER UPDATE ON %s"
                + " WHEN OLD.%s != NEW.%s AND"
                + " (NEW.%s NOTNULL AND NOT ST_IsEmpty(NEW.%s))"
                + "BEGIN"
                + " DELETE FROM %s WHERE id = OLD.%s;"
                + " INSERT OR REPLACE INTO %s VALUES ("
                + " NEW.%s,"
                + " ST_MinX(NEW.%s), ST_MaxX(NEW.%s),"
                + " ST_MinY(NEW.%s), ST_MaxY(NEW.%s)"
                + " );"
                + "END;",
                qTriggerName("_update3"), qTable,
                qId, qId,
                qColumn, qColumn,
                qRtree, qId,
                qRtree,
                qId,
                qColumn, qColumn,
                qColumn, qColumn);
        execute(c, sql);

    }

    private void createTriggerUpdate4(Connection c) throws SQLException {
        /* Conditions: Update of any column
                       Row ID change
                       Empty geometry
           Actions   : Remove record from rtree for old and new <i> */
        String sql = String.format("CREATE TRIGGER %s AFTER UPDATE ON %s"
                + " WHEN OLD.%s != NEW.%s AND"
                + " (NEW.%s ISNULL OR ST_IsEmpty(NEW.%s))"
                + "BEGIN"
                + "  DELETE FROM %s WHERE id IN (OLD.%s, NEW.%s);"
                + "END;",
                qTriggerName("_update4"), qTable,
                qId, qId,
                qColumn, qColumn,
                qRtree, qId, qId);
        execute(c, sql);
    }

    private void createTriggerDelete(Connection c) throws SQLException {
        /* Conditions: Row deleted
           Actions   : Remove record from rtree for old <i> */
        String sql = String.format("CREATE TRIGGER %s AFTER DELETE ON %s WHEN old.%s NOT NULL"
                + " BEGIN DELETE FROM %s WHERE id = OLD.%s; END;",
                qTriggerName("_delete"), qTable, qColumn,
                qRtree, qId);
        execute(c, sql);
    }

    private void execute(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

}
