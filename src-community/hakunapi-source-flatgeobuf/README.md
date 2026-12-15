# hakunapi-source-flatgeobuf

Community module providing a [FlatGeobuf](https://flatgeobuf.org/) data source for
Hakunapi. Each collection is served from one `.fgb` file, read from the local file
system, over HTTP with Range requests, or from an entry of a SOZip (seek-optimized ZIP)
archive, through [`hakunapi-bytes`](../hakunapi-bytes/README.md). The collection schema
(columns, geometry type, SRID) is read from the file header, and bbox queries use the
file's packed Hilbert R-tree index.

The FlatGeobuf format is read by the module itself, following the schemas in
[flatgeobuf/src/fbs](https://github.com/flatgeobuf/flatgeobuf/tree/master/src/fbs),
without a FlatGeobuf or flatbuffers library.

## Requirements

- **Java 22 or later.** The file is read with the Foreign Function & Memory API
  (`Arena`, `MemorySegment`), which is final in Java 22. The Hakunapi build compiles
  this module and `hakunapi-bytes` only on JDK 22+ (the `ffm` profile in
  `src-community/pom.xml`); a build on Java 21 skips them.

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
| `db` | yes | Where the `.fgb` file is, see below. |
| `id.mapping` | yes | Name of the column used as the feature id, matched case-insensitively. The column must be of type `Int`, `Long` or `String`; startup fails if no column matches or the type is another. |
| `srid.storage` | no | SRID of the stored coordinates. Used only when the file header does not carry one; if both are set, the file wins and a warning is logged. Startup fails if neither is set. |
| `io` | no | How the file is read: `mmap` (default), `pread` or `memory`, see below. Defaults to the service-level `fgb.io`. |
| `index` | no | Where the index walk reads the spatial index from: `read` (default) reads it from the file like everything else, `memory` copies it into native memory at startup, see below. Defaults to the service-level `fgb.index`. |
| `cacheSizeMB` | no | Block cache of this file when it is read over HTTP or from a SOZip archive, in MiB. `0` disables it. Defaults to the service-level `fgb.cacheSizeMB`, 64 by default. A value that is not an integer fails startup. |

All other columns in the file are exposed as properties, see the limits below.

`db` is a location in the subset of GDAL's virtual file syntax that
[`hakunapi-bytes`](../hakunapi-bytes/README.md#opening-a-location) reads:

| `db` | Reads |
| --- | --- |
| `data/foo.fgb`, `/data/foo.fgb` | a local file; a relative path is resolved against the directory of the service's `.properties` file |
| `https://h/foo.fgb` | over HTTP Range requests |
| `/vsizip//data/foo.fgb.zip/foo.fgb` | an entry of a local SOZip archive; the archive path must be absolute |
| `/vsizip//vsicurl/https://h/foo.fgb.zip/foo.fgb` | an entry of a remote SOZip archive |
| `/vsizip/{/vsicurl/https://h/foo.zip?sig}/foo.fgb` | the same with a query string in the URL, e.g. a presigned URL |

- A URL must be `http` or `https` (in any case); startup fails for any other scheme.
  The server must answer `HEAD` (or a one-byte `Range`) with the file size, and
  `Range` requests with `206`.
- A SOZip archive is made with GDAL's `sozip` utility, e.g.
  `sozip -j foo.fgb.zip foo.fgb`. An entry larger than 1 MiB needs its SOZip index;
  a plain ZIP entry of that size fails startup.

`io` chooses how the file is read:

- `mmap` (default): a local file is mapped whole once, and read in place without
  copying. On Windows the mapping keeps the file locked until the service stops.
  Anything else (HTTP, a SOZip entry) is read as with `pread`.
- `pread`: positional reads into each request's own buffers, with the OS page cache
  as the only cache. Measured slower than `mmap` for small requests and never
  faster; for when a mapping is unwanted.
- `memory`: the whole file, wherever it is, is read into native memory at startup,
  and read in place. Only for files that fit in memory comfortably.

`index=memory` copies the spatial index (the packed Hilbert R-tree, about 40 bytes
per feature) into native memory at startup, where every request's index walk then
reads it. The copy is read once, past the block cache (over HTTP one request per
8 MiB). It takes effect whatever `io` is: with `io=memory` the index is in memory
twice, and with `io=mmap` the copy stays in memory where the mapped pages can be
evicted. It is meant for a file read over HTTP or from a SOZip archive, where
otherwise every request reads the index levels near the root again.

A request reads the file through windows of its own (`ByteWindow` in
`hakunapi-bytes`): one per index level and one for the features. With `mmap` or
`memory` it reads in place and allocates nothing. Otherwise a feature found
through the index is read as one range, from its start to where the next one
begins (at most 64 KiB is taken on trust, since the format does not require the
features to be in index order; the size prefix decides); a scan without a bbox
reads 256 KiB at a time, growing to 8 MiB.

Unless it is read into memory, a file read over HTTP or from a SOZip archive goes
through its block cache: 4 KiB blocks over HTTP, one inflated chunk per block from
an archive, and over HTTP read-ahead that grows on sequential reads up to 512 KiB. The cache
belongs to one file, so the memory it takes adds up per collection. It is what
shares the index levels near the root between requests: with `cacheSizeMB=0` and
`index=read` a small query over HTTP makes about three times the requests. With
`index=memory` the cache makes little difference.

### Example

```
db.classes=fi.nls.hakunapi.source.flatgeobuf.FlatgeobufSource
collections=countries
collections.countries.db=data/countries.fgb
collections.countries.id.mapping=id
collections.countries.srid.storage=4326
```

Two collections from object storage, one of them from a SOZip archive, with a larger
cache for each:

```
fgb.cacheSizeMB=256
collections=jarvi,suo
collections.jarvi.db=https://example.org/fgb/jarvi.fgb
collections.jarvi.id.mapping=mtk_id
collections.suo.db=/vsizip//vsicurl/https://example.org/fgb/suo.fgb.zip/suo.fgb
collections.suo.id.mapping=mtk_id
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
  (`yyyy-MM-dd[THH:mm:ss[.fraction]]`, a date alone is midnight); an offset (`Z`,
  `+hh:mm`) is not applied, so other layouts are not supported.
- Only `Bool`, `Int`, `Long`, `Float`, `Double`, `DateTime`, `String` and `Json`
  columns are exposed, `Json` as a JSON property. Columns of other types are left
  out of the schema.
- The value provider returns `null` for `getInstant`, `getLocalDate`, `getArray` and
  `getUUID`.

## Status and support

This is a community module under `src-community/`. It is built and (automatically)
tested together with the Hakunapi core modules, but it is not actively developed and
is not covered by the support the National Land Survey of Finland provides for core
modules. Maintenance depends on the submitters and other contributors.

See [SUBMITTERS](SUBMITTERS) for authors and [CONTRIBUTING.md](../../CONTRIBUTING.md)
for how to contribute.
