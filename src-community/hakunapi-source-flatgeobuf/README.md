# hakunapi-source-flatgeobuf

Community module providing a [FlatGeobuf](https://flatgeobuf.org/) data source for
Hakunapi. Each collection is served from one `.fgb` file, read either from the local
file system (memory-mapped) or over HTTP with Range requests. The collection schema
(columns, geometry type, SRID) is read from the file header, and bbox queries use the
file's packed Hilbert R-tree index.

The FlatGeobuf format is read by the module itself, following the schemas in
[flatgeobuf/src/fbs](https://github.com/flatgeobuf/flatgeobuf/tree/master/src/fbs),
without a FlatGeobuf or flatbuffers library.

## Requirements

- **Java 22 or later.** Local files are mapped with the Foreign Function & Memory
  API (`Arena`, `MemorySegment`), which is final in Java 22. The Hakunapi build
  compiles this module only on JDK 22+ (the `flatgeobuf` profile in
  `src-community/pom.xml`); a build on Java 21 skips it.
- **Optional:** `--add-modules jdk.incubator.vector` in the JVM options lets bbox
  queries test index nodes with the incubating Vector API. Without it the same
  test runs as scalar code, so nothing else changes. With it the JVM prints
  `WARNING: Using incubator modules: jdk.incubator.vector` at startup.

## Usage

The source is selected by class name with `db.classes`:

```
db.classes=fi.nls.hakunapi.source.flatgeobuf.FlatgeobufSource
```

When `db.classes` lists more than one source, collections pick theirs by type,
either per collection or through `default.collections.type`:

```
db.classes=fi.nls.hakunapi.simple.postgis.PostGISSimpleSource,fi.nls.hakunapi.source.flatgeobuf.FlatgeobufSource
collections.countries.type=fgb
```

Because the source is loaded reflectively from this configuration value, the class
and package names of this module must remain stable.

### Configuration

Per collection, with the prefix `collections.<id>.`:

| Key | Required | Description |
| --- | --- | --- |
| `type` | no | `fgb`. Only needed when more than one source is configured. |
| `db` | yes | Path or URL of the `.fgb` file, see below. |
| `id.mapping` | yes | Name of the column used as the feature id, matched case-insensitively. The column must be of type `Int`, `Long` or `String`; startup fails if no column matches or the type is another. |
| `srid.storage` | no | SRID of the stored coordinates. Used only when the file header does not carry one; if both are set, the file wins and a warning is logged. Startup fails if neither is set. |

All other columns in the file are exposed as properties, see the limits below.

`db` is resolved as follows:

- A value containing `://` is a URL, and its scheme must be `http` or `https` (in
  any case). Startup fails for any other scheme. The file size is read with a `HEAD`
  request and the content in 1 MB pages with `Range` requests, so the server must
  support both.
- An absolute path is used as is.
- A relative path is resolved against the directory of the service's `.properties`
  file.

Pages fetched over HTTP are kept in a shared in-memory cache, 64 MB by default,
sized with a service-level key:

```
http.pageCache.maxSizeMB=256
```

A value `<= 0` disables the cache, and a value that is not an integer fails
startup. Reading over HTTP without the cache is not practical: every value read
from the file (each index node, each feature offset) then fetches its 1 MB page
again.

### Example

```
db.classes=fi.nls.hakunapi.source.flatgeobuf.FlatgeobufSource
collections=countries
collections.countries.db=data/countries.fgb
collections.countries.id.mapping=id
collections.countries.srid.storage=4326
```

### Maven

Add it explicitly to your own deployment:

```xml
<dependency>
    <groupId>fi.nls.hakunapi</groupId>
    <artifactId>hakunapi-source-flatgeobuf</artifactId>
</dependency>
```

The version is managed by the Hakunapi root POM, so it may be omitted when
building against Hakunapi as a parent.

## Current limits

- Only Polygon and MultiPolygon geometries can be read. Other geometry types fail
  when features are read.
- 2D only. Z and M values are not read.
- The file must have a spatial index. A bbox query reads the index without checking
  that it exists.
- `DateTime` values are parsed from fixed positions in an ISO 8601 string
  (`yyyy-MM-ddTHH:mm:ss`), so other layouts are not supported.
- Only `Bool`, `Int`, `Long`, `Float`, `Double`, `DateTime` and `String` columns are
  exposed. Columns of other types are left out of the schema.
- The value provider returns `null` for `getInstant`, `getLocalDate`, `getArray` and
  `getUUID`.

## Status and support

This is a community module under `src-community/`. It is built and (automatically)
tested together with the Hakunapi core modules, but it is not actively developed and
is not covered by the support the National Land Survey of Finland provides for core
modules. Maintenance depends on the submitters and other contributors.

See [SUBMITTERS](SUBMITTERS) for authors and [CONTRIBUTING.md](../../CONTRIBUTING.md)
for how to contribute.
