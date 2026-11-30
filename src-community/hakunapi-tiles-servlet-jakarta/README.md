# hakunapi-tiles-servlet-jakarta

Community module serving [OGC API - Tiles](https://ogcapi.ogc.org/tiles/) over
HTTP: the JAX-RS resources, and the `ApiExtension` that plugs them into
`hakunapi-simple-servlet-jakarta`.

The extension is found through `ServiceLoader`, so adding the module to the
classpath is all a deployment declares. With no tile layer configured it
publishes nothing and the service stays a plain OGC API - Features service.
Tile sources are separate modules that implement the SPIs of
[hakunapi-tiles-core](../hakunapi-tiles-core/README.md), which also documents
the `tiles.*` configuration.

## Resources

| path | what |
| --- | --- |
| `/tileMatrixSets`, `/tileMatrixSets/{tileMatrixSetId}` | tile matrix sets |
| `/tiles`, `/tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}` | dataset vector tilesets and tiles |
| `/collections/{collectionId}/tiles`, `.../{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}` | vector tilesets and tiles of a collection |
| `/collections/{collectionId}/map/tiles`, `.../{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}` | map tilesets and tiles of a collection |

Resources are registered only for the kinds of layer configured. Each map tile
layer is published as a collection of its own, with no `items`.

## Tiles without Features

A service can publish only OGC API - Tiles. Set `hakuna.features=false` (or
configure no collections), so the Features operations, their conformance
classes and the default GeoJSON format are left out. The dataset tiles at
`/tiles` are then the only vector tiles, and their `collections` query
parameter is rejected with 400.

The core declares only the Common classes `core`, `json`, `oas30` and, when HTML
is enabled, `html`. `/collections`, `/collections/{collectionId}` and the
landing page `data` link are registered only when an extension declares
`common-2/conf/collections`: Features does when it is published, and Tiles does
when it has collection-level tilesets (map layers or collection vector
tilesets). A dataset-only service therefore has no `/collections`.

## Status and support

Community module under `src-community/`: built and tested with the core
modules, not covered by the support the National Land Survey of Finland
provides for core modules. See [SUBMITTERS](SUBMITTERS) and
[CONTRIBUTING.md](../../CONTRIBUTING.md).
