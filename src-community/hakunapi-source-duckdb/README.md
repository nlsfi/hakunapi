# hakunapi-source-duckdb

A `SimpleSource` that serves features from [GeoParquet](https://geoparquet.org/) files through
[DuckDB](https://duckdb.org/) and its `spatial` extension.

DuckDB is used through its C API with Java's FFM API, so the module needs **Java 22 or newer** and
is only built when Maven runs on one (the `ffm` profile in `src-community/pom.xml`). Each collection
is backed by one or more parquet files (or globs); queries run against `read_parquet(...)`. The `spatial`
extension is installed and loaded automatically at startup.

## libduckdb

The source does not ship DuckDB. It loads the `libduckdb` shared library the system provides,
version 1.2 or newer, and fails at startup when it cannot:

```properties
# default: libduckdb.so (libduckdb.dylib, duckdb.dll) on the dynamic linker's search path
duckdb.library=/opt/duckdb/libduckdb.so
```

The library is in the `libduckdb-<platform>.zip` of every
[DuckDB release](https://github.com/duckdb/duckdb/releases). Install it where the dynamic linker
finds it (e.g. `/usr/local/lib` + `ldconfig`, or `LD_LIBRARY_PATH`), or point `duckdb.library` at
it. Extensions (see below) are built per DuckDB version, so a library upgrade downloads them again.

Calling native code is a restricted operation: start the JVM with
`--enable-native-access=ALL-UNNAMED` to avoid a warning (a future Java release will require it).

The module's tests skip themselves when the library is not found (unless `DUCKDB_REQUIRED` is set).

## spatial extension

At startup the source runs `INSTALL spatial` and `LOAD spatial`. `INSTALL` downloads the extension
(~80 MB, signed) from the DuckDB extension repository unless it is already in the extension
directory, which by default is `~/.duckdb/extensions/<duckdb version>/<platform>/`. That needs
network access on first start and again after every DuckDB version change, and a writable home
directory.

Reading a remote file (`https://`, `s3://`) auto-installs the `httpfs` extension the same way.
With `duckdb.s3.*` set (below), or a remote `table`, it is installed and loaded at startup.

For an offline or read-only deployment, pre-populate a directory (for example in the container
image) with every extension used and point the source at it:

```properties
duckdb.extension_directory=/opt/duckdb/extensions
```

## Memory and threads

DuckDB runs inside the JVM process but allocates natively, outside the heap. Its own default
`memory_limit` is 80% of the machine's RAM, per instance, and every service using this source opens
an instance of its own. The source therefore caps it by default. The in-memory cache DuckDB keeps of
remote files lives within the same limit.

```properties
# default 1GB
duckdb.memory_limit=1GB
# default: DuckDB's own, the number of cores
duckdb.threads=4
```

Values are passed to DuckDB as is, so its own syntax applies (`512MB`, `2GiB`, ...).

When a query needs more working memory than the limit allows, operators that can spill (sorts,
aggregates, joins) write to DuckDB's temp directory, `.tmp` relative to the working directory by
default, and anything that cannot spill fails that one query with an `Out of Memory Error`. On a
server whose working directory is not writable, point it elsewhere:

```properties
duckdb.temp_directory=/var/tmp/hakunapi-duckdb
```

## Query timeout

```properties
# seconds, default 300; 0 = no limit
duckdb.query_timeout=300
```

The limit covers a query's whole life, not only the time DuckDB works: a client that reads slowly
counts too, so raise it (or use 0) if large downloads over slow links are expected. A running query
is interrupted; a reader that is just slow fails when the next batch of rows (2048) is asked for.
Neither can cut a write to the client that is blocked, that is the servlet container's timeout, and
an interrupt takes effect only between DuckDB's units of work, not inside a hanging remote read.

A query that runs out of time before anything has been sent is an error response (500). After that
the status is already 200 and the response is left unfinished: a GeoJSON document is not closed,
while in formats without an end marker, such as CSV, the cut does not show in the body. HTML, GeoPackage
and Smile output is finished from the rows read so far and sent with status 200, also when nothing had
been sent yet: such a page or file looks complete but is not.

## S3

A collection's `table` may be an `s3://bucket/key.parquet` URL (or glob). A public bucket on AWS
needs at most its region. For credentials or another S3-compatible store, set any of the following; the
source then creates one DuckDB S3 secret at startup, used for every `s3://` URL:

```properties
# Keep credentials out of the file: ${NAME} is read from the environment
duckdb.s3.key_id=${S3_ACCESS_KEY_ID}
duckdb.s3.secret=${S3_SECRET_ACCESS_KEY}
# default: DuckDB's, us-east-1
duckdb.s3.region=us-east-1
# host[:port] of an S3-compatible store, without the scheme. default: s3.amazonaws.com
duckdb.s3.endpoint=localhost:9000
# vhost (default) or path; most S3-compatible stores want path
duckdb.s3.url_style=path
# default true; false for a plain-http endpoint
duckdb.s3.use_ssl=false
```

The values become the `KEY_ID`, `SECRET`, `REGION`, `ENDPOINT`, `URL_STYLE` and `USE_SSL` of
DuckDB's [S3 secret](https://duckdb.org/docs/stable/core_extensions/httpfs/s3api).

Give the source a key that can only read, and only the buckets it serves.

## Metadata cache of remote files

DuckDB asks a remote file's size and version again for every query. When the files never change
under their URL, it can remember them instead, which saves a request per file and query:

```properties
# default false
duckdb.enable_http_metadata_cache=true
```

Do not set this for a file that is replaced in place: DuckDB would keep reading it by the old size
until a restart, which fails or returns wrong data.

## File access

Before the first collection is read, DuckDB is confined to the `table` of each configured collection
(also one missing from the `collections` list, which the tiles generator may read) and its
configuration is locked, so that SQL cannot read other files:

- a file or URL: that file only
- a directory, or a glob: everything under the directory, for a glob the one before its first
  wildcard. Keep the files of a glob in a directory of their own: `*.parquet` allows the whole
  working directory.

An application that adds collections while it runs needs a new `DuckDBSimpleSource` for a table the
old one was not configured with. Only `https://` and `s3://` work remotely: DuckDB can no longer load
another extension, such as `azure`, on first use.

DuckDB's temp directory (below) is always allowed. Symbolic links are resolved: under a glob, a link
pointing outside its directory fails the query, and after repointing a linked `table` restart the
service. Nothing else restricts what can be written to the allowed files, so mount them read-only.

`..` is not resolved in `s3://` URLs: a URL under an allowed directory can climb out of it on the
wire. There the access rights of the S3 key are what limits reading.

The module is not bundled in the reference webapp. Add it explicitly to your own deployment:

```xml
<dependency>
    <groupId>fi.nls.hakunapi</groupId>
    <artifactId>hakunapi-source-duckdb</artifactId>
</dependency>
```

The version is managed by the Hakunapi root POM, so it may be omitted when
building against Hakunapi as a parent.

Then add the source class to `db.classes` in your service config:

```properties
db.classes=fi.nls.hakunapi.simple.duckdb.DuckDBSimpleSource
```

(If it is the only source, `default.collections.type` is not needed; otherwise set
`collections.<id>.type=duckdb`.)

## Collection configuration

```properties
collections=roads

# Path or glob to the GeoParquet file(s), or a comma separated list of them (see below).
collections.roads.table=/data/roads.parquet

# Relation alias used in generated SQL. Defaults to the collection id.
#collections.roads.relation=roads

collections.roads.id.mapping=id

# Geometry metadata is config-driven: DuckDB has no geometry_columns catalog.
collections.roads.geometry.mapping=geom
collections.roads.geometry.type=LINESTRING
collections.roads.srid.storage=4326
#collections.roads.geometry.dim=2
#collections.roads.geometry.nullable=true

# Properties; "*" discovers all columns from the file schema except the id, geometry and bbox
# covering columns, and "~col" excludes more, e.g. "*,~internal_col". So does leaving the key out;
# an empty value means no properties.
collections.roads.properties=name,class
```

`id.mapping`, `geometry.mapping`, `geometry.bbox` and `properties.<name>.mapping` are column names
(optionally in double quotes), never SQL expressions: every name is quoted in the generated SQL.

## Several files

`table` can list files, globs and URLs, served as one collection:

```properties
collections.roads.table=/data/roads-north.parquet,/data/roads-south.parquet
```

- Every file, also every file a glob matches, must have the same column names (case included) and
  types; the order may differ. This is checked at startup, which fails on a difference.
- Ids must be unique across the files, or fetching by id returns only one of the features. This is
  not checked.
- The list is split at every comma and there is no escape, so a path or URL containing a comma cannot
  be used.
- Each entry is opened up to DuckDB as described under [File access](#file-access).

## Nullability

A column is published as not null (`required` in `/schema`, `NOT NULL` in a GeoPackage download)
when the files say it cannot hold a NULL:

```properties
# default: stats
#collections.roads.nullability=stats
```

- `stats`: REQUIRED in the parquet schema of every file, or else a null count of 0 in the
  statistics of every row group. Writers commonly mark every column OPTIONAL - DuckDB does, even for
  a `NOT NULL` column - so this is what makes the information available at all. A row group without
  statistics counts as containing nulls.
- `schema`: REQUIRED only.

Both are read at startup. The statistics describe the data as it is then: if the files behind a
collection are replaced while the service runs, restart it, or use `schema`. A column wrongly taken
as not null is not detected: a GeoPackage download fails partway at the first NULL, and a
`<property>=null` filter compares against the string rather than matching NULLs.
`geometry.nullable`, when set, overrides the result for the geometry column.

## bbox covering and performance

GeoParquet read performance comes from row-group / page pruning, not from the WKB decode. Two cases:

- **GeoParquet 1.1 covering bbox column** — a `struct<xmin,ymin,xmax,ymax>` column, by default the one
  named `bbox`; set another with `collections.<id>.geometry.bbox=<column>`. The default is used only
  when the file has it, a configured column must exist. When present the BBOX filter emits a
  predicate against the struct fields so DuckDB can prune row groups, with an exact `ST_Intersects`
  refinement. Like the id and geometry columns it is never discovered as a property by `*`.
- **GeoParquet 2.0 native `GEOMETRY` type** — DuckDB prunes on the geometry column's own statistics;
  the BBOX filter falls back to `ST_Intersects` only.

## Notes / current limitations

- Geometry is read as plain WKB via `ST_AsWKB`, in place from DuckDB's result memory (SRID comes
  from config, not the blob).
- Cross-file joins are not supported.
- Reprojection: if DuckDB-side projection (`sourceproj=true`) is not used, geometries are reprojected
  in the JVM by the core machinery.

## Status and support

This is a community module under `src-community/`. It is built and (automatically)
tested together with the Hakunapi core modules, but it is not actively developed and
is not covered by the support the National Land Survey of Finland provides for core
modules. Maintenance depends on the submitters and other contributors.

See [SUBMITTERS](SUBMITTERS) for authors and [CONTRIBUTING.md](../../CONTRIBUTING.md)
for how to contribute.
