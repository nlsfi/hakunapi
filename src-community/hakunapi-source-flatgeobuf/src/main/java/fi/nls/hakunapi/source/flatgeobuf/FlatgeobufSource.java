package fi.nls.hakunapi.source.flatgeobuf;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.bytes.ByteSource;
import fi.nls.hakunapi.bytes.ByteSources;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.SimpleSource;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyJSON;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.core.property.HakunaPropertyWriter;
import fi.nls.hakunapi.core.property.HakunaPropertyWriters;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyBoolean;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyDouble;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyFloat;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyInt;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyLong;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyString;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyTimestamp;
import fi.nls.hakunapi.core.util.U;

public class FlatgeobufSource implements SimpleSource {

    private static final Logger LOG = LoggerFactory.getLogger(FlatgeobufSource.class);

    /**
     * Service-level defaults of collections.<id>.io, collections.<id>.cacheSizeMB
     * and collections.<id>.index
     */
    public static final String PROP_IO = "fgb.io";
    public static final String PROP_CACHE_SIZE_MB = "fgb.cacheSizeMB";
    public static final String PROP_INDEX = "fgb.index";
    public static final String DEFAULT_IO = "mmap";
    public static final long DEFAULT_CACHE_SIZE_MB = 64;
    public static final String DEFAULT_INDEX = "read";

    private final List<Flatgeobuf> files = new ArrayList<>();

    @Override
    public String getType() {
        return "fgb";
    }

    @Override
    public SimpleFeatureType parse(HakunaConfigParser cfg, Path path, String collectionId, int[] srids) throws Exception {
        // Current prefix for properties
        String p = "collections." + collectionId + ".";

        String location = toLocation(collectionId, cfg.getRequired(p + "db"), path);
        ByteSources.Mode mode = parseMode(p + "io", cfg.get(p + "io", cfg.get(PROP_IO, DEFAULT_IO)));
        long cacheSizeMB = parseLong(p + "cacheSizeMB", cfg.get(p + "cacheSizeMB", cfg.get(PROP_CACHE_SIZE_MB, Long.toString(DEFAULT_CACHE_SIZE_MB))));
        boolean indexInMemory = parseIndex(p + "index", cfg.get(p + "index", cfg.get(PROP_INDEX, DEFAULT_INDEX)));

        ByteSource src = ByteSources.open(location, cacheSizeMB << 20, mode);
        Flatgeobuf fgb = null;
        try {
            if (indexInMemory) {
                // Past the block cache; pread, as io=memory would read the whole file again
                try (ByteSource uncached = ByteSources.open(location, 0, ByteSources.Mode.PREAD)) {
                    fgb = new Flatgeobuf(src, uncached);
                }
            } else {
                fgb = new Flatgeobuf(src);
            }
            FlatgeobufFeatureType ft = parse(cfg, p, collectionId, srids, fgb);
            files.add(fgb);
            return ft;
        } catch (Exception e) {
            U.closeSilent(fgb);
            U.closeSilent(src);
            throw e;
        }
    }

    private FlatgeobufFeatureType parse(HakunaConfigParser cfg, String p, String collectionId, int[] srids, Flatgeobuf fgb) throws Exception {
        int cfgSrid = Integer.parseInt(cfg.get(p + "srid.storage", "0"));

        FlatgeobufFeatureType ft = new FlatgeobufFeatureType(fgb);
        ft.setName(collectionId);
        ft.setTitle(fgb.header.name());

        ft.setId(getIdProperty(ft, cfg.getRequired(p + "id.mapping")));
        ft.setGeom(toHakunaGeometryProperty(collectionId, fgb.header, srids, cfgSrid));
        ft.setProperties(toProperties(fgb.header, ft.getId().getColumn()));

        return ft;
    }

    /**
     * Closes the collections' files. A request still reading one fails.
     */
    @Override
    public void close() {
        for (Flatgeobuf fgb : files) {
            try {
                fgb.close();
            } catch (RuntimeException e) {
                LOG.warn("Failed to free FlatGeobuf index", e);
            }
            try {
                fgb.source.close();
            } catch (IOException | RuntimeException e) {
                LOG.warn("Failed to close FlatGeobuf file", e);
            }
        }
        files.clear();
    }

    private List<HakunaProperty> toProperties(FlatgeobufHeader meta, String idColumnName) {
        return meta.columns().stream()
                .map(this::toProperty)
                .filter(Objects::nonNull)
                .filter(p -> !p.getColumn().equals(idColumnName))
                .collect(Collectors.toList());
    }
    
    private HakunaProperty toProperty(FlatgeobufColumn column) {
        String name = column.name();
        String col = column.name();
        boolean nullable = column.nullable();
        boolean unique = column.unique();
        switch (column.type()) {
        case ColumnType.Bool:
            return new HakunaPropertyBoolean(name, col, col, nullable, unique, HakunaPropertyWriters.getSimplePropertyWriter(name, HakunaPropertyType.BOOLEAN));
        case ColumnType.Int:
            return new HakunaPropertyInt(name, col, col, nullable, unique, HakunaPropertyWriters.getPrimitivePropertyWriter(name, HakunaPropertyType.INT, nullable));
        case ColumnType.Long:
            return new HakunaPropertyLong(name, col, col, nullable, unique, HakunaPropertyWriters.getSimplePropertyWriter(name, HakunaPropertyType.LONG));
        case ColumnType.Float:
            return new HakunaPropertyFloat(name, col, col, nullable, unique, HakunaPropertyWriters.getSimplePropertyWriter(name, HakunaPropertyType.FLOAT));
        case ColumnType.Double:
            return new HakunaPropertyDouble(name, col, col, nullable, unique, HakunaPropertyWriters.getSimplePropertyWriter(name, HakunaPropertyType.DOUBLE));
        case ColumnType.DateTime:
            return new HakunaPropertyTimestamp(name, col, col, nullable, unique, HakunaPropertyWriters.getPrimitivePropertyWriter(name, HakunaPropertyType.TIMESTAMP, nullable));
        case ColumnType.String:
            return new HakunaPropertyString(name, col, col, nullable, unique, HakunaPropertyWriters.getSimplePropertyWriter(name, HakunaPropertyType.STRING));
        case ColumnType.Json:
            return new HakunaPropertyJSON(name, col, col, HakunaPropertyType.JSON, nullable, unique, HakunaPropertyWriters.getSimplePropertyWriter(name, HakunaPropertyType.JSON));
        default:
            return null;
            // throw new IllegalArgumentException("Unsupported column type: " + column.type);
        }
    }

    /**
     * db as a hakunapi-bytes location: a URL, a /vsizip/ or /vsicurl/ path, or a
     * local path, relative to the directory of the config file
     */
    protected static String toLocation(String collectionId, String db, Path configPath) throws IllegalArgumentException {
        if (db.contains("://") && !db.startsWith("/vsi")) {
            checkHttpURL(collectionId, db);
            return db;
        }
        ByteSources.Location loc;
        try {
            loc = ByteSources.parse(db);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Collection " + collectionId + " db: " + e.getMessage());
        }
        if (loc.http()) {
            return db;
        }
        if (loc.zip()) {
            // The layer would resolve it against the working directory
            if (!new File(loc.path()).isAbsolute()) {
                throw new IllegalArgumentException("Collection " + collectionId + " db: the archive path inside /vsizip/ must be absolute!");
            }
            return db;
        }
        File file = new File(db);
        return file.isAbsolute() ? db : new File(configPath.getParent().toFile(), db).getPath();
    }

    private static void checkHttpURL(String collectionId, String db) throws IllegalArgumentException {
        URI uri;
        try {
            uri = new URI(db);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException(String.format("Collection %s db is not a valid URI: %s", collectionId, e.getMessage()));
        }
        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            throw new IllegalArgumentException(String.format("Collection %s db has unsupported scheme %s, only http and https are supported!", collectionId, scheme));
        }
    }

    private static ByteSources.Mode parseMode(String key, String value) throws IllegalArgumentException {
        switch (value.toLowerCase(Locale.ROOT)) {
        case "pread":
            return ByteSources.Mode.PREAD;
        case "mmap":
            return ByteSources.Mode.MMAP;
        case "memory":
            return ByteSources.Mode.MEMORY;
        default:
            throw new IllegalArgumentException("Invalid value for " + key + ": " + value + ", must be pread, mmap or memory!");
        }
    }

    /**
     * @return true to hold the index in memory
     */
    private static boolean parseIndex(String key, String value) throws IllegalArgumentException {
        switch (value.toLowerCase(Locale.ROOT)) {
        case "read":
            return false;
        case "memory":
            return true;
        default:
            throw new IllegalArgumentException("Invalid value for " + key + ": " + value + ", must be read or memory!");
        }
    }

    private static long parseLong(String key, String value) throws IllegalArgumentException {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid value for " + key + ": " + value);
        }
    }

    private static HakunaProperty getIdProperty(FlatgeobufFeatureType ft, String idMapping) {
        String name = "id";
        boolean nullable = false;
        boolean unique = true;
        FlatgeobufColumn column = ft.fgb.header.columns().stream()
                .filter(it -> it.name().equalsIgnoreCase(idMapping))
                .findAny()
                .orElseThrow(() -> new IllegalArgumentException(String.format("Collection %s id.mapping %s matches no column!", ft.getName(), idMapping)));
        String col = column.name();
        switch (column.type()) {
        case ColumnType.Int:
            return new HakunaPropertyInt(name, col, col, nullable, unique, HakunaPropertyWriters.getIdPropertyWriter(ft, ft.getName(), name, HakunaPropertyType.INT));
        case ColumnType.Long:
            return new HakunaPropertyLong(name, col, col, nullable, unique, HakunaPropertyWriters.getIdPropertyWriter(ft, ft.getName(), name, HakunaPropertyType.LONG));
        case ColumnType.String:
            return new HakunaPropertyString(name, col, col, nullable, unique, HakunaPropertyWriters.getIdPropertyWriter(ft, ft.getName(), name, HakunaPropertyType.STRING));
        default:
            throw new IllegalArgumentException(String.format("Collection %s id column %s has unsupported type %s, must be Int, Long or String!", ft.getName(), col, ColumnType.name(column.type())));
        }
    }

    private static HakunaPropertyGeometry toHakunaGeometryProperty(String collectionId, FlatgeobufHeader meta, int[] srids, int cfgSrid) {
        String name = "geometry";
        boolean nullable = false;
        HakunaGeometryType type = toHakunaGeometryType(meta.geometryType());
        // Ignore other dimensions for now
        int dimension = 2;
        int storageSRID = getSrid(collectionId, cfgSrid, meta.srid()); 
        HakunaPropertyWriter propWriter = HakunaPropertyWriters.getGeometryPropertyWriter(name, true);
        return new HakunaPropertyGeometry(name, name, name, nullable, type, srids, storageSRID, dimension, propWriter); 
    }

    private static int getSrid(String collectionId, int cfgSrid, int fileSrid) {
        if (cfgSrid <= 0 && fileSrid <= 0) {
            throw new IllegalArgumentException(String.format("Collection %s srid is unknown!", collectionId));
        } else if (fileSrid <= 0) {
            return cfgSrid;
        } else {
            if (cfgSrid > 0) {
                LOG.warn("For collection {} using srid {} from file instead of configured {}", collectionId, fileSrid, cfgSrid);
            }
            return fileSrid;
        }
    }

    private static HakunaGeometryType toHakunaGeometryType(int geometryType) {
        switch (geometryType) {
        case GeometryType.Point:
            return HakunaGeometryType.POINT;
        case GeometryType.LineString:
            return HakunaGeometryType.LINESTRING;
        case GeometryType.Polygon:
            return HakunaGeometryType.POLYGON;
        case GeometryType.MultiPoint:
            return HakunaGeometryType.MULTIPOINT;
        case GeometryType.MultiLineString:
            return HakunaGeometryType.MULTILINESTRING;
        case GeometryType.MultiPolygon:
            return HakunaGeometryType.MULTIPOLYGON;
        case GeometryType.Unknown:
            return HakunaGeometryType.GEOMETRY;
        default:
            throw new RuntimeException("Unknown geometry type");
        }
    }

}