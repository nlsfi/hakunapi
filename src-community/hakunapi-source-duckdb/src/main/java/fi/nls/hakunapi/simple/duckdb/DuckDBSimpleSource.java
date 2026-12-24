package fi.nls.hakunapi.simple.duckdb;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import fi.nls.hakunapi.core.CaseInsensitiveStrategy;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.SimpleSource;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyNumberEnum;
import fi.nls.hakunapi.core.property.HakunaPropertyStatic;
import fi.nls.hakunapi.core.property.HakunaPropertyStringEnum;
import fi.nls.hakunapi.core.property.HakunaPropertyTransformed;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.core.property.HakunaPropertyWriter;
import fi.nls.hakunapi.core.property.HakunaPropertyWriters;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyInt;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyLong;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyString;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyUUID;
import fi.nls.hakunapi.core.transformer.ValueTransformer;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBConnection;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBDatabase;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBLibrary;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBResult;

/**
 * {@link SimpleSource} reading GeoParquet files through DuckDB + its {@code spatial} extension.
 *
 * <p>A collection's {@code table} property points at a parquet file path (or glob), or a comma
 * separated list of them; queries run against {@code read_parquet(...)}. DuckDB has no geometry catalog, so geometry SRID/type are
 * taken from config ({@code srid.storage}, {@code geometry.type}, {@code geometry.dim}). Column types
 * for non-geometry properties are probed via a {@code LIMIT 0} query.
 *
 * <p>DuckDB is used through its C API, from the libduckdb the system provides: {@code duckdb.library}
 * names the file, otherwise the platform's library name is looked up on the dynamic linker's path.
 */
public class DuckDBSimpleSource implements SimpleSource {

    public static final String DEFAULT_MEMORY_LIMIT = "1GB";
    /** Seconds; room for a large download, since the time a client reads counts too, but a stuck query is freed */
    public static final int DEFAULT_QUERY_TIMEOUT = 300;
    public static final String DEFAULT_BBOX_COLUMN = "bbox";
    private static final String[] S3_OPTIONS = { "key_id", "secret", "region", "endpoint", "url_style", "use_ssl" };

    /**
     * A column is not null when the schema says REQUIRED, or else its statistics count no nulls.
     * Writers commonly mark every column OPTIONAL - DuckDB does, even for a NOT NULL column.
     */
    public static final String NULLABILITY_STATS = "stats";
    /** A column is not null only when the schema says REQUIRED */
    public static final String NULLABILITY_SCHEMA = "schema";

    private DuckDBDatabase database;
    private QueryTimeout queryTimeout;

    @Override
    public String getType() {
        return "duckdb";
    }

    private synchronized DuckDBDatabase getDatabase(HakunaConfigParser cfg) throws SQLException {
        if (database == null) {
            String seconds = cfg.get("duckdb.query_timeout");
            queryTimeout = new QueryTimeout(seconds == null ? DEFAULT_QUERY_TIMEOUT : Integer.parseInt(seconds.trim()));
            DuckDBLibrary lib = new DuckDBLibrary(cfg.get("duckdb.library"));
            DuckDBDatabase db = new DuckDBDatabase(lib, getOptions(cfg));
            try {
                sandbox(db, cfg);
            } catch (SQLException e) {
                db.close();
                throw e;
            }
            database = db;
        }
        return database;
    }

    /**
     * Loads and creates everything that needs access to the outside, then confines the instance to
     * the files of the configured collections and locks its configuration. Nothing can be added
     * afterwards, so this covers every collection of this source, not only the one being parsed.
     */
    private static void sandbox(DuckDBDatabase db, HakunaConfigParser cfg) throws SQLException {
        List<String> tables = getTables(cfg);
        String s3Secret = getS3Secret(cfg);
        try (DuckDBConnection c = db.connect()) {
            if (s3Secret != null || tables.stream().anyMatch(it -> it.contains("://") && !it.startsWith("file:"))) {
                c.execute("INSTALL httpfs");
                c.execute("LOAD httpfs");
            }
            if (s3Secret != null) {
                try {
                    c.execute(s3Secret);
                } catch (SQLException e) {
                    // The statement carries the credentials, keep them out of the message (and its cause)
                    throw new SQLException(e.getMessage().replace(s3Secret, "CREATE SECRET"));
                }
            }
            // Initialises the secret manager, which reads its directory: a remote read fails without this
            c.execute("SELECT count(*) FROM duckdb_secrets()");

            Set<String> paths = new LinkedHashSet<>();
            Set<String> directories = new LinkedHashSet<>();
            for (String table : tables) {
                allow(table, paths, directories);
            }
            c.execute("SET allowed_paths = " + toList(paths));
            c.execute("SET allowed_directories = " + toList(directories));
            c.execute("SET enable_external_access = false");
            c.execute("SET lock_configuration = true");
        }
    }

    /**
     * The table of every configured collection of this source. As in the config parser, with only
     * one source class all collections are its own, whatever their type says.
     */
    private static List<String> getTables(HakunaConfigParser cfg) {
        boolean onlySource = cfg.getMultiple("db.classes").length <= 1;
        String defaultType = cfg.get("default.collections.type", "pg");
        List<String> tables = new ArrayList<>();
        for (String key : cfg.getAllStartingWith("collections.").keySet()) {
            if (!key.endsWith(".table")) {
                continue;
            }
            String p = "collections." + key.substring(0, key.length() - "table".length());
            if (onlySource || "duckdb".equals(cfg.get(p + "type", defaultType))) {
                tables.addAll(Arrays.asList(getFiles(cfg, p + "table")));
            }
        }
        return tables;
    }

    /** A comma separated list of files; a path containing a comma cannot be written */
    private static String[] getFiles(HakunaConfigParser cfg, String key) {
        return Arrays.stream(cfg.getMultiple(key))
                .filter(it -> !it.isEmpty())
                .toArray(String[]::new);
    }

    /**
     * What reading a table needs access to. A wildcard needs the directory before it to be listed.
     * Without one the table is a file or a directory, which only the file system knows for s3://,
     * so it is allowed as both. http(s) has no directories, and '?' there starts a query string.
     */
    protected static void allow(String table, Set<String> paths, Set<String> directories) {
        boolean http = table.startsWith("http://") || table.startsWith("https://");
        int wildcard = -1;
        for (int i = 0; !http && i < table.length() && wildcard < 0; i++) {
            if ("*?[".indexOf(table.charAt(i)) >= 0) {
                wildcard = i;
            }
        }
        if (wildcard >= 0) {
            int end = Math.max(table.lastIndexOf('/', wildcard), table.lastIndexOf('\\', wildcard));
            directories.add(end < 0 ? "./" : table.substring(0, end + 1));
        } else {
            paths.add(table);
            if (!http) {
                directories.add(table);
            }
        }
    }

    private static String toList(Set<String> values) {
        return values.stream()
                .map(it -> "'" + escape(it) + "'")
                .collect(Collectors.joining(",", "[", "]"));
    }

    /**
     * CREATE SECRET statement for the duckdb.s3.* options that are set, null if none is.
     */
    protected static String getS3Secret(HakunaConfigParser cfg) {
        StringBuilder sql = new StringBuilder("CREATE SECRET hakunapi_s3 (TYPE s3");
        int len = sql.length();
        for (String option : S3_OPTIONS) {
            String value = cfg.get("duckdb.s3." + option);
            if (value == null) {
                continue;
            }
            sql.append(", ").append(option).append(' ');
            if ("use_ssl".equals(option)) {
                sql.append(Boolean.parseBoolean(value));
            } else {
                sql.append('\'').append(value.replace("'", "''")).append('\'');
            }
        }
        return sql.length() == len ? null : sql.append(')').toString();
    }

    /**
     * DuckDB defaults memory_limit to 80% of the machine's RAM, per instance. Every service
     * using this source opens its own instance next to the JVM heap, so cap it by default.
     */
    protected static Map<String, String> getOptions(HakunaConfigParser cfg) {
        Map<String, String> options = new LinkedHashMap<>();
        options.put("memory_limit", cfg.get("duckdb.memory_limit", DEFAULT_MEMORY_LIMIT));
        String threads = cfg.get("duckdb.threads");
        if (threads != null) {
            options.put("threads", threads);
        }
        String extensionDirectory = cfg.get("duckdb.extension_directory");
        if (extensionDirectory != null) {
            options.put("extension_directory", extensionDirectory);
        }
        String tempDirectory = cfg.get("duckdb.temp_directory");
        if (tempDirectory != null) {
            options.put("temp_directory", tempDirectory);
        }
        String httpMetadataCache = cfg.get("duckdb.enable_http_metadata_cache");
        if (httpMetadataCache != null) {
            options.put("enable_http_metadata_cache", httpMetadataCache);
        }
        return options;
    }

    @Override
    public void close() throws Exception {
        if (database != null) {
            database.close();
            queryTimeout.close();
        }
    }

    @Override
    public SimpleFeatureType parse(HakunaConfigParser cfg, Path path, String collectionId, int[] srids) throws Exception {
        String p = "collections." + collectionId + ".";
        SQLFeatureType ft = new SQLFeatureType();
        ft.setName(collectionId);

        String[] parquetPaths = getFiles(cfg, p + "table");
        if (parquetPaths.length == 0) {
            throw new IllegalArgumentException("Missing required property " + (p + "table"));
        }

        // The relation alias used in generated SQL. Defaults to the collection id.
        String table = cfg.get(p + "relation", collectionId);

        DuckDBDatabase ds = getDatabase(cfg);

        // As configured, for error messages
        String parquetPath = cfg.get(p + "table");
        // As SQL
        String files = DuckDBUtil.toFiles(parquetPaths);

        ft.setParquetPaths(parquetPaths);
        ft.setPrimaryTable(table);
        ft.setDatabase(ds);
        ft.setQueryTimeout(queryTimeout);
        // Each query here opens the files again, over s3:// a few requests per file, so what one of
        // them tells is not asked twice
        Map<String, String> columnTypes = describe(ds, files);
        List<String[]> schema = getSchema(ds, files);
        List<String> fileNames = getFileNames(schema);
        checkSameColumns(ds, files, fileNames);
        // A glob or a directory may get more files later, those are not named as configured
        ft.setRowNumbered(parquetPaths.length == 1 && fileNames.equals(List.of(parquetPaths[0]))
                && getColumnType(columnTypes, DuckDBUtil.ROW_NUMBER) == null);
        String bboxColumn = getBboxColumn(columnTypes, parquetPath, cfg.get(p + "geometry.bbox"));
        ft.setBboxColumn(bboxColumn);
        Set<String> notNull = getNotNullColumns(ds, files, schema, cfg.get(p + "nullability", NULLABILITY_STATS));

        int sridStorage = Integer.parseInt(cfg.get(p + "srid.storage", "0"));

        String idMapping = cfg.get(p + "id.mapping");
        if (idMapping == null) {
            throw new IllegalArgumentException("Missing required property " + (p + "id.mapping"));
        }
        idMapping = unquote(idMapping);

        String geometryMapping = unquote(cfg.get(p + "geometry.mapping"));

        // Probe column types for everything except static and geometry mappings.
        Set<String> probeColumns = new HashSet<>();
        probeColumns.add(idMapping);

        String[] properties = cfg.getMultiple(p + "properties");
        // An absent key or "*" with exclusions only. Anything else is the list itself, empty or not
        boolean discover = properties.length == 0
                ? !cfg.getAllStartingWith(p + "properties").containsKey("")
                : "*".equals(properties[0]) && Arrays.stream(properties).skip(1).allMatch(it -> it.startsWith("~"));
        if (discover) {
            // DuckDB identifiers are case-insensitive
            Set<String> reserved = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            reserved.add(idMapping);
            if (geometryMapping != null) {
                reserved.add(geometryMapping);
            }
            if (bboxColumn != null) {
                reserved.add(bboxColumn);
            }
            for (int i = 1; i < properties.length; i++) {
                reserved.add(properties[i].substring(1));
            }
            properties = columnTypes.keySet().stream().filter(c -> !reserved.contains(c)).toArray(String[]::new);
        }

        Map<String, String> mappings = new HashMap<>();
        Set<String> staticProperties = new HashSet<>();
        for (String property : properties) {
            // A discovered column name is used as is, only what the config says is interpreted
            String configured = cfg.get(p + "properties." + property + ".mapping", discover ? null : property);
            String mapping = configured == null ? property : unquote(configured);
            mappings.put(property, mapping);
            if (configured != null && HakunaConfigParser.isStaticMapping(mapping)) {
                staticProperties.add(property);
            } else if (!(geometryMapping != null && mapping.equals(geometryMapping))) {
                probeColumns.add(mapping);
            }
        }

        Map<String, HakunaPropertyType> types = getPropertyTypes(ds, columnTypes, probeColumns);

        // Id property
        HakunaPropertyType idColumnType = types.get(idMapping);
        if (idColumnType == null) {
            throw new IllegalArgumentException("Could not determine type for id mapping " + idMapping);
        }
        boolean idNullable = !notNull.contains(getColumnName(columnTypes, idMapping));
        HakunaPropertyWriter idWriter = HakunaPropertyWriters.getIdPropertyWriter(ft, ft.getName(), "id", idColumnType);
        HakunaProperty idProperty;
        switch (idColumnType) {
        case INT:
            idProperty = new HakunaPropertyInt("id", table, idMapping, idNullable, true, idWriter);
            break;
        case LONG:
            idProperty = new HakunaPropertyLong("id", table, idMapping, idNullable, true, idWriter);
            break;
        case STRING:
            idProperty = new HakunaPropertyString("id", table, idMapping, idNullable, true, idWriter);
            break;
        case UUID:
            idProperty = new HakunaPropertyUUID("id", table, idMapping, idNullable, true, idWriter);
            break;
        default:
            throw new IllegalArgumentException("Invalid id type " + idColumnType);
        }
        ft.setId(idProperty);

        // Geometry property (config-driven SRID + type)
        if (geometryMapping != null) {
            String geometryColumnType = getColumnType(columnTypes, geometryMapping);
            if (geometryColumnType == null || !geometryColumnType.toUpperCase().startsWith("GEOMETRY")) {
                throw new IllegalArgumentException(String.format(
                        "Geometry column %s of %s is %s, not GEOMETRY. Is the file GeoParquet?",
                        geometryMapping, parquetPath, geometryColumnType));
            }
            int srid = sridStorage;
            if (srid <= 0) {
                throw new IllegalArgumentException("Missing required property " + (p + "srid.storage")
                        + " for geometry of collection " + collectionId);
            }
            if (Arrays.stream(srids).noneMatch(it -> it == srid)) {
                throw new IllegalArgumentException(String.format(
                        "Geometry storage srid %d for collection %s is missing from configured srid list!",
                        srid, collectionId));
            }
            String typeName = cfg.get(p + "geometry.type");
            if (typeName == null) {
                throw new IllegalArgumentException("Missing required property " + (p + "geometry.type"));
            }
            HakunaGeometryType geometryType = HakunaGeometryType.valueOf(typeName.toUpperCase());
            int dim = Integer.parseInt(cfg.get(p + "geometry.dim", "2"));
            String configuredNullable = cfg.get(p + "geometry.nullable");
            boolean geomNullable = configuredNullable != null
                    ? Boolean.parseBoolean(configuredNullable)
                    : !notNull.contains(getColumnName(columnTypes, geometryMapping));
            HakunaPropertyWriter geomWriter = HakunaPropertyWriters.getGeometryPropertyWriter("geometry", true);
            HakunaPropertyGeometry geometryProperty = new HakunaPropertyGeometry("geometry", table, geometryMapping,
                    geomNullable, geometryType, srids, srid, dim, geomWriter);
            ft.setGeom(geometryProperty);
        }

        // Other properties
        List<HakunaProperty> hakunaProps = new ArrayList<>();
        for (String property : properties) {
            String propertyPrefix = p + "properties." + property + ".";
            String mapping = mappings.get(property);
            String[] enumeration = cfg.getMultiple(propertyPrefix + "enum");
            String transformerClass = cfg.get(propertyPrefix + "transformer");
            String transformerArg = cfg.get(propertyPrefix + "transformer.arg");
            boolean unique = Boolean.parseBoolean(cfg.get(propertyPrefix + "unique", "false"));
            boolean hidden = Boolean.parseBoolean(cfg.get(propertyPrefix + "hidden", "false"));

            if (staticProperties.contains(property)) {
                String value = mapping.substring(1, mapping.length() - 1);
                hakunaProps.add(HakunaPropertyStatic.create(property, table, value));
                continue;
            }

            HakunaPropertyType type = types.get(mapping);
            if (type == null) {
                throw new IllegalArgumentException(
                        "Property " + property + " with mapping " + mapping + " has unknown type");
            }
            boolean nullable = !notNull.contains(getColumnName(columnTypes, mapping));

            HakunaProperty hakunaProperty = cfg.getDynamicProperty(property, table, mapping,
                    Collections.singletonList(type), nullable, unique, hidden);
            if (transformerClass != null) {
                ValueTransformer transformer = cfg.instantiateTransformer(transformerClass);
                hakunaProperty = new HakunaPropertyTransformed(hakunaProperty, transformer);
                transformer.init(hakunaProperty, transformerArg);
            }
            if (enumeration.length > 0) {
                if (hakunaProperty.getType() == HakunaPropertyType.INT
                        || hakunaProperty.getType() == HakunaPropertyType.LONG) {
                    hakunaProperty = new HakunaPropertyNumberEnum(hakunaProperty,
                            Arrays.stream(enumeration).map(Long::parseLong).collect(Collectors.toSet()));
                } else if (hakunaProperty.getType() == HakunaPropertyType.STRING) {
                    hakunaProperty = new HakunaPropertyStringEnum(hakunaProperty,
                            Arrays.stream(enumeration).collect(Collectors.toSet()));
                }
            }
            hakunaProps.add(hakunaProperty);
        }
        ft.setProperties(hakunaProps);

        ft.setCaseInsensitiveStrategy(getCaseInsensitiveStrategy(cfg, p));
        ft.setSourceShouldProject(Boolean.parseBoolean(cfg.get(p + "sourceproj", "false")));

        return ft;
    }

    /**
     * The types of the columns, by the name asked for. DESCRIBE names the types in DuckDB's own
     * syntax, so casting a NULL to them gives the type ids without reading the files.
     */
    private static Map<String, HakunaPropertyType> getPropertyTypes(DuckDBDatabase ds, Map<String, String> columnTypes,
            Set<String> columns) throws SQLException {
        List<String> names = new ArrayList<>(columns);
        StringBuilder sql = new StringBuilder("SELECT ");
        for (String name : names) {
            String type = getColumnType(columnTypes, name);
            if (type == null) {
                throw new SQLException("Column " + name + " not found, the file has " + columnTypes.keySet());
            }
            sql.append("NULL::").append(type).append(',');
        }
        sql.setLength(sql.length() - 1);
        Map<String, HakunaPropertyType> result = new LinkedHashMap<>();
        try (DuckDBConnection c = ds.connect(); DuckDBResult rs = c.query(sql.toString())) {
            for (int i = 0; i < names.size(); i++) {
                HakunaPropertyType type = fromDuckDBType(rs.getTypeId(i), rs.getAlias(i));
                if (type == null) {
                    throw new IllegalArgumentException("Unknown type " + rs.getTypeId(i) + " column " + names.get(i));
                }
                result.put(names.get(i), type);
            }
        }
        return result;
    }

    /** file_name, name, repetition_type and num_children (null for a leaf) of every schema element */
    private static List<String[]> getSchema(DuckDBDatabase ds, String files) throws SQLException {
        try (DuckDBConnection c = ds.connect()) {
            return c.queryStrings(
                    "SELECT file_name, name, repetition_type, num_children::VARCHAR FROM parquet_schema(" + files + ")");
        }
    }

    /**
     * The file of each schema tree in the rows of parquet_schema, so a file read twice is there twice.
     */
    protected static List<String> getFileNames(List<String[]> schema) {
        List<String> names = new ArrayList<>();
        // Elements left in the current file's tree
        int remaining = 0;
        for (String[] row : schema) {
            if (remaining == 0) {
                names.add(row[0]);
                remaining = 1;
            }
            remaining += (row[3] == null ? 0 : Integer.parseInt(row[3])) - 1;
        }
        return names;
    }

    /** Top-level columns that cannot hold a NULL. A row group without statistics counts as nulls. */
    private static Set<String> getNotNullColumns(DuckDBDatabase ds, String files, List<String[]> schema,
            String nullability) throws SQLException {
        boolean stats;
        if (NULLABILITY_STATS.equals(nullability)) {
            stats = true;
        } else if (NULLABILITY_SCHEMA.equals(nullability)) {
            stats = false;
        } else {
            throw new IllegalArgumentException("Unknown nullability " + nullability
                    + ", expected " + NULLABILITY_STATS + " or " + NULLABILITY_SCHEMA);
        }
        Set<String> notNull = getRequiredColumns(schema);
        if (stats) {
            // A nested column's path_in_schema is "parent, child", so it never equals a top-level name
            String sql = "SELECT path_in_schema,"
                    + " bool_and(stats_null_count IS NOT NULL AND stats_null_count = 0)::VARCHAR"
                    + " FROM parquet_metadata(" + files + ") GROUP BY path_in_schema";
            try (DuckDBConnection c = ds.connect()) {
                for (String[] row : c.queryStrings(sql)) {
                    if ("true".equals(row[1])) {
                        notNull.add(row[0]);
                    }
                }
            }
        }
        return notNull;
    }

    /**
     * The top-level columns that are REQUIRED in every file. parquet_schema lists each file's schema
     * tree depth first: the root, then each child followed by its own children, which is what the
     * num_children counts are walked for.
     *
     * @param rows file_name, name, repetition_type, num_children (null for a leaf)
     */
    protected static Set<String> getRequiredColumns(List<String[]> rows) {
        Map<String, Integer> requiredIn = new HashMap<>();
        int files = 0;
        String file = null;
        // Children left to visit at each level below the root
        ArrayDeque<int[]> remaining = new ArrayDeque<>();
        for (String[] row : rows) {
            int children = row[3] == null ? 0 : Integer.parseInt(row[3]);
            if (!row[0].equals(file)) {
                // The root of the next file's schema
                file = row[0];
                files++;
                remaining.clear();
                remaining.push(new int[] { children });
                continue;
            }
            if (remaining.isEmpty()) {
                throw new IllegalStateException("Unexpected parquet_schema row " + String.join(",", row));
            }
            boolean topLevel = remaining.size() == 1;
            remaining.peek()[0]--;
            if (topLevel && "REQUIRED".equals(row[2])) {
                requiredIn.merge(row[1], 1, Integer::sum);
            }
            if (children > 0) {
                remaining.push(new int[] { children });
            }
            while (!remaining.isEmpty() && remaining.peek()[0] == 0) {
                remaining.pop();
            }
        }
        Set<String> required = new HashSet<>();
        for (Map.Entry<String, Integer> e : requiredIn.entrySet()) {
            if (e.getValue() == files) {
                required.add(e.getKey());
            }
        }
        return required;
    }

    /**
     * read_parquet takes the columns of the first file and matches the others to them by name,
     * silently casting a differing type and ignoring an extra column. So a difference fails here.
     * Column order is free.
     */
    private static void checkSameColumns(DuckDBDatabase ds, String files, List<String> fileNames) throws SQLException {
        if (fileNames.size() < 2) {
            return;
        }
        Set<String> seen = new HashSet<>();
        Map<String, String> expected = null;
        for (String file : fileNames) {
            if (!seen.add(file)) {
                throw new IllegalArgumentException("File " + file + " is included twice in " + files);
            }
            // Partition columns come from the path, not from the file
            Map<String, String> columns = describe(ds, "'" + escape(toPattern(file)) + "', hive_partitioning = false");
            if (expected == null) {
                expected = columns;
            } else if (!columns.equals(expected)) {
                throw new IllegalArgumentException(String.format(
                        "Columns of %s %s differ from columns of %s %s", file, columns, fileNames.get(0), expected));
            }
        }
    }

    /** read_parquet reads a path as a pattern: one that matches just the named file. http(s) has no patterns. */
    private static String toPattern(String file) {
        return file.startsWith("http://") || file.startsWith("https://") ? file : file.replaceAll("[\\[*?]", "[$0]");
    }

    /** Column name to DuckDB type name, in file order. */
    private static Map<String, String> describe(DuckDBDatabase ds, String files) throws SQLException {
        String sql = "SELECT column_name, column_type FROM (DESCRIBE SELECT * FROM read_parquet("
                + files + "))";
        Map<String, String> columnTypes = new LinkedHashMap<>();
        try (DuckDBConnection c = ds.connect()) {
            for (String[] row : c.queryStrings(sql)) {
                columnTypes.put(row[0], row[1]);
            }
        }
        return columnTypes;
    }

    /** DuckDB identifiers are case-insensitive. */
    private static String getColumnName(Map<String, String> columnTypes, String column) {
        for (String name : columnTypes.keySet()) {
            if (name.equalsIgnoreCase(column)) {
                return name;
            }
        }
        return null;
    }

    private static String getColumnType(Map<String, String> columnTypes, String column) {
        String name = getColumnName(columnTypes, column);
        return name == null ? null : columnTypes.get(name);
    }

    /**
     * GeoParquet 1.1 covering bbox struct column. A configured column must exist, the default one
     * is used only when the file has it.
     */
    private static String getBboxColumn(Map<String, String> columnTypes, String parquetPath, String configured) {
        String bboxColumn = configured != null ? unquote(configured) : DEFAULT_BBOX_COLUMN;
        String name = getColumnName(columnTypes, bboxColumn);
        if (name != null && isBboxStruct(columnTypes.get(name))) {
            return name;
        }
        if (configured != null) {
            throw new IllegalArgumentException("Bbox column " + bboxColumn
                    + " is not a struct(xmin, ymin, xmax, ymax) column of " + parquetPath);
        }
        return null;
    }

    private static boolean isBboxStruct(String type) {
        if (type == null || !type.toUpperCase().startsWith("STRUCT")) {
            return false;
        }
        String lower = type.toLowerCase();
        return lower.contains("xmin") && lower.contains("ymin") && lower.contains("xmax") && lower.contains("ymax");
    }

    private CaseInsensitiveStrategy getCaseInsensitiveStrategy(HakunaConfigParser cfg, String p) {
        String caseiStrategy = cfg.get(p + "casei");
        if (caseiStrategy == null) {
            return CaseInsensitiveStrategy.LOWER;
        }
        return Arrays.stream(CaseInsensitiveStrategy.values())
                .filter(x -> x.name().equalsIgnoreCase(caseiStrategy))
                .findAny()
                .get();
    }

    /** A configured column name may be written as a quoted identifier */
    private static String unquote(String value) {
        if (value != null && value.length() > 1 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private static String escape(String path) {
        return path.replace("'", "''");
    }

    /**
     * Mirrors what the DuckDB JDBC driver reported (its java.sql.Types mapping), so a file maps to
     * the same properties it did when this source was JDBC based. One exception: DuckDB's BIT is a
     * bit string, which the driver reported as Types.BIT, i.e. BOOLEAN.
     */
    public static HakunaPropertyType fromDuckDBType(int typeId, String alias) {
        if ("JSON".equalsIgnoreCase(alias)) {
            return HakunaPropertyType.JSON;
        }
        if ("GEOMETRY".equalsIgnoreCase(alias)) {
            return HakunaPropertyType.GEOMETRY;
        }
        switch (typeId) {
        case DuckDBLibrary.TYPE_BOOLEAN:
            return HakunaPropertyType.BOOLEAN;
        case DuckDBLibrary.TYPE_TINYINT:
        case DuckDBLibrary.TYPE_SMALLINT:
        case DuckDBLibrary.TYPE_UTINYINT:
        case DuckDBLibrary.TYPE_INTEGER:
        case DuckDBLibrary.TYPE_USMALLINT:
            return HakunaPropertyType.INT;
        case DuckDBLibrary.TYPE_BIGINT:
        case DuckDBLibrary.TYPE_UINTEGER:
            return HakunaPropertyType.LONG;
        case DuckDBLibrary.TYPE_FLOAT:
            return HakunaPropertyType.FLOAT;
        case DuckDBLibrary.TYPE_DOUBLE:
        case DuckDBLibrary.TYPE_DECIMAL:
            return HakunaPropertyType.DOUBLE;
        case DuckDBLibrary.TYPE_VARCHAR:
            return HakunaPropertyType.STRING;
        case DuckDBLibrary.TYPE_DATE:
            return HakunaPropertyType.DATE;
        case DuckDBLibrary.TYPE_TIMESTAMP:
        case DuckDBLibrary.TYPE_TIMESTAMP_S:
        case DuckDBLibrary.TYPE_TIMESTAMP_MS:
        case DuckDBLibrary.TYPE_TIMESTAMP_NS:
            return HakunaPropertyType.TIMESTAMP;
        case DuckDBLibrary.TYPE_TIMESTAMP_TZ:
            return HakunaPropertyType.TIMESTAMPTZ;
        case DuckDBLibrary.TYPE_UUID:
            return HakunaPropertyType.UUID;
        case DuckDBLibrary.TYPE_GEOMETRY:
            return HakunaPropertyType.GEOMETRY;
        default:
            return null;
        }
    }

}
