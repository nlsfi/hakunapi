# hakunapi-tiles-core

Community module providing the [OGC API - Tiles](https://ogcapi.ogc.org/tiles/)
model for Hakunapi: tile layers, tile matrix sets, the response schemas, and the
configuration parser shared by every tile source.

This module has no tile source of its own. It defines the two SPIs a source
implements, and a deployment adds the source modules it needs:

- `MapTileSource` — pre-baked **map** (raster) tiles, served under
  `/collections/{collectionId}/map/tiles`
- `VectorTileSource` — **vector** tiles rendered from a feature collection,
  served under `/collections/{collectionId}/tiles`

Sources are discovered at runtime via `ServiceLoader`, so a source is available
simply by being on the classpath.

## Configuration

Tile configuration lives in the same `.properties` file as the rest of the
service. Layers are listed by id, and each names the source type that backs it:

```
tiles.layers=my_collection,my_basemap

tiles.layers.my_collection.type=vectortile-generator
tiles.layers.my_collection.title=My Collection Tiles
tiles.layers.my_collection.tileMatrixSets=WebMercatorQuad

tiles.layers.my_basemap.type=gpkg
tiles.layers.my_basemap.title=My Basemap
tiles.layers.my_basemap.tileMatrixSets=WebMercatorQuad
```

The `type` may be omitted when exactly one source of that kind is on the
classpath. A service-wide default applies to layers that do not set their own:

```
default.tiles.layers.type=gpkg
default.tiles.layers.tileMatrixSets=WebMercatorQuad
```

### Caching

```
default.tiles.layers.cacheControl=max-age=3600
tiles.layers.my_basemap.cacheControl=max-age=604800, immutable
```

The value is sent as the `Cache-Control` header of a tile, as written. The
default for stored tiles is `max-age=3600`. Tiles rendered from live data have no
`Cache-Control` unless one is configured. `default.tiles.layers.cacheControl` sets it for the
service and `tiles.layers.<id>.cacheControl` for one layer. A dataset tile
composed from several layers takes the service value. A tile that carries an
upstream's own `Cache-Control` keeps it.

Tile URLs carry no version, so use `immutable` only for data that never changes.
Tiles held in memory or sent as a range of a local file have an `ETag`, and a
matching `If-None-Match` is answered with 304. Streamed tiles have none.

### Publishing vector tiles for every collection

`tiles.vector=true` publishes a vector tile layer for every feature collection
that has a geometry, sharing the collection id, with no per-collection
configuration. Explicit `tiles.layers.<id>` definitions take precedence. It
requires exactly one `VectorTileSource` on the classpath.

### Tile matrix sets

`WebMercatorQuad` is built in. Further schemes are defined compactly as a CRS
plus an extent and a resolutions array (ground units per pixel, one entry per
zoom level):

```
tileMatrixSets=ETRS-TM35FIN
tileMatrixSets.ETRS-TM35FIN.title=ETRS-TM35FIN
tileMatrixSets.ETRS-TM35FIN.srid=3067
tileMatrixSets.ETRS-TM35FIN.bbox=-548576,6291456,1548576,8388608
tileMatrixSets.ETRS-TM35FIN.resolutions=8192,4096,2048,1024,512,256,128,64,32,16,8,4,2,1
```

Per level the cell size is the resolution, the scale denominator is
`resolution / 0.00028` (OGC 17-083r4 §6.2), and `matrixWidth`/`matrixHeight` are
derived from the extent — the extent must be a whole number of tiles at every
level. Tile matrix ids default to the level index; override with `matrixIds`.

### Tile datasets

A dataset publishes several feature collections as one tile layer. Each entry
maps one collection to a tile matrix set and a list of tile matrices, and may
rename the MVT layer it produces:

```
tiles.datasets=roads
tiles.datasets.roads.entries=wmq1,wmq2

tiles.datasets.roads.wmq1.tileMatrixSet=WebMercatorQuad
tiles.datasets.roads.wmq1.tileMatrix=0,1,2,3,4,5,6,7,8,9,10,11,12,13
tiles.datasets.roads.wmq1.collection=road_link_50k
tiles.datasets.roads.wmq1.layerName=road_link

tiles.datasets.roads.wmq2.tileMatrixSet=WebMercatorQuad
tiles.datasets.roads.wmq2.tileMatrix=14,15,16,17,18,19,20,21,22,23,24
tiles.datasets.roads.wmq2.collection=road_link_10k
tiles.datasets.roads.wmq2.layerName=road_link

tiles.layers=roads
tiles.layers.roads.type=dataset
tiles.layers.roads.dataset=roads
tiles.layers.roads.vectortile.generator=hakunapi
tiles.layers.roads.tileMatrixSets=WebMercatorQuad
```

| key | meaning |
| --- | --- |
| `tiles.datasets` | dataset ids |
| `tiles.datasets.<d>.entries` | entry ids of dataset `<d>` |
| `tiles.datasets.<d>.<e>.tileMatrixSet` | required, one tile matrix set id |
| `tiles.datasets.<d>.<e>.tileMatrix` | required, comma-separated tile matrix ids, in order |
| `tiles.datasets.<d>.<e>.collection` | required, exactly one feature collection id |
| `tiles.datasets.<d>.<e>.layerName` | MVT layer name, default: the collection id |
| `tiles.layers.<L>.type=dataset` | publishes dataset `tiles.layers.<L>.dataset` (default: `<L>`) as a tile layer |
| `tiles.layers.<L>.tileMatrixSets` | optional; default: the tile matrix sets of the entries, in entry order. If set, every entry's tile matrix set must be listed |

Rules:

- Parse time: the dataset must be listed in `tiles.datasets`, have at least one
  entry, and every entry must name a known tile matrix set and existing tile
  matrices of it. Two entries may not map the same tile matrix set, layer name
  and tile matrix. Overlapping matrices are allowed when the layer names differ.
- Startup: every entry's collection must exist and have a geometry. Collections
  sharing a layer name must have identical property schemas (same names and
  types); the error names the layer name, both collections and the difference.

A request merges every entry matching the tile matrix set and tile matrix into
one tile, one MVT layer per layer name. A tile not covered by any entry is
empty but valid. The tileset metadata and TileJSON list the layer names
(`road_link`), not the collection ids.

## Usage

This module is a dependency of every tile source, so it is rarely added
directly. Serving tiles over HTTP additionally needs
`hakunapi-tiles-servlet-jakarta`.

```xml
<dependency>
    <groupId>fi.nls.hakunapi</groupId>
    <artifactId>hakunapi-tiles-core</artifactId>
</dependency>
```

The version is managed by the Hakunapi root POM, so it may be omitted when
building against Hakunapi as a parent.

## Status and support

This is a community module under `src-community/`. It is built and
(automatically) tested together with the Hakunapi core modules, but it is not
covered by the support the National Land Survey of Finland provides for core
modules.

See [SUBMITTERS](SUBMITTERS) for authors and
[CONTRIBUTING.md](../../CONTRIBUTING.md) for how to contribute.
