## Introduction

### Main features

`Hakunapi` is a server implementation of the [OGC API Features](https://ogcapi.ogc.org/features/) standard supporting:
* OGC API - Features - Part 1: Core
* OGC API - Features - Part 2: Coordinate Reference Systems by Reference
* OGC API - Features - Part 3: Filtering and Common Query Language (CQL2)

This document describes key capabilities of Hakunapi and Java modules implementing them.

Hakunapi supports following data stores and output formats:
- Data stores
  - PostgreSQL / [PostGIS](https://postgis.net/)
  - [GeoPackage (GPKG)](https://www.geopackage.org/)
- Output writers for geospatial features
  - [GeoJSON](https://geojson.org)​
  - [HTML 5](https://html.spec.whatwg.org/)​
  - [GeoPackage (GPKG)](https://www.geopackage.org/)
  - CSV / [Well-known text representation of geometry (WKT)](https://en.wikipedia.org/wiki/Well-known_text_representation_of_geometry)
  - Other formats, not fully supported​
    - [OGC Features and Geometries JSON (JSON-FG)](https://github.com/opengeospatial/ogc-feat-geo-json)
    - GML (3.1.1/WFS 1.1.0)​
    - ElasticSearch Bulk API JSON​
    - Jackson Smile (GeoJSON)

### Environment

Services implemented with Hakunapi can be deployed as [Jakarta EE](https://jakarta.ee/) based servlet web applications. Hakunapi provides `hakunapi-simple-servlet` modules for deploying "off-the-shelf" servlets by just adding geospatial data and feature type specific configuration. Alternatively you can also extend Hakunapi base servlet implementations with custom Java code.

Minimum requirements for the deployment servlet environment:
* Java 21+ with a servlet container like [Apache Tomcat](https://tomcat.apache.org/) version 10+ or [Eclipse Jetty](https://jetty.org/) 12+.

It's also possible to embed such Hakunapi services on a containerized environment, like Docker, however the support for this is not yet documented.

### Roadmap

See also [issues](https://github.com/nlsfi/hakunapi/issues/139) and the latest [Hakunapi roadmap](https://github.com/nlsfi/hakunapi/issues/139) (2025).

### Examples

[Finnish addresses](../../examples/finnish_addresses)
* based on the `hakunapi-simple-webapp` servlet, with feature service defined by configuration
* uses Finnish addresses of the buildings as geospatial data
* both PostGIS and GeoPackage data sources demonstrated

## Dependencies

hakunapi keeps the third-party dependency footprint deliberately small. Every dependency must earn its place by serving a real, concrete purpose; if a need can reasonably be covered by a few classes or lines of in-tree code, that is preferred over pulling in a library. Each added dependency has a long-term maintenance cost: version bumps, transitive conflicts, CVE triage and license tracking.

Dependencies should also be scoped as tightly as possible to the modules that actually need them. Each external library is declared in the module that directly uses it, not hoisted into a shared module. Convenience is not a good enough reason to widen the dependency footprint of a module that other components transitively depend on.

For example, FreeMarker is declared only in `hakunapi-html`, the ANTLR runtime only in `hakunapi-cql2`, and each JDBC driver only in its own source module (e.g. PostgreSQL in `hakunapi-source-postgis`). An application that does not use a given source or format module therefore does not pull in its dependencies at all.

Test-scope dependencies are held to a looser standard: they are not shipped to consumers, so the criteria above apply mainly to compile/runtime dependencies.

### Direct external dependencies

The table below lists all direct third-party dependencies declared in the Hakunapi Maven modules. Internal `hakunapi-*` modules are not repeated here (see graphs below).

#### Web API and serialization

| Library | Version | Purpose | Notes |
| --- | --- | --- | --- |
| Jakarta EE APIs | servlet 6.0.0, ws.rs 3.1.0, validation 3.0.2 | Servlet API, JAX-RS API | **To consider:** Currently too much logic is implemented against JAX-RS APIs. Additional layer would allow for migration to another Web API layer ("Control" and "Service" layers are now somewhat intermingled) |
| Jersey | 3.1.11 | JAX-RS implementation: servlet container integration + HK2 dependency injection | |
| Jackson | 3.1.6 (annotations 2.21) | JSON streaming, object mapping and JAX-RS integration for Jersey. Jackson 3.1.x reuses the 2.21 annotation artifact. | |
| Swagger Core | 2.2.42 | OpenAPI 3 model classes (`swagger-models`, core) and the Jackson mixins that serialize them (`swagger-core`, servlet) | `swagger-core` is declared with all transitive dependencies excluded: only its mixins are used, and they need nothing beyond `jackson-annotations` and `swagger-models`. This keeps Jackson 2 out of the WAR. |

#### Spatial geometry and CRS

| Library | Version | Purpose | Notes |
| --- | --- | --- | --- |
| JTS Topology Suite | 1.20.0 | Geometry model, spatial predicates | |
| GeoTools | 35.1 | proj-gt: `gt-epsg-hsql` provides EPSG CRS database (HSQL-backed) for CRS definitions and reprojection. Transitive OWS/xlink/EMF, ImageN and commons-lang3 are excluded: only GeoTools code paths hakunapi does not use reference them | **To consider:** hakunapi-proj-proj (PROJ) [Issue #143](https://github.com/nlsfi/hakunapi/issues/143) to replace hakunapi-proj-gt for CRS definitions and reprojection? |

#### Database connectivity

| Library | Version | Purpose | Notes |
| --- | --- | --- | --- |
| HikariCP | 7.1.0 | JDBC connection pool | |
| PostgreSQL JDBC | 42.7.13 | PostgreSQL / PostGIS JDBC driver for source-postgis | Try to stay up to date |
| SQLite JDBC | 3.53.4.0 | SQLite JDBC for reading GeoPackage files for source-gpkg | |

source-duckdb *(community)* declares no dependency for DuckDB: it calls the C API of the system's
`libduckdb` (1.2 or newer) through FFM, which makes it a Java 22+ module. The `spatial` extension
(and `httpfs` for remote files) is downloaded at runtime.

encoding-zstd-jakarta *(community)* likewise declares none for zstd: it calls the system's `libzstd` (1.4.0 or newer)
through FFM.

#### Output formats and parsing

| Library | Version | Purpose | Notes |
| --- | --- | --- | --- |
| FreeMarker | 2.3.34 | HTML template engine for HTML outputs | Logs through the Log4j 1 API, which `log4j-over-slf4j` forwards to SLF4J in the reference webapp; see the SLF4J row |
| Caffeine | 3.2.4 | In-memory caching | |
| ANTLR 4 runtime | 4.13.2 | Runtime for the ANTLR-generated CQL2 parser | |

#### Logging and telemetry

| Library | Version | Purpose | Notes |
| --- | --- | --- | --- |
| SLF4J | 2.0.18 | Logging facade | `log4j-over-slf4j` is declared in `hakunapi-simple-webapp-jakarta` for FreeMarker 2.3, which auto-detects the Log4j 1 API but not SLF4J |
| Log4j 2 | 2.26.1 | Logging implementation: API, core, SLF4J 2 bridge (`log4j-slf4j2-impl`), and Jakarta servlet lifecycle integration | |

#### Testing

| Library | Version | Purpose | Notes |
| --- | --- | --- | --- |
| JUnit | 4.13.2 | Unit tests | JUnit **5** (Jupiter) is the current line. |
| Mockito | 4.11.0 | Mocking framework | Mockito **5.x** is the current line (Java 11+ minimum). |
| Jersey test framework | 3.1.11 | Jersey test container + in-memory test transport | |
| JsonPath | 2.9.0 | JSONPath assertions in integration tests | |
| json-schema-validator (networknt) | 3.0.1 | Validates JSON-FG output against the JSON-FG JSON Schema and records against the OGC API - Records schemas | |

### Dependency graph

This section introduces Hakunapi modules (named with prefix "hakunapi") by simplified dependency graphs with dependencies also to key external packages. 

Graphs do not visualize all dependencies, for example `junit`, `log4j` and `slf4j-api` for logging were omitted. Also some output format modules are not visible in this graph.

Hakunapi modules live in two top-level folders. Core modules are under `src/` and are
maintained and supported by the National Land Survey of Finland. Community modules are
under `src-community/`: they are built and tested together with the core modules, but
they are not actively developed, are not bundled in the reference webapp, and are
maintained by their submitters. Community modules are marked *(community)* below.

The first graph shows modules related to ouput data formats and core API capabilities:

```mermaid
graph TD
    core[hakunapi-core]
    core --> jts[jts-core]
    core --> jackson[jackson-databind]
    core --> swagger[swagger-models]

    %% Format modules
    geojson[hakunapi-geojson] --> core  
    html[hakunapi-html] --> core
    html --> geojson  
    html --> freemarker[freemarker]
    gpkg[hakunapi-gpkg] --> core
    gpkg --> sqlite[sqlite-jdbc]
    csv[hakunapi-csv] --> core
    gml["hakunapi-gml (community)"] --> core
    fgb_format["hakunapi-flatgeobuf (community)"] --> core
    lohko["hakunapi-lohko (community)"] --> core
    lohko --> geojson
    jsonfg[hakunapi-jsonfg] --> core 
    jsonfg --> jackson
    jsonfg --> validator[json-schema-validator]

    %% Query modules
    cql2[hakunapi-cql2] --> core
    cql2 --> antlr[antlr4-runtime]
    cql2f[hakunapi-cql2-functions] --> cql2
    cql2f --> core
    
    %% Projection modules
    proj_jhe["hakunapi-proj-jhe (community)"] --> core
```

The second graph shows underlaying data stores, telemetry capabilities and key server functionality:

```mermaid
graph TD
    core[hakunapi-core]

    %% Projection modules
    proj_jhe["hakunapi-proj-jhe (community)"] --> core
    proj_gt[hakunapi-proj-gt] --> core
    proj_gt --> epsg[gt-epsg-hsql]
    
    %% Source modules
    postgis[hakunapi-source-postgis] --> core
    postgis --> hikari[HikariCP]
    postgis --> pg[postgresql]
    gpkg_source[hakunapi-source-gpkg] --> core
    gpkg_source --> gpkg[hakunapi-gpkg]
    gpkg_source --> hikari
    gpkg_source -.-> proj_gt
    fgb_source["hakunapi-source-flatgeobuf (community)"] --> core
    fgb_source --> bytes["hakunapi-bytes (community)"]
    duckdb_source["hakunapi-source-duckdb (community)"] --> core
    
    %% Telemetry
    telemetry[hakunapi-telemetry] --> core
```

And the last graph introduces some parts of servlet webapp implementation dependencies, but omits some of the internal dependencies on Hakunapi modules shown in previous graphs (just to keep the visualization simple) and exteranal packages are shown by combining artifacts.

```mermaid
graph TD
    core[hakunapi-core]

    servlet[hakunapi-simple-servlet-jakarta] --> core
    servlet --> jakarta[jakarta]
    servlet --> jersey[jersey]
    servlet --> jackson[jackson]
    servlet --> swagger[swagger-core]
    servlet --> caffeine[caffeine]
    servlet --> geojson[hakunapi-geojson]
    servlet --> html[hakunapi-html]

    webapp[hakunapi-simple-webapp-jakarta] --> core
    webapp --> servlet
    webapp --> jakarta
    webapp --> html
    webapp --> gpkg[hakunapi-gpkg]
    webapp --> cql2[hakunapi-cql2]
    webapp --> postgis[hakunapi-source-postgis]
    webapp --> gpkg_source[hakunapi-source-gpkg]
    webapp --> proj_gt[hakunapi-proj-gt]
    webapp --> telemetry[hakunapi-telemetry]
```    

The following sections describe Hakunapi modules introduced on the graph above in more details.

## Core features

### Hakunapi-core

The `hakunapi-core` module provides the essential building blocks for implementing [OGC API Features](https://ogcapi.ogc.org/features/) compliant services in Java. It handles HTTP request routing, feature collection management, and serialization to supported output formats such as GeoJSON, GeoPackage and GML.

The module abstracts data access, allowing integration with various spatial databases like PostGIS and GeoPackage. It supports filtering and querying features using CQL2, and enables coordinate reference system transformations. The core also manages API metadata, conformance classes, and error handling.

Telemetry and logging are integrated for monitoring and diagnostics. Comprehensive test utilities are included to facilitate robust API development.

### OGC API Features support

[OGC API Features](https://ogcapi.ogc.org/features/) developed by the [Open Geospatial Consortium (OGC)](https://www.ogc.org/) is an open standard for serving, querying, and accessing vector geospatial data (features) over the web using RESTful APIs and standard web technologies.  

Most important standard parts (approved as stable by OGC and these are also supported by Hakunapi):
- **Part 1 (Core):** Specifies the base HTTP API for listing feature collections, retrieving features, and accessing individual feature items; defines standard resource paths, basic queries (such as bounding box and property filtering), and JSON and GeoJSON output formats.
- **Part 2 (Coordinate Reference Systems by Reference):** Adds mechanisms to declare and request features in different coordinate reference systems (CRS) by referencing EPSG codes or similar identifiers in requests and responses.
- **Part 3 (Filtering & Queries):** Defines advanced filtering capabilities, including CQL2 query support, enabling expressive property, spatial, and temporal filters in API requests for more granular data access.

The support in Hakunapi for these standard parts is implemented mostly in the `hakunapi-core` module. Output formats are implemented in separate modules, and introduced later on this document. Part 3 also uses the  CQL2 query lanuage that is described in the next section.

Hakunapi has also initial partial support for the following draft standard part (enhancing support is identified in [Hakunapi roadmap 2025](https://github.com/nlsfi/hakunapi/issues/139)):

- **Part 5 (Schemas):** Standardizes how data schemas are described and made available via the API, ensuring clients can discover and understand the structure and attributes of feature data, which facilitates interoperability and dynamic client integration.

### CQL2 support

OGC [Common Query Language 2 (CQL2)](https://www.ogc.org/standards/cql2/) is an open standard for expressing queries against geospatial data and services. It offers a modern, flexible syntax that supports filtering, sorting, and complex spatial or temporal operations. Human-readable text format and a concise JSON encoding are defined syntax choices.

The `hakunapi-cql2` module implements support for the CQL2, enabling advanced filtering and querying of spatial and non-spatial data. It provides a parser and evaluator for CQL2 expressions, allowing clients to perform complex queries using standard syntax. The module integrates seamlessly with the core, ensuring that filters are efficiently applied to underlying data sources.

The `hakunapi-cql2-functions` module extends CQL2 capabilities by providing a comprehensive set of built-in and custom functions. These functions support spatial, temporal, and attribute-based operations, enhancing the expressiveness of queries. The module is designed for extensibility, allowing developers to register additional functions as needed for specific use cases.
  
## Data sources

### PostGIS

[PostGIS](https://postgis.net/) is an open-source spatial database extension for PostgreSQL that enables advanced geospatial data storage, querying, and analysis directly in the database. It supports rich geometry types, spatial indexing, high-performance spatial operations, standards-compliant functions, and seamless integration with GIS tools for scalable, efficient management of geographic information.

The `hakunapi-source-postgis` module adds [PostGIS](https://postgis.net/) support to Hakunapi. You can generate feature types by mapping tables/views using Hakunapi configuration file or by application specific customized Java code. Attribute mapping, geometry type selection, and exposing selected columns are supported. Performance is optimized via spatial indexes.

Main features:
- Semi-automatic feature type generation from tables/views
- Manual schema definition for full control
- Geometry column and type mapping
- Attribute filtering and mapping
- Custom SQL for advanced feature types
- Schema overrides and customizations
- Performance optimizations using spatial indexes

Please note that semi-automatic feature type generation for attributes is enabled when configured with `"properties": "*"` or left empty. You must still provide basic configuration for ID, geometry, and the table/view. Full automation (no config file at all) is not currently available, but most of the schema can be inferred.

### GeoPackage

[GeoPackage (GPKG)](https://www.geopackage.org/) is an open, standards-based, SQLite-backed file format for storing and transferring geospatial data—including vector features, tile imagery, and attributes—in a single portable container.

The `hakunapi-source-gpgk` module adds support for [GeoPackage (GPKG)](https://www.geopackage.org/) as a data source in Hakunapi. It allows serving geospatial features from GPKG files, with attribute and geometry mapping similar to other Hakunapi source modules. You can configure which tables/layers to expose, control attributes, and optimize queries for spatial access.

Configuration requires specifying the GPKG file and layers to expose. Semi-automatic attribute mapping is supported, but some minimal setup is needed for IDs and geometry columns.

Key differences between PostGIS and GeoPackage support in Hakunapi:

| Capability                    | PostGIS                                                | GeoPackage                                        |
|-------------------------------|-------------------------------------------------------|---------------------------------------------------|
| Backend Type                  | Live PostgreSQL/PostGIS database (JDBC)               | Local file-based GeoPackage (SQLite)              |
| Configuration                 | DB connection, schema, credentials                    | File path, layer/table names                      |
| Schema Discovery              | Semi-automatic, needs ID/geometry config              | Reads layers/columns from file, minimal mapping   |
| Spatial Index Handling        | Uses DB-level spatial indexes                         | Uses file-based spatial indexes if present        |
| SQL Customization             | Supports custom SQL, joins, calculations              | Limited to SQLite queries, less join support      |
| Multi-table/Join Support      | Advanced multi-table joins supported                  | Generally single-layer/table per feature type     |
| Transaction/Update Semantics  | Supports transactions and live data updates           | Read-oriented, file updates require replacement   |
| SRID/Geometry Handling        | Flexible SRID, multiple geometry types per schema     | Layer-based geometry, SRID fixed per layer        |
| Performance & Scalability     | High (large datasets, concurrency)                    | Limited by file access, best for small datasets   |
| Deployment & Integration      | Server/multi-user, scalable                          | Portable/offline, single-user scenarios           |

### Byte access for file-backed sources (community)

[`hakunapi-bytes`](../../src-community/hakunapi-bytes/README.md) *(community module)* is a shared layer through which file-backed sources read their bytes: a local file (pread by default, mmap or read whole into memory opt-in) or a remote one over HTTP Range requests, with a shared block cache and adaptive read-ahead. It also reads an entry of a SOZip (seek-optimized ZIP) archive in its uncompressed form, with random access, over either. Reads copy into a buffer the caller owns; a memory-mapped or in-memory file additionally offers zero-copy access. On top of either, `ByteWindow` lets a consumer that parses in place read ranges of any source as one segment, as if the file were mapped. The FlatGeobuf source reads through it. It requires Java 22+ (the FFM API) and is built only on a 22+ JDK; its only dependency is `slf4j-api`.

### FlatGeobuf *(community module)*

[FlatGeobuf](https://flatgeobuf.org/) is a binary encoding of geographic features in a single file, with an optional packed Hilbert R-tree spatial index, designed for streaming and for random access over HTTP Range requests.

The [`hakunapi-source-flatgeobuf`](../../src-community/hakunapi-source-flatgeobuf/README.md) module serves one collection per `.fgb` file, read through `hakunapi-bytes` from the local file system, over HTTP, or from an entry of a SOZip archive. The schema is read from the file header, so a collection needs only the file (`db`) and the id column (`id.mapping`). Only Polygon and MultiPolygon geometries are currently supported. The module reads files with the FFM API and is therefore built and usable on Java 22 or later only. The module is not bundled in the reference `hakunapi-simple-webapp-jakarta` war; add it as an explicit dependency of your own deployment and select it with `db.classes`.

## OGC API - Records (community)

[`hakunapi-records`](../../src-community/hakunapi-records/README.md) *(community module)* serves record catalogs as an OGC API - Records Searchable Catalog, next to Features and Tiles or alone. The records come from a `RecordSource` the application writes, which also decides who sees what. It plugs into `hakunapi-simple-servlet-jakarta` through the `ApiExtensionFactory` extension point and publishes nothing without `records.source`. It is not bundled in the reference webapp. It depends on `hakunapi-simple-servlet-jakarta`, `hakunapi-html`, `hakunapi-geojson`, `jackson-databind`, `swagger-models` and `slf4j-api`; it adds no new third-party dependency.

## OGC API - Tiles (community)

[`hakunapi-tiles-core`](../../src-community/hakunapi-tiles-core/README.md) *(community module)* holds the OGC API - Tiles model, the `tiles.*` configuration parsing and the `VectorTileSource` and `MapTileSource` extension points.

[`hakunapi-tiles-servlet-jakarta`](../../src-community/hakunapi-tiles-servlet-jakarta/README.md) *(community module)* serves the tiles over HTTP. It plugs into `hakunapi-simple-servlet-jakarta` through the `ApiExtensionFactory` extension point, so it is enabled by being on the classpath, and publishes nothing when no tile layer is configured. It depends on `hakunapi-tiles-core`, `hakunapi-simple-servlet-jakarta`, `swagger-models` and `slf4j-api`.

[`hakunapi-tiles-source-vectortile`](../../src-community/hakunapi-tiles-source-vectortile/README.md) *(community module)* is a `VectorTileSource` that renders Mapbox Vector Tiles in-JVM from the feature collections of a layer, one MVT layer per collection. It is found with `ServiceLoader`, so it is enabled by being on the classpath, and is not bundled in the reference webapp. It depends on `hakunapi-tiles-core` and `slf4j-api`; it adds no new third-party dependency.

[`hakunapi-tiles-source-gpkg`](../../src-community/hakunapi-tiles-source-gpkg/README.md) *(community module)* is a `MapTileSource` and a `VectorTileSource` serving the tiles stored in a GeoPackage tile pyramid, read through `sqlite-jdbc`. It is found with `ServiceLoader`, so it is enabled by being on the classpath, and is not bundled in the reference webapp. It depends on `hakunapi-tiles-core`, `slf4j-api` and `sqlite-jdbc` (already used by `hakunapi-gpkg`).

[`hakunapi-tiles-source-pmtiles`](../../src-community/hakunapi-tiles-source-pmtiles/README.md) *(community module)* is a `MapTileSource` and a `VectorTileSource` serving the tiles of a PMTiles v3 archive, read in place from a local file or over HTTP range requests. It is found with `ServiceLoader`, so it is enabled by being on the classpath, and is not bundled in the reference webapp. It depends on `hakunapi-tiles-core`, `slf4j-api` and `jackson-databind` (already used by `hakunapi-core`), which parses the archive's JSON metadata.

[`hakunapi-tiles-generator`](../../src-community/hakunapi-tiles-generator/README.md) *(community module)* is a command-line seed tool, not a server module: `TilesGenerator` writes a vector tile pyramid into a GeoPackage from the feature sources of a service configuration, and `PMTilesConvert` turns such a pyramid into a PMTiles v3 archive. Run `TilesGenerator` with its jar (`java -cp <jar> fi.nls.hakunapi.tiles.generator.TilesGenerator <service.properties> <control.properties> <output.gpkg>`), and `PMTilesConvert` the same way with its main class and `<pyramid.gpkg> <table> <output.pmtiles>`. It depends at compile time on `hakunapi-tiles-core`, `hakunapi-tiles-source-vectortile`, `hakunapi-gpkg`, `hakunapi-cql2` and `hakunapi-tiles-source-pmtiles`, and at runtime on `hakunapi-crs-properties`, which is loaded with `ServiceLoader` and not imported, and `hakunapi-proj-gt`, the default projection factory, loaded by class name. Its only test dependency is `junit`. It is not bundled in the reference webapp.

[`hakunapi-tiles-source-wmts`](../../src-community/hakunapi-tiles-source-wmts/README.md) *(community module)* is a `MapTileSource` that proxies the tiles of an upstream WMTS verbatim. It is found with `ServiceLoader`, so it is enabled by being on the classpath, and is not bundled in the reference webapp. It depends on `hakunapi-tiles-core` and `slf4j-api`; it adds no new third-party dependency.

## Output data formats (stable)

### GeoJSON

[GeoJSON](https://geojson.org)​ is a widely used open standard format for encoding geographic data structures, including geospatial features and geometries, in JSON. By default it supports only WGS 84 geographic coordinates (longitude, latitude), and optionally a third coordinate representing an elevation (when given it must be related to the WGS 84 reference ellipsoid).

[OGC API Features](https://ogcapi.ogc.org/features/) Part 2 specifies the role of GeoJSON as the default output format and how WGS 84 data is serialized. The part 2 specifies mechanisms how queries, responses and metadata may contain coordinates and geometries in other coordinate systems too. 

The `hakunapi-geojson` module implements output writer for this format (the media type `application/geo+json`) as specified by GeoJSON and OGC API Features standards. All GeoJSON compliant data structures including features, feature collections, properties and geometries (Point, LineString, Polygon, MultiPoint, MultiLineString, MultiPolygon and GeometryCollection) are supported. Coordinate support for alternative (other than WGS84) coordinate systems is provided too.

The output writer produces also OGC API Features specific metadata fields (like next and alternative encoding links, number of features, etc.) under GeoJSON Feature collection element in a GeoJSON file.

Classes `OutputFormatGeoJSONTextSeq` and `OutputFormatNDGeoJSON` implemented by the module add support also to [GeoJSON Text Sequences](https://datatracker.ietf.org/doc/html/rfc8142) and [Newline-delimited GeoJSON](https://stevage.github.io/ndgeojson/) variants.

### HTML

As specified by the [OGC API Features](https://ogcapi.ogc.org/features/) Part 1, it's recommened for feature services to provide also supoort for [HTML 5](https://html.spec.whatwg.org/) encoding (the media type `text/html`) as an output format.

This support is implemented by the `hakunapi-html` module and it can be enabled in a Hakunapi feature service using a configuration line like `formats=geojson,html`. HTML is not served, nor advertised, unless it is enabled this way; without it requests with `Accept: text/html` get JSON. An user receives HTML content when the `f=html` URL parameter or the `Accept` header with `text/html` is available in a request.

The HTML content produced includes an interactive Leaflet map by default, with features visualized on a configurable tile layer and displayed in a data table. Maps work with any coordinate system configured via proj4 definitions and per-SRID tile settings, handling both geographic and projected CRS transparently. The HTML templates are customizable and can be extended or replaced for application-specific needs. 

The map on the items and item pages is a demo feature. A background tile layer is shown only when an open tile service fits the CRS of the page: OpenStreetMap by default for geographic CRSs and EPSG:3857, or the service configured for the CRS with `formats.html.<srid>.tileUrl` (also `tileAttribution`, `tileOriginX`, `tileOriginY`; `formats.html.tileUrl` applies to all CRSs). For any other CRS, such as EPSG:3067 or ETRS-GKnn without configuration, only the feature geometries are drawn. For example, the National Land Survey of Finland services are configured per CRS: WGS84_Pseudo-Mercator tiles for geographic CRSs and EPSG:3857, ETRS-TM35FIN tiles (with the tile origin) for EPSG:3067, 3903 and 10774, see `docker/cfg/addresses.properties`. The NLS services require an API key.

### GeoPackage

The [GeoPackage (GPKG)](https://www.geopackage.org/) output format (the media type `application/geopackage+vnd.sqlite3`) is supported by the `hakunapi-gpgk` module. When needed it must be enabled using a configuration like `formats=geojson,gpgk`. The implementation supports outputting same feature, feature collection, property and geometry objects (Point, LineString, Polygon, MultiPoint, MultiLineString, MultiPolygon and GeometryCollection) as GeoJSON writer too. The CRS definition (WKT) written to `gpkg_spatial_ref_sys` comes from the collection's projection factory (`ProjectionTransformerFactory.getWKT`), so the module itself has no GeoTools dependency. 

Currently [OGC API Features](https://ogcapi.ogc.org/features/) does not specify anything related to GPGK. Some feature service metadata (like next links) cannot be written in content payload like in the case of the default GeoJSON output. Such metadata should be provided as HTTP headers (an optional capability specified by OGC API Features), but support in Hakunapi is still an [upcoming feature](https://github.com/nlsfi/hakunapi/issues/91).

### CSV / WKT

The `hakunapi-csv` module implements an output format writer that generates a CSV text document (the media type `text/csv; charset=UTF-8"`). Geometries are written as specified by [Well-known text representation of geometry (WKT)](https://en.wikipedia.org/wiki/Well-known_text_representation_of_geometry).

Use a configuration like `formats=geojson,csv` to enable the format in your feature service.

## Output data formats (not fully supported)

### JSON-FG

[OGC Features and Geometries JSON (JSON-FG)](https://github.com/opengeospatial/ogc-feat-geo-json) is a draft specification by OGC that aims to enhance GeoJSON with richer semantics, better support for coordinate reference systems (CRS), multi-feature and multi-geometry handling, additional geometry types, and the ability to encode additional metadata and properties directly within the JSON structure.

In Hakunapi the `hakunapi-jsonfg` module extends the basic GeoJSON support (as provided by `hakunapi-geojson`) with initial and partial support for JSON-FG.

However the implementation is not final yet as the draft standard and there has been changes on it also in 2025 (see JSON-FG issue [#136 Path to 1.0](https://github.com/opengeospatial/ogc-feat-geo-json/issues/136)).


## Content encoding (community)

[`hakunapi-encoding-zstd-jakarta`](../../src-community/hakunapi-encoding-zstd-jakarta/README.md) *(community module)* compresses responses with zstd for the clients that accept it and with gzip for the others. Registered by the application in place of `GzipFilter`.

## Output data formats (community modules)

The formats below are provided by community modules under `src-community/`. They are not
bundled in the reference `hakunapi-simple-webapp-jakarta` war since Hakunapi 2.0.0, so
enabling one also requires adding the module as an explicit dependency of your own
deployment. See each module's own README for details.

### GML (3.1.1/WFS 1.1.0)​

A partial and unsupported capability for the Geography Markup Language (GML), version 3.1.1, is provided too (the media type `text/xml; subtype=3.1.1`). Only Point, LineString and Polygon geometries are supported. See the module [`hakunapi-gml`](../../src-community/hakunapi-gml/README.md) for more information. Note that this module currently does not register its output format factory via `META-INF/services`, so the `gml` id cannot be enabled through the `formats` configuration as-is (see [issue #173](https://github.com/nlsfi/hakunapi/issues/173)).

This is a legacy module with no active submitters, and it implements only one very specific GML 3.1.1 / WFS 1.1.0 encoding rather than general GML support. It still serves that single use case and is kept building, but it is not developed further and is not a supported capability - do not expect it to fit a different GML or WFS requirement without extending it.

### ElasticSearch Bulk API JSON

[ElasticSearch Bulk API](https://www.elastic.co/docs/api/doc/elasticsearch/operation/operation-bulk) expects newline-delimited JSON (NDJSON). Hakunapi has support for this variant, and it uses the media type `application/x-ndjson` when writing such content. See the module [`hakunapi-esbulk`](../../src-community/hakunapi-esbulk/README.md) for details. The id `esbulk` can be used to enable this format in a feature service.

Common geometry types (Point, LineString, Polygon, MultiPoint, MultiLineString and MultiPolygon) are supported, but GeometryCollection is not.

### FlatGeobuf

The [`hakunapi-flatgeobuf`](../../src-community/hakunapi-flatgeobuf/README.md) *(community module)* writes [FlatGeobuf](https://flatgeobuf.org/) (the media type `application/flatgeobuf`), in two variants: `fgb` writes the features to temp files in a configured directory (`formats.fgb.dir`) and sends a file with a packed Hilbert R-tree spatial index once all are read, as `ogr2ogr` would; `fgb-stream` streams the file feature by feature without an index. One request writes one collection. Being binary, coordinates are copied rather than formatted. It has no dependencies beyond `hakunapi-core`.

### Lohko

The [`hakunapi-lohko`](../../src-community/hakunapi-lohko/README.md) *(community module)* writes the features of a GeoJSON response as binary columns, in blocks of up to 1000 features (`lohko`, the media type `application/vnd.hakunapi.lohko`). It is for applications that read features by script: smaller than GeoJSON, usable before the response has ended, and a response that was cut off can be told from a whole one. The format is described in the module's README.

### Jackson Smile (GeoJSON)

The [`hakunapi-smile`](../../src-community/hakunapi-smile/README.md) module provides an unofficial support for the Jackson Smile (GeoJSON) output format (the media type `application/x-jackson-smile`). Use a configuration like `formats=geojson,smile` to enable this format.

It's based on the [Jackson Smile](https://en.wikipedia.org/wiki/Smile_(data_interchange_format)) data interchange format, that according to the source *can also be considered a binary serialization of the generic JSON data model, which means tools that operate on JSON may be used with Smile as well, as long as a proper encoder/decoder exists for the tool*.

The Hakunapi implementation writes GeoJSON objects (feature collections, features, geometries, properties) in the Jackson Smile encoding as described above.

## Additional features

### Coordinate transformations

The `hakunapi-core` module defines the `ProjectionTransformer` interface as a coordinate transformation abstraction.

The two modules implementing this interface are shortly described below.

`hakunapi-proj-gt`
- the implementation is based on [GeoTools - The Open Source Java GIS Toolkit](https://geotools.org/), at least following classes are utilized:
  - [org.geotools.referencing.CRS](https://docs.geotools.org/stable/javadocs/org/geotools/referencing/CRS.html)
  - [org.geotools.api.referencing.crs.CoordinateReferenceSystem](https://docs.geotools.org/latest/javadocs/org/geotools/api/referencing/crs/CoordinateReferenceSystem.html)
  - [org.geotools.api.referencing.operation.MathTransform](https://docs.geotools.org/latest/javadocs/org/geotools/api/referencing/operation/MathTransform.html)
- see GeoTools documentation about [CRS](https://docs.geotools.org/latest/userguide/library/referencing/crs.html) for reference
- GeoTools also uses [The EPSG dataset](https://epsg.org/), see related GeoTools document about [EPSG database usage](https://docs.geotools.org/stable/userguide/library/referencing/epsg.html) in coordinate transformations  
- Hakunapi depends on the `gt-epsg-hsql` module of GeoTools 
- in Hakunapi when using this module, coordinate transformations are fully based on GeoTools, but there are some logic coded to optimize how GeoTools transformations are called (for example related to CRS84 (WGS84) and ETRS89 geographic coordinates)

[`hakunapi-proj-jhe`](../../src-community/hakunapi-proj-jhe/README.md) *(community module)*
- not bundled in the reference webapp since Hakunapi 2.0.0; add it as an explicit dependency and select it with `proj=fi.nls.hakunapi.proj.jhe.JHeProjectionTransformerFactory`
- custom coordinate tranformations with all code bundled on this module without external dependencies
- supports EUREF-FIN based coordinate refence system commonly used in Finland, and transformations to/from the WGS84 reference too
  - EPSG:4258 (EUREF-FIN)
  - EPSG:3067 (ETRS-TM35FIN)
  - EPSG:3046-3048 (ETRS-TMnn)
  - EPSG:3873-3885 (ETRS-GKnn)
  - EPSG:4326 (WGS84 geographic coordinates)
  - EPSG:3857 (WGS84 Web Mercator)

### Telemetry

Telemetry functionality in Hakunapi is meant for usage analysis. The logged data can be used also for billing on paid API usage. However Hakunapi provides only usage analysis and logging, but no any billing related business-specific features.

The core telemetry abstraction is defined in the `hakunapi-core` module through several key interfaces like `ServiceTelemetry`, `RequestTelemetry` and `TelemetryFactory`. 

Hakunapi provides a telemetry implementation that can be configured using the `telemetry.mode` configuration property. When no configuration is set then the `ServiceTelemetry.NOP` implementation is used (that do not log anything).

The `hakunapi-telemetry` module (use `log-json` for the mode in configuration) provides a simple JSON-based logging implementation that writes telemetry data to log files.

## Webapps and servlets

### Java versions

Hakunapi code modules require Java 21 as minimum. Other Java versions are not currently tested.

Community modules built on the FFM API (currently `hakunapi-bytes`, `hakunapi-source-flatgeobuf`, `hakunapi-source-duckdb` and `hakunapi-encoding-zstd-jakarta`) require Java 22+. They are built only when Maven runs on a 22+ JDK (the `ffm` profile in `src-community/pom.xml`), so a Java 21 build skips them.

The support for Java 8 was dropped in 2023, see issue [#17](https://github.com/nlsfi/hakunapi/issues/17).

### About servlet frameworks

Hakunapi targets [Jakarta EE](https://jakarta.ee/) for servlet webapp support. Jakarta EE is actively developed, widely supported, and future-proof for new and modernized applications.

### Hakunapi webapp and servlet modules

The webapp and servlet modules can be categorized as:
* `hakunapi-simple-servlet`: core servlet classes, used for implementing customized web applications with logic written in Java code
* `hakunapi-simple-webapp`: ready-to-deploy web application, add only configuration
* `hakunapi-simple-webapp-test`: testing for the simple webapp

`hakunapi-simple-webapp-jakarta` bundles a broad set of source, format and projection modules to cover the typical use case out of the box. If a deployment only needs a subset of those modules — for example just PostGIS + GeoJSON + HTML, without GeoPackage, JSON-FG, Smile, ES-bulk or CSV — it is recommended to build a custom `-webapp` project: depend on `hakunapi-simple-servlet-jakarta` (and `hakunapi-simple-webapp-jakarta:classes` if you want to reuse the bootstrap), and add only the source/format/projection modules you actually use. This keeps the deployable WAR small and avoids pulling in unused dependencies.

See details in following sections.

### Jakarta EE webapps

As described in the official [Javax to Jakarta](https://jakarta.ee/blogs/javax-jakartaee-namespace-ecosystem-progress/) namespace migration design document, Jakarta EE 8 was still fully compatible with the Java EE 8 specification. Jakarta EE 9 introduced the new namespace (*.jakarta) and that was completed in the Jakarta EE 10 specification.  

Suggested minimum requirements for [Jakarta EE](https://jakarta.ee/) based Hakunapi web applications are Java 21 and Jakarta EE 10. Use Jakarta EE 10+ compliant servlet containers like [Apache Tomcat](https://tomcat.apache.org/) version 10+ (see also a more detailed summary of [Tomcat versions](https://tomcat.apache.org/whichversion.html)) or [Eclipse Jetty](https://jetty.org/) 12+.

Hakunapi modules (under `webapp-jakarta`) supporting Jakarta EE are described below.

`hakunapi-simple-servlet-jakarta`:
Provides the basic servlet implementation and reusable servlet classes that power the simple webapp, abstracting common HTTP request handling, routing, and response generation for OGC API Features. Developers use this module to extend, customize, or embed Hakunapi’s geospatial API logic into their own Jakarta servlet containers.

`hakunapi-simple-webapp-jakarta`:
This module provides a lightweight, ready-to-deploy Jakarta Servlet-based web application for serving OGC API Features using Hakunapi's core capabilities. It is designed for rapid prototyping, demonstration, or small-scale production services where simplicity and minimal configuration are desired. Use this as a starting point for custom geospatial API deployments with little overhead.

`hakunapi-simple-webapp-test-jakarta`:
A companion module focused on integration and functional testing for the simple webapp, including sample datasets, mock configurations, and test utilities.

In summary these modules are intended to be assembled for building, testing, and operating Jakarta Servlet-based OGC API services with Hakunapi. The `simple-servlet` module supplies core servlet classes; `simple-webapp` wraps them into a complete, runnable webapp; `simple-webapp-test` enables thorough testing of that webapp. Together, they streamline geospatial API development from prototype through production.

## Testing

### Configuration tests

See the module `hakunapi-config-test`.

