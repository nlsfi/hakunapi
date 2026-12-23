package fi.nls.hakunapi.simple.postgis;

import fi.nls.hakunapi.core.property.HakunaProperty;

public class SQLUtil {
    
    public static String toSQL(HakunaProperty prop) {
        return toSQL(prop.getTable(), prop.getColumn());
    }
    
    public static String toSQL(String table, String column) {
        if (table == null || table.isEmpty()) {
            return quote(column);
        }
        return quote(table) + '.' + quote(column);
    }

    public static String quote(String identifier) {
        return '"' + identifier.replace("\"", "\"\"") + '"';
    }

}
