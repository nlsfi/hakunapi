# Changelog

- A CSV string property longer than about 8 kB as UTF-8 is written in pieces instead of failing the response with `ArrayIndexOutOfBoundsException`.
- HTML output formats numbers into a per-thread buffer. The default degree and metre formatters shared one buffer between concurrent requests, so a number on one page could come out with digits from another.
## Unreleased

### Changes

- New community module `hakunapi-source-duckdb` (Java 22+): a `SimpleSource` (type `duckdb`) serving GeoParquet files, local or over `https://` / `s3://`, through DuckDB and its `spatial` extension. It calls the system's `libduckdb` (1.2 or newer) through FFM and ships no DuckDB itself; `duckdb.*` keys set the library path, memory limit, threads, extension and temp directories and S3 credentials/endpoint. A GeoParquet 1.1 bbox covering column is used for row-group pruning with every spatial filter but disjoint, and columns are published as not null from the parquet schema or statistics. Every identifier is quoted, DuckDB can read only the files of the configured collections, and a query is interrupted after DuckDB has worked on it for `duckdb.query_timeout` seconds (default 300; 0 = no limit). A query that fails in the middle fails the response instead of ending it early. `duckdb.enable_http_metadata_cache=true` saves requests for remote files that never change under their URL. `table` accepts a comma separated list of files served as one collection; they, and the files of a glob, must have the same column names and types, otherwise startup fails. Built only on a 22+ JDK (`ffm` profile). Not part of the reference webapp.
- Database queries of the PostGIS and GeoPackage sources are now logged at `DEBUG` instead of `INFO`, using parameterized logging so the statement is only rendered when `DEBUG` is enabled. To see queries, enable `DEBUG` for the `fi.nls.hakunapi.simple.postgis` (PostGIS) or `fi.nls.hakunapi.source.gpkg` (GeoPackage) logger. The per-statement zero-copy blob fallback message in `SqliteBlobReader` is also logged at `DEBUG`.
- `ValueProvider` gained `getPrimitiveBoolean`/`getPrimitiveInt`/`getPrimitiveLong`/`getPrimitiveFloat`/`getPrimitiveDouble`, used by the GPKG and PostGIS sources to read BOOLEAN/INT/LONG/FLOAT/DOUBLE feature values without boxing. They are `default` methods that unbox the existing boxed accessors, so custom `ValueProvider` implementations keep working unchanged; overriding them avoids one boxed value per attribute per feature. Callers must check `isNull(int)` first — the return value is unspecified for a null value. The id property writer reads the same primitive accessors and no longer boxes the feature id, and its per-row branch on the id type is resolved when the writer is built.
- New community module `hakunapi-tiles-source-wmts`: a map tile source that proxies the tiles of an upstream WMTS. A fetch is bounded in time and size, only raster images and addresses within the tile matrix set are accepted, the upstream's `Cache-Control`, `ETag` and `Age` are kept, and an API key in the URL stays out of the logs. An application can supply its own fetch (`WmtsUpstream`). Not part of the reference webapp.
- New community module `hakunapi-records`: OGC API - Records - Part 1, Searchable Catalog, next to Features and Tiles or without them. The records come from a `RecordSource` that the application writes, and which decides on every request who sees what. Not part of the reference webapp.
- Optional `attribution` (source credit, may contain HTML) for the service (`api.attribution`), collections (`collections.<id>.attribution`) and map tile layers (`tiles.layers.<id>.attribution`), published on the landing page, collections, tilesets, TileJSON and HTML pages. The first two can be translated in the `locale` catalogs. A collection's tilesets fall back to the service's.
- Optional `keywords` for the service (`api.keywords`) and collections (`collections.<id>.keywords`), comma separated and translatable, published on the landing page and in the collections, in JSON and HTML.
- Items pages of offset pagination have a `prev` link.
- Custom `featureCollection.ftl` and `feature.ftl` templates get `service`, `basePath` and `basePathTrailingSlash` like the other pages, and the `/items` page also the language.
- With an `error.ftl` in `formats.html.dir` a client that prefers HTML gets errors as that page. Without one errors are JSON as before.
- Optional query parameter `geometry-mode` (`full`, `bbox`, `none`) for the items of a collection, turned on with `getfeatures.geometry-mode=true`. `bbox` gives `"geometry": null` and a `bbox` in the CRS of the response, `none` leaves the geometry out of the query too. For the GeoJSON formats, others ignore it.
- `FeatureType.getVersion()`: a collection that tells its version has a weak `ETag` on its items, and `If-None-Match` is answered with 304 without a query.
- `hakuna.gzip.level` (1-9, default 5) sets the compression level of gzip responses.
- `If-None-Match` on a tile is answered with 304. The `ETag` of a tile follows its content instead of its position and size.
- GeoJSON and JSON-FG output write static properties (`mapping='literal'`) from bytes encoded once per collection and number formatter, instead of escaping and formatting the same key and value for every feature. Output is byte-identical.
- The JSON writer reuses its 64 kB output buffer per thread instead of allocating one per response, about 65 kB less allocation per JSON/GeoJSON/HTML features response. Each thread that has written JSON keeps one buffer (≈ 12.5 MB with Tomcat's default 200 worker threads).
- The simple property types (`HakunaPropertyInt`, `...Long`, `...Timestamp`, `...Geometry`, ... and `HakunaPropertyJSON`) write their value themselves instead of through a `HakunaPropertyWriter` lambda: one interface call per property per feature instead of two. Each gets a constructor without the writer (`HakunaPropertyGeometry` takes `isDefault` instead). The writer constructors stay and are still honoured (id, `HakunaPropertyWriters.HIDDEN`, a source's own writer); passing `null` to them means the property writes itself, except for `HakunaPropertyGeometry`, `HakunaPropertyArray` and `HakunaPropertyComposite`, which require a writer there. `HakunaPropertyGeometry.withGeometryType` copies a geometry property with another type. Output is unchanged.
- CSV output is buffered in 64 kB instead of 8 kB, like GeoJSON. A large geometry-heavy CSV response takes noticeably less server CPU, mostly kernel time, and is now faster than the same GeoJSON response. Output bytes are unchanged.
- New community module `hakunapi-encoding-zstd-jakarta` (Java 22+): responses in zstd for the clients that accept it, in gzip for the others. GeoJSON comes out as small as with gzip in a quarter to a seventh of the compression time. It calls the system's `libzstd` through FFM and ships none itself; without the library responses are gzipped as before. Registered by the application in place of `GzipFilter`, it also reads the weights of `Accept-Encoding` and adds `Vary: Accept-Encoding`. Not part of the reference webapp.
- New community module `hakunapi-lohko`: an output format (`f=lohko`, `application/vnd.hakunapi.lohko; version=1`) for applications that read features by script. The same features and values as in GeoJSON, as binary columns in blocks of up to 1000 features that a client can use before the response has ended; the end of a whole response is marked, so one that was cut off can be told. 33-50 % smaller than GeoJSON in our measurements when both are compressed with zstd. The format is described in the module's README. List it after `json`, so that it is not the answer to `Accept: */*`. Not part of the reference webapp.
- `TilesApiExtension.hasCollectionVectorTilesets()` and `servesMvt()` are `protected` instead of `private`. A subclass whose `TilesServiceConfig` resolves its layers at request time can override them to have the collection tile resources, the MVT conformance class and `f=mvt` registered even when no layer exists at startup.
- `PMTilesArchive.open(reader, header, rootDirectory)` opens an archive whose header and root directory the caller already has, without reading anything. `PMTilesHeader` tells the archive's min and max zoom and where its metadata is.
- `ApiExtension` can add top-level properties to the feature collections (`getCollectionPropertySchemas`, `getCollectionProperties`) and is told on whose behalf its collections are asked (`RequestContext`). The new methods have defaults.

### Fixes

- The HTML page title of `/collections`, `/collections/{collectionId}`, `/collections/{collectionId}/queryables` and `/conformance` shows the service title in the requested language, as the landing page already did, instead of the default language.
- A string property longer than 64 kB as UTF-8 is written in JSON output. It used to fail the response with `ArrayIndexOutOfBoundsException`.
- JSON output escapes every control character (U+0000-U+001F) in string values, as RFC 8259 §7 requires: `\b \t \n \f \r` as before, the rest as `\u00XX`. They used to be written raw, which made the response unparseable.
- HTML is only enabled when `formats` registers an `html` output format. Without a `formats` setting the service now serves JSON/GeoJSON only: a browser's `Accept: text/html` no longer causes HTTP 500 (`MessageBodyWriter not found`), and HTML is no longer advertised in conformance classes, links, `f` values or the OpenAPI document. `f=html` returns 400 in that case. Fixes #257.
- Spatial values in a `filter` (geometry and `BBOX` literals) are read in the axis order of `filter-crs`, matching how `bbox` already treats `bbox-crs`. With a lat,lon CRS such as `http://www.opengis.net/def/crs/EPSG/0/4326` the coordinates are lat,lon; previously they were read as lon,lat. Without `filter-crs` (CRS84) nothing changes.
- The OpenAPI document (`/api`) serializes `$ref`s again. Since the move to Jackson 3, every referenced parameter and schema came out as an empty object `{}`: Jackson 3 no longer treats `get$ref()` as a getter by default.
- `/collections/{collectionId}/items/{featureId}` writes the feature while the source's stream is still open. It used to read the values after closing the stream, which a source whose values are a view of its cursor does not allow.
- GeoJSON and JSON-FG features always have a `properties` member, `{}` when none is written (also with `properties=` selecting none), and GeoJSON features always have a `geometry` member, `null` for a collection without geometry. Both members are required by RFC 7946 §3.2 and were omitted before.
- `hakunapi-proj-jhe` (community module) fixes: a GKnn source (EPSG:3873-3885) to a projected target takes its zone from the source SRID, not the target, which gave NaN or wrong coordinates; EPSG:3857 to EPSG:4326/4258 returns degrees instead of radians; a transform of several points (such as a ring) converts every point, not only the first; the transformer cache is a `ConcurrentHashMap`, as it was a `HashMap` written from concurrent requests.
- The GeoPackage tile source (`hakunapi-tiles-source-gpkg`) opens its database through the SQLite driver directly instead of `DriverManager`, which does not see a driver that is only in `WEB-INF/lib`. It used to fail in such a webapp deployment.
- The Java vector tile generator (`hakunapi-tiles-source-vectortile`) filters a tile whose box reaches outside the storage CRS's area of validity by the part of the box the storage CRS can represent. It used to filter by a degenerate polygon that selected nothing, so such a low-zoom tile came out empty.
- `/items`: an `IllegalArgumentException` from an output format's response headers is now `400 Bad Request` rather than `500`.
- HTML output escapes every value it prints, for services that publish data they do not control: markup in a cell value, column name, id, title or description used to be printed as it is, scripts included. Values in scripts are written as JSON, and only `http`, `https`, `mailto` and relative URLs become links.
- The PostGIS and GeoPackage sources quote every table and column name in SQL, so columns with a parenthesis or a quote in the name work. A name containing `(` used to be added to the statement as is.
- GeoPackage output quotes table, column and spatial index names in SQL. A property name containing `"` used to fail the download, or alter the statement if the name came from someone else's data.
- The memory used for PMTiles directories is bounded, for services that open archives made by others: a directory is limited to 4 MiB and the leaf directory cache to 32 MiB.
- A response with a `Content-Length` is no longer gzipped, nor is an image other than SVG. A stored uncompressed tile went out gzipped with the uncompressed length, so the browser waited for bytes that never came. Stored uncompressed vector tiles are now sent uncompressed; store them gzipped to save transfer.
- `Content-Encoding: gzip` is only added to a response that has an entity to encode, no longer to OPTIONS, `HEAD`, 304 or a tile the container sends itself.
- The OpenAPI document (`/api`) is built separately for each request. Concurrent requests filled the same maps, and parameters of a collection removed at runtime stayed in the document.
- The `next` link of a collection's items keeps the `properties` selection.
- PMTiles vector tiles: TileJSON and tileset metadata give the name of the layer inside the tiles, from the archive's metadata or the new `pmtiles.layer` setting, instead of the collection id.
- The HTML page of a collection without features no longer links to items, queryables and schema.
- A query that fails in the middle is no longer a response that looks complete (PostGIS, GeoPackage and FlatGeobuf sources). Before anything has been sent it is an error: 504 when the query ran out of time, 503 with `Retry-After` when the database or the connection pool is overloaded, otherwise 500. After that the connection is cut. A proxy in front should use HTTP/1.1, as HTTP/1.0 cannot tell a cut connection from the end of the response.
- A GeoPackage or HTML response that could not be written completely fails instead of being sent as it is.
- 500 responses no longer have the message of the exception, which could tell a file's address or SQL. It is in the log.
- `lang` is accepted on the items also when the service declares no languages, as on the metadata pages.
- A `filter` of only whitespace is ignored instead of failing with 500.
- The feature links of the HTML items page work also when the page's address has `offset`.
- A response that can be gzipped has `Vary: Accept-Encoding`.

### Breaking changes (migration guide)

- `HakunaGeoJSONWriter.close()` no longer writes the end of the root object. The subclass that opens the object closes it: `HakunaGeoJSONFeatureCollectionWriter` (overridable `writeFeatureCollectionEnd()`) and `HakunaGeoJSONSingleFeatureWriter`. A custom writer extending `HakunaGeoJSONWriter` directly must close its own object in `close()`. This fixes NDJSON and JSON Text Sequences, which never open one and failed in `close()` without flushing.
- `FeatureServiceConfig.getConformanceClasses()` returns a shared unmodifiable list instead of a new mutable copy per call.
- Stored tiles are sent with `Cache-Control: max-age=3600` instead of `max-age=604800, immutable`, since a tile URL does not change with its content. Set `default.tiles.layers.cacheControl` or `tiles.layers.<id>.cacheControl` for another value, for example the old one for data that never changes.
- `ProjectionTransformerFactory` has a new required method `String getWKT(int srid)`, the WKT 1 definition of a CRS the factory supports, in x/y axis order. Custom implementations must add it. `hakunapi-gpkg` uses it for `gpkg_spatial_ref_sys` and no longer depends on GeoTools (`gt-epsg-hsql`) itself; the GeoPackage output now needs a projection factory that provides WKT, as `hakunapi-proj-gt` does.
- The protected `HakunaGeoJSONWriter.propertyNameUTF8Cache` is removed; property names are now encoded once per collection in `PreparedProperties`. A subclass that used the cache must encode its names itself.
- Custom HTML templates (`formats.html.dir`) are autoescaped like the built-in ones:
  - Remove `?html` and `<#escape>`, they are now syntax errors. A template with an error fails the request; a collection or SRID specific one no longer falls back to the built-in template.
  - Inside `<script>`, replace `"${x}"` with `${jsonString(x)}` (no quotes) and the hand-built `data` of the map with `${dataJson?no_esc}`. Without this the map of an old copy does not work.
  - Print a link from data only `<#if isSafeUrl(url)>`, and ids in paths with `?url`.
- HTML written on purpose in titles and descriptions is shown as text on the HTML pages.
- An unknown collection on `/collections/{collectionId}/items` (GET and HEAD) and `/collections/{collectionId}/items/{featureId}` answers 404 instead of 400, as `/collections/{collectionId}` already did.
- A property `mapping` is always a column name. An SQL expression there never got past startup in the PostGIS and GeoPackage sources, but code that builds a feature type with an expression as the column no longer works.
- A non-numeric `tileOriginX`/`tileOriginY` of the HTML format fails at startup.
- An application that registers the Jersey classes itself instead of using `SimpleFeaturesApplication` must register `FailedResponseFilter`, otherwise a response that fails after its beginning still ends as if it was complete.

### Internationalization / Localization

- **Language negotiation for descriptive elements.** The landing page,
  `/collections` and `/collections/{collectionId}` honour a `lang` query
  parameter and the `Accept-Language` header, and report `Content-Language`.
  `lang` wins over `Accept-Language`; an unsupported value falls back to the
  first declared language. Titles and descriptions come from optional
  per-language catalogs declared with `locale=`:

  ```properties
  locale=en,fi
  locale.fi.path=messages_fi.properties
  ```

  A catalog is a sparse UTF-8 overlay on the main config, resolved per key, so
  partial translations are fine and a declared language needs no catalog at all.
  Only `api.title`, `api.description`, `collections.<id>.title` and
  `collections.<id>.description` may be translated; any other key fails at
  startup naming the key. Link titles are not localizable — declare one link per
  language instead, each with its own `api.links.<name>.hreflang`, which is now
  supported. See `docker/cfg/addresses.properties` for a worked example.

  Multi-language resources emit `rel=alternate` links with `hreflang`, and
  `lang` is propagated into generated links. `Link.hreflang` is now populated
  (previously never set). `/collections` advertises the union of its
  collections' languages.

  Configuring one language or none is unchanged behaviour. Not yet localizable:
  hakunapi's own English strings in JSON and HTML chrome, and the OpenAPI
  document at `/api`.

- Behaviour change to `/collections/{collectionId}/schema`: an unmatched `lang`
  parameter previously fell through to the non-localized defaults. It now falls
  back to the first configured language, as an unmatched `Accept-Language`
  already did.

- When `locale=` is configured, every `schema=` entry must resolve to a declared
  language or startup fails naming the schema. The language is
  `schema.<name>.lang`, defaulting to the schema's name, so `schema=en,fi`
  alongside `locale=en,fi` needs no change while a schema named for anything
  else must now declare its language:

  ```properties
  schema=my_schema
  schema.my_schema.path=my_schema.json
  schema.my_schema.lang=fi
  ```

  Services with no `locale=` are unaffected.

- A `schema=` entry that cannot be used now fails startup naming the file: a
  missing `schema.<name>.path`, a file that does not exist or cannot be read,
  and a file that is not valid JSON or whose root is not an object. Previously
  the first three were skipped with a warning (a missing file only at debug
  level), so the service started without the schema's titles.

### Functional changes

- An unknown `crs`, `bbox-crs` or `filter-crs` SRID returns 400 instead of 500, and a collection `srid` missing from the global `srid` fails startup with a message naming both.
- New extension point `ApiExtensionFactory` (`fi.nls.hakunapi.core.extension`), found with `ServiceLoader`: a module on the classpath can add conformance classes, operations, landing page and collection links, collections not backed by a feature type, `f` values and OpenAPI schemas to the reference webapp without subclassing `HakunaContextListener`. A factory returns `null` when nothing is configured for it; one that throws fails startup. Extensions are `Closeable` and closed with the context. `CollectionInfo` gains `setItemType` so an extension can publish a collection that is not a feature collection. Nothing in this repository implements it yet.
- The `f` query parameter error (400) now lists every accepted value: metadata formats, configured output formats and those added by API extensions, not only the metadata formats.
- Fixed CSV output (`f=csv`) failing with a NullPointerException on the first geometry or floating-point value: no number formatter was ever set. CSV now uses the GeoJSON defaults: coordinates with 3 decimals for metres and 7 for degrees, double properties with up to 8 and float properties with up to 5.
- New community module `hakunapi-bytes` (Java 22+): a shared byte access layer for file-backed sources, covering local files (pread, or mmap or a whole-file in-memory copy as an opt-in) and HTTP Range with a shared block cache and adaptive read-ahead. It also reads an entry of a SOZip (seek-optimized ZIP) archive with random access, locally or over HTTP, and opens a location written in GDAL's `/vsizip/` / `/vsicurl/` syntax. `ByteWindow` gives a consumer that parses in place (the FlatGeobuf source) a range of any source as one `MemorySegment`: the whole file when mapped, otherwise the window's own buffer with adaptive read-ahead. The FlatGeobuf source reads through it. It is built only on a 22+ JDK, via the new `ffm` profile in `src-community/pom.xml`.
- GeoJSON date and timestamp properties are written straight into the output buffer instead of via an intermediate `String`, cutting ~17% off the write time of a date-bearing feature collection. Output bytes are unchanged.
- Ordinates and fixed-decimal numbers are formatted eight digits at a time (SWAR) instead of one at a time, for every output format writing through `DefaultFloatingPointFormatter` (GeoJSON, JSON-FG, HTML, CSV). Output bytes are unchanged, with one fix: a custom `formatter.*` setting whose minimum decimal count is 1 or more no longer keeps one extra trailing zero (`0.5` rather than `0.50` for minimum 1, maximum 2).
- `FloatingPointFormatter` has new default `writeOrdinates` methods that format a coordinate's 2-4 ordinates in one call. `DefaultFloatingPointFormatter` uses them to convert two short digit groups at once (both integral parts in degrees, both fractions in metres). The default metre (0-3 decimals) and degree (0-7 decimals) settings take specialised paths, metres with the fraction read from a table. Existing implementations keep working unchanged. Callers of the `byte[]` methods must leave room for the widest value, not just the bytes written: `DefaultFloatingPointFormatter` now stores whole 8-byte words and may write up to 18 bytes from the offset (37 for an x, y pair) whatever offset it returns. All writers in this repository already reserve more than that.
- JSON-FG: the m ordinate of a 4D `geometry` (CRS84) is now written with the degree formatter like x, y and z. When `place` was in a projected CRS, m used to get the metre formatter's decimals.
- CSV: WKT geometries with Z or ZM coordinates now separate their coordinates with commas (`LINESTRING Z(1 2 3,4 5 6)`, previously `LINESTRING Z(1 2 34 5 6)`).
- `hakunapi-source-gpkg` reads rows one at a time into a reused container instead of batches of 250 (`BufferedResultSet` is removed from this module; `hakunapi-source-postgis` has its own copy). Geometry blobs are read through SQLite's own buffer instead of a `byte[]` per feature, and NULL checks are asked of SQLite by storage class. Output is unchanged.
- New community module `hakunapi-tiles-core`: the OGC API - Tiles model (tilesets, tile matrix sets, tile and layer types, the `VectorTileSource` and `MapTileSource` extension points), `tiles.*` configuration parsing and a `zoom-routed-vector` source that picks a backing source by zoom. Nothing serves tiles yet. `ConformanceClass` gains the OGC API - Tiles and tile matrix set URIs, and `HakunaConfigParser` a `getProperties()` accessor.
- New community module `hakunapi-tiles-servlet-jakarta`: serves OGC API - Tiles (tile matrix sets, vector tilesets and tiles of a collection or the dataset, map tilesets and tiles) through an `ApiExtensionFactory`, so it is enabled by being on the classpath and publishes nothing when no tile layer is configured. No tile source implements the SPIs yet.
- `hakunapi-simple-servlet-jakarta` supports pre-encoded responses: an entity of `PreEncodedBytes` or `PreEncodedOutput` is sent as is, skipped by the gzip interceptor, and `byte[]` is described as a binary string in OpenAPI.
- A service no longer needs a `collections` property: with none, it starts as a collectionless service, serving the common conformance classes and whatever API extensions publish.
- New community module `hakunapi-tiles-source-vectortile`: a `VectorTileSource` that renders Mapbox Vector Tiles in-JVM from the configured feature collections, one layer per collection, with no new third-party dependencies. Not part of the reference webapp.
- New community module `hakunapi-tiles-source-gpkg`: a `MapTileSource` and a `VectorTileSource` serving the tiles stored in a GeoPackage tile pyramid, read through `sqlite-jdbc`. Not part of the reference webapp.
- New community module `hakunapi-tiles-source-pmtiles`: a `MapTileSource` and a `VectorTileSource` serving the tiles of a PMTiles v3 archive, read in place from a local file or over HTTP range requests. Not part of the reference webapp.
- New community module `hakunapi-tiles-generator`: the seed tool `TilesGenerator` writes a vector tile pyramid into a GeoPackage (`hakunapi-tiles-source-gpkg` can serve it), and `PMTilesConvert` converts such a pyramid into a PMTiles v3 archive. Not part of the reference webapp.
- New tile dataset: `tiles.datasets.<id>.*` maps feature collections to tile matrix sets and tile matrices, optionally renaming each MVT layer with `layerName`, and a tile layer with `type=dataset` (`hakunapi-tiles-source-vectortile`) merges every matching entry into one tile. Collections sharing a layer name must have identical schemas, checked at startup; tileset metadata and TileJSON list the layer names. `VectorTileGenerator` gains a `generate` overload taking layer names.
- HTML items and item pages: the Leaflet map shows a background tile layer only for CRSs an open tile service fits. The default OpenStreetMap layer is used for geographic CRSs and EPSG:3857 (which is now plotted correctly); for other CRSs, such as EPSG:3067 or ETRS-GKnn, only the feature geometries are drawn unless `formats.html.<srid>.tileUrl` is configured.
- `collectionInfo.ftl` shows the collection id alongside its title and
- CSV: WKT polygons with holes, multilinestrings and multipolygons now separate their rings and member geometries with commas (`POLYGON((0 0,10 0,10 10,0 0),(1 1,2 1,2 2,1 1))`, previously `POLYGON((0 0,10 0,10 10,0 0)(1 1,2 1,2 2,1 1))`).
- New community module `hakunapi-source-flatgeobuf` under `src-community/`: serves collections from FlatGeobuf (`.fgb`) files, read through `hakunapi-bytes` from the local file system (memory-mapped by default, `pread` or `memory` with `collections.<id>.io`), over HTTP Range requests, or from an entry of a SOZip archive (`/vsizip/` locations), with a per-file block cache for HTTP and SOZip (`collections.<id>.cacheSizeMB`, 64 MiB by default; `fgb.io` and `fgb.cacheSizeMB` set service-wide defaults), and optionally the spatial index held in memory (`collections.<id>.index=memory`, service-wide `fgb.index`). Select it with `db.classes=fi.nls.hakunapi.source.flatgeobuf.FlatgeobufSource` and collection type `fgb`. Only Polygon and MultiPolygon geometries are supported. The module requires Java 22 or later (FFM API) and is built only on JDK 22+. Like other community modules it is not bundled in the reference `features.war`; see the [module README](src-community/hakunapi-source-flatgeobuf/README.md).
- New community module `hakunapi-flatgeobuf` under `src-community/`: FlatGeobuf output formats (`application/flatgeobuf`): `fgb` writes an indexed file (packed Hilbert R-tree, features in Hilbert order, `features_count` and envelope in the header), built in temp files under the required `formats.fgb.dir` and sent once all features are read; `fgb-stream` streams the file feature by feature without an index. Both write one collection per request (`/items` with more than one collection is `400`). Paging is in `Link` and `OGC-NumberReturned` headers, except for `limit=-1`. Not bundled in the reference `features.war`; see the [module README](src-community/hakunapi-flatgeobuf/README.md).
  description, and links to the collection's schema. `collections.ftl` lists
  entries as `collection_id (Title)`.
- The HTML collection page links to the collection schema and shows the spatial and temporal extent when available (#185).
- HTML templates: Bootstrap 5.0.0-beta3 -> 5.3.8, Leaflet 1.7.1 -> 1.9.4, proj4 2.7.5 -> 2.22.0 and swagger-ui 3.45.1 -> 5.29.1 (still loaded from CDNs, with updated SRI hashes). The Leaflet and proj4 imports now live in `mapLibs.ftl`, shared by `featureCollection.ftl` and `feature.ftl`; a custom template directory that overrides these two templates keeps its own versions (#199).
- New config key `api.collections.links.*` adds links to the top-level `links` array of the `/collections` response, in both JSON and HTML. Parallel to the existing `api.links.*` (landing page) and `default.collections.links.*` / `collections.<id>.links.*` (per-collection entries).
- New [configuration reference](docs/overview/configuration.md): every configuration key of the core modules and the reference webapp, with its default, on one page. Pull requests that change a key are expected to update it.
- Fixed startup failing with a `JsonNodeException` on a `schema=` file that declares a property's `type` as an array, the JSON Schema way of marking it nullable (`"type": ["string", "null"]`). The first non-null type is used. Broken since 2.0.0 (Jackson 3).
- `servers` is now trimmed like the other list keys: `servers=dev, prod` works instead of failing startup with a `NullPointerException`.
- PostGIS source: the keys `collections.<id>.id.alias`, `geometry.alias` and `properties.<p>.alias` are removed. They were a not-working and unfinished idea (`properties.<p>.alias` made startup fail with a `NullPointerException`); they are now ignored.

### Library updates

- `swagger-core` is kept only for its Jackson mixins; all of its transitive dependencies are excluded in `hakunapi-simple-servlet-jakarta`. Jackson 2 (`jackson-databind`, `jackson-core`, `jackson-dataformat-yaml`, `jackson-datatype-jsr310`), `snakeyaml`, `swagger-annotations`, `jakarta.xml.bind-api` 2.x and `jakarta.activation-api` 1.x are no longer in the reference webapp WAR (8 jars, ~3 MB). Applications that relied on Jackson 2 arriving transitively must declare it themselves.
- `hakunapi-proj-gt` excludes `gt-epsg-hsql`'s transitive `net.opengis.ows`, `org.w3.xlink`, the three `org.eclipse.emf` jars, `imagen-core` and `commons-lang3` (~4 MB). GeoTools references them only from ISO citation metadata, raster parameters and URN/PROJ formatting, none of which hakunapi uses; transformations and WKT are unchanged.
- `hakunapi-simple-webapp-jakarta`: `org.apache.logging.log4j:log4j-1.2-api` is replaced by `org.slf4j:log4j-over-slf4j`, so FreeMarker 2.3's Log4j 1 API calls go through SLF4J like the rest of hakunapi instead of straight to Log4j 2 (351 kB → 26 kB).

## 2.0.0

For a full list of changes see: https://github.com/nlsfi/hakunapi/milestone/17

### Breaking changes (migration guide)

- **Java 21 required.** Minimum runtime/build raised from Java 11. Upgrade JDK before building or deploying.
- **Jakarta only.** All `javax.*` support dropped. Replace any `javax.servlet.*` / `javax.ws.rs.*` imports with `jakarta.*` equivalents. The `webapp-javax` module is gone — switch deployments to `webapp-jakarta`.
- **Jackson 3.** Migrated from Jackson 2 to Jackson 3. Custom serializers/deserializers, `ObjectMapper` configuration, and module dependencies must be updated to the Jackson 3 API (package `tools.jackson.*`).
- **Oracle source removed.** Modules `hakunapi-source-oracle` and `hakunapi-oracle-webapp-jakarta` dropped. Users needing Oracle Spatial data sources should pin hakunapi ≤ 1.x or maintain the module out-of-tree.
- **OpenTelemetry removed.** Modules `hakunapi-telemetry-opentelemetry` and `hakunapi-telemetry-webapp-jakarta` dropped. The `hakunapi-telemetry` JSON-log mode and NOP telemetry remain available; the `ServiceTelemetry`/`RequestTelemetry`/`TelemetryFactory` SPI in `hakunapi-core` is unchanged.
- **Community modules moved and unbundled.** Modules `hakunapi-smile`, `hakunapi-esbulk`, `hakunapi-gml` and `hakunapi-proj-jhe` moved from `src/` to the new `src-community/` folder and are no longer bundled in the reference `features.war` (`hakunapi-simple-webapp-jakarta`). Maven coordinates and Java packages are unchanged, and versions are still managed by the root POM. Deployments that enable `formats=...,smile` or `formats=...,esbulk`, or select the projection factory `fi.nls.hakunapi.proj.jhe.JHeProjectionTransformerFactory` via the `proj` configuration key, must now add the corresponding dependency to their own webapp and rebuild. `hakunapi-proj-gt` remains the bundled default for coordinate transformations. See [CONTRIBUTING.md](CONTRIBUTING.md#community-modules).
- **Global `srid` must list every collection SRID.** The global `srid` property is the CRS registry, and every SRID in `collections.<x>.srid` or `default.collections.srid` must be found in it. Otherwise a request using that CRS failed with HTTP 500. Add the missing SRIDs to the global `srid` list.

### Functional changes

- HTML `FeatureCollection` rendering revamped.
- Bbox SRID is now always set.
- Fixed HTML projection handling (incl. `bbox-crs` no-op projection case).
- Fixed broken maps on HTML feature pages: the proj4 and proj4leaflet CDN URLs pointed at files the packages do not publish, so jsDelivr generated them on the fly and their SRI hashes drifted.
- Removed obsolete `.github/workflows/deploy.yml` CI workflow.
- Documentation: added a table of selected dependencies to [docs/overview/modules.md](docs/overview/modules.md).
- New `WKBBacked` / `NavigableHakunaGeometry` geometry API in `hakunapi-core`: a geometry whose coordinates are already WKB bytes can be walked in place, without materializing a JTS object tree. `HakunaGeometry.toNavigable()` has a JTS-based default, so every backing keeps working. `HakunaGeometryEWKB` and `HakunaGeometryGPKG` implement it.
- Reprojection of 2D WKB-backed geometry now transforms the coordinates in place (`EWKBTransformer.transform`) instead of building and discarding a JTS tree per feature. Geometry with Z or M keeps the JTS path. The dimension is read per geometry from the WKB, so a column that declares Z but stores plain XY reprojects correctly.
- `HakunaGeometryGPKG` reads its WKB through the `ByteBuffer` rather than its backing array, so it also works for a direct buffer. No change on the JDBC path, whose blobs are always heap-backed.

### Library updates

- `tools.jackson.core` 3.1.6 (see the Jackson 3 migration under breaking changes). `com.fasterxml.jackson.core:jackson-annotations` stays at 2.21 — Jackson 3.1.x reuses the 2.x annotation artifact.
- `org.postgresql:postgresql` 42.7.10 → 42.7.13
- `org.apache.logging.log4j:log4j-core` 2.25.3 → 2.26.1
- `org.geotools` 34.5 → 35.1
- `org.slf4j:slf4j-api` 1.7.25 → 2.0.18 (log4j binding switched `log4j-slf4j-impl` → `log4j-slf4j2-impl`)
- `com.zaxxer:HikariCP` 4.0.3 → 7.1.0
- `com.github.ben-manes.caffeine:caffeine` 2.9.3 → 3.2.4
- `org.xerial:sqlite-jdbc` 3.47.0.0 → 3.53.4.0
- `org.freemarker:freemarker` 2.3.33 → 2.3.34 (2.3.33 was the Google App Engine variant of the artifact; 2.3.34 is the standard build). `org.apache.logging.log4j:log4j-1.2-api` is now a dependency of `hakunapi-simple-webapp-jakarta`, added alongside the FreeMarker upgrade.

## < 1.7.1

No Changelog available, see git history for releases 1.0.0 – 1.7.1.
