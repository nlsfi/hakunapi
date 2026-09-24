package fi.nls.hakunapi.source.flatgeobuf;

import java.io.File;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.SimpleSource;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.property.HakunaProperty;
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

public class FlatgeobufSource implements SimpleSource {

    private static final Logger LOG = LoggerFactory.getLogger(FlatgeobufSource.class);

    private final List<LargeFile> files = new ArrayList<>();

    @Override
    public String getType() {
        return "fgb";
    }

    @Override
    public SimpleFeatureType parse(HakunaConfigParser cfg, Path path, String collectionId, int[] srids) throws Exception {
        // Current prefix for properties
        String p = "collections." + collectionId + ".";

        LargeFile largeFile;
        String db = cfg.getRequired(p + "db");
        if (db.contains("://")) {
            URL url = toHttpURL(collectionId, db);
            HttpPageCache.init(cfg);
            largeFile = new LargeFileHttp(url);
        } else {
            largeFile = new LargeFileMmap(getFile(db, path).toPath());
        }

        try {
            FlatgeobufFeatureType ft = parse(cfg, p, collectionId, srids, new Flatgeobuf(largeFile));
            files.add(largeFile);
            return ft;
        } catch (Exception e) {
            largeFile.close();
            throw e;
        }
    }

    private FlatgeobufFeatureType parse(HakunaConfigParser cfg, String p, String collectionId, int[] srids, Flatgeobuf fgb) throws Exception {
        int cfgSrid = Integer.parseInt(cfg.get(p + "srid.storage", "0"));

        FlatgeobufFeatureType ft = new FlatgeobufFeatureType(fgb);
        ft.setName(collectionId);
        ft.setTitle(fgb.meta.name());

        ft.setId(getIdProperty(ft, cfg.getRequired(p + "id.mapping")));
        ft.setGeom(toHakunaGeometryProperty(collectionId, fgb.meta, srids, cfgSrid));
        ft.setProperties(toProperties(fgb.meta, ft.getId().getColumn()));

        return ft;
    }

    /**
     * Unmaps the collections' files. A request still reading one fails with
     * IllegalStateException.
     */
    @Override
    public void close() {
        for (LargeFile file : files) {
            file.close();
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
        default:
            return null;
            // throw new IllegalArgumentException("Unsupported column type: " + column.type);
        }
    }

    private static URL toHttpURL(String collectionId, String db) throws MalformedURLException {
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
        return uri.toURL();
    }

    private File getFile(String name, Path configPath) {
        File file = new File(name);
        return file.isAbsolute() ? file : new File(configPath.getParent().toFile(), name);
    }

    private static HakunaProperty getIdProperty(FlatgeobufFeatureType ft, String idMapping) {
        String name = "id";
        boolean nullable = false;
        boolean unique = true;
        FlatgeobufColumn column = ft.fgb.meta.columns().stream()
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