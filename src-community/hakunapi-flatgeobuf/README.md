# hakunapi-flatgeobuf

Community module providing [FlatGeobuf](https://flatgeobuf.org/) output formats for
Hakunapi, both with the media type `application/flatgeobuf`:

- `fgb` — an indexed file, the one `ogr2ogr -f FlatGeobuf` writes: `features_count`,
  the envelope of all features in the header, a packed Hilbert R-tree
  (`index_node_size = 16`), and the features in the order of the tree. Readers such
  as GDAL/QGIS and hakunapi's own FlatGeobuf source can filter it by bbox. The
  features are written to temp files while they are read and sorted once all are
  in, so nothing is sent before the last feature has been read.
- `fgb-stream` — written as the features are read, one feature at a time, without an
  index: the header has `index_node_size = 0` and `features_count = 0` (unknown) for
  collections, `1` for a single feature. The first bytes go out right away.

FlatGeobuf is written by the module itself,
following the schemas in
[flatgeobuf/src/fbs](https://github.com/flatgeobuf/flatgeobuf/tree/master/src/fbs),
without a FlatGeobuf or flatbuffers library; its only dependency is `hakunapi-core`.

## Usage

Enable the format in a feature service configuration:

```
formats=json,fgb,fgb-stream
formats.fgb.dir=/var/tmp/hakunapi
```

`fgb` needs `dir`, an existing writable directory for its temp files, like the
GeoPackage format; without one the format is not enabled. A collection takes about
its own size in the output format plus 48 bytes per feature there, during the
request. The temp files are deleted when the response is done. Memory does not grow
with the number of features: the sort is an external merge sort, and a large
request takes about 26 MB of heap (a sort chunk of 2^18 features, merge and copy
buffers) whatever its size. As nothing is sent before the last feature has been
read, a large request can meet a proxy's read timeout before its first byte
(nginx `proxy_read_timeout`, 60 s by default). `fgb-stream` needs no configuration.

Both formats have the same media type, so with both enabled `Accept: application/flatgeobuf`
gets the one listed first in `formats`; `f=` picks either.

and add the module to the deployment:

```xml
<dependency>
    <groupId>fi.nls.hakunapi</groupId>
    <artifactId>hakunapi-flatgeobuf</artifactId>
</dependency>
```

The version is managed by the Hakunapi root POM, so it may be omitted when
building against Hakunapi as a parent.

Requests:

- `/collections/{collectionId}/items?f=fgb` and `/collections/{collectionId}/items/{featureId}?f=fgb`
  (or `f=fgb-stream`), or `Accept: application/flatgeobuf`.
- `/items?collections=...&f=fgb` with exactly one collection; a FlatGeobuf file
  holds one layer, so more than one collection is `400 Bad Request`.

The response is sent as an attachment named `<collectionId>.fgb`. The file has no
room for links, so with a `limit` the next page is in a `Link` header and the
number of features in `OGC-NumberReturned`, as for GeoPackage. With `limit=-1`
neither is sent: the count would need a query of its own.

## What is written

- **Columns**: the id first (FlatGeobuf has no feature id), then the properties
  of the collection.

  | Property type | FlatGeobuf column type |
  | --- | --- |
  | `BOOLEAN` | `Bool` |
  | `INT` | `Int` |
  | `LONG` | `Long` |
  | `FLOAT` | `Float` |
  | `DOUBLE` | `Double` |
  | `STRING`, `UUID` | `String` |
  | `DATE` | `DateTime`, `yyyy-MM-dd` |
  | `TIMESTAMP` | `DateTime`, `yyyy-MM-ddTHH:mm:ss[.fraction]` |
  | `TIMESTAMPTZ` | `DateTime`, in UTC with `Z` |
  | `JSON` | `Json`, the JSON as it is |

  `ARRAY` properties, nested objects and geometries other than the default one
  are not written. A null value is left out of the feature.
- **Geometry**: Point, LineString, Polygon, MultiPoint, MultiLineString,
  MultiPolygon and GeometryCollection. The header's geometry type is the
  collection's configured type, `Unknown` for `GEOMETRY`. A Polygon in a
  MultiPolygon collection (LineString, Point likewise) is written as a one-part
  Multi; any other geometry that does not match the configured type fails the
  response, since a reader trusts the header's type.
- **Z and M** are written when the output CRS is configured with them
  (`srid.<code>.geometryDimension`). A geometry without them gets `NaN`; a geometry
  with more dimensions than that has the extra ones dropped.
- **CRS**: by reference only, `EPSG` + code, or `OGC` + `CRS84` for CRS84. No WKT.
- **Envelope and index** (`fgb` only): the envelope of all features, and the
  R-tree built as the reference implementation builds it: nodes of 16, features
  sorted by the Hilbert value of their bbox centre, descending. A feature without
  geometry is kept, with an empty bbox (`+inf` minimums, `-inf` maximums): it is
  read by a full read of the file but found by no bbox query. GDAL itself refuses
  to write such a feature into an indexed file. `fgb-stream` has neither.

The coordinates of a little-endian XY WKB ring are copied as they are, as FlatGeobuf
`xy` has the same layout; there is no per-coordinate work unless the data has Z or M,
or comes as big-endian WKB.

## Status and support

This is a community module under `src-community/`. It is built and (automatically)
tested together with the Hakunapi core modules, but it is not actively developed and
is not covered by the support the National Land Survey of Finland provides for core
modules. Maintenance depends on the submitters and other contributors.

See [SUBMITTERS](SUBMITTERS) for authors and [CONTRIBUTING.md](../../CONTRIBUTING.md)
for how to contribute.
