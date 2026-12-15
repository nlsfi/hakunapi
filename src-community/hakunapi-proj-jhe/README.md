# hakunapi-proj-jhe

Community module providing an alternative implementation of the Hakunapi
`ProjectionTransformer` coordinate transformation abstraction defined in
`hakunapi-core`.

Custom coordinate transformations with all code bundled in this module, without
external dependencies. It supports the EUREF-FIN based coordinate reference systems
commonly used in Finland, and transformations to and from the WGS84 reference:

- EPSG:4258 (EUREF-FIN)
- EPSG:3067 (ETRS-TM35FIN)
- EPSG:3046-3048 (ETRS-TMnn)
- EPSG:3873-3885 (ETRS-GKnn)
- EPSG:4326 (WGS84 geographic coordinates)

The core alternative is `hakunapi-proj-gt`, which is based on GeoTools, covers the
full EPSG dataset, and is the implementation bundled by default.

## Usage

The implementation is selected by class name in the feature service configuration:

```
proj=fi.nls.hakunapi.proj.jhe.JHeProjectionTransformerFactory
```

When the `proj` key is omitted, Hakunapi defaults to
`fi.nls.hakunapi.proj.gt.GeoToolsProjectionTransformerFactory`.

Because the factory is loaded reflectively from this configuration value, the class
and package names of this module must remain stable.

Add it explicitly to your own deployment:

```xml
<dependency>
    <groupId>fi.nls.hakunapi</groupId>
    <artifactId>hakunapi-proj-jhe</artifactId>
</dependency>
```

The version is managed by the Hakunapi root POM, so it may be omitted when
building against Hakunapi as a parent.

## Factories

The module has four factories with the same coordinate reference systems. They differ
in the algorithm and in whether it is evaluated over SIMD lanes, and are selected by
class name:

| Factory | Algorithm | SIMD | JVM flag |
| --- | --- | --- | --- |
| `JHeProjectionTransformerFactory` (default) | JHS-197 formulae, term by term, iterative inverse | no | none |
| `JHeSimdProjectionTransformerFactory` | JHS-197 formulae, term by term, iterative inverse | yes | `--add-modules jdk.incubator.vector` |
| `JHeSeriesProjectionTransformerFactory` | direct inverse series with Clenshaw summation | no | none |
| `JHeSeriesSimdProjectionTransformerFactory` | direct inverse series with Clenshaw summation | yes | `--add-modules jdk.incubator.vector` |

```
proj=fi.nls.hakunapi.proj.jhe.JHeSeriesProjectionTransformerFactory
```

The tests hold the JHS-197 factories to 1 mm of PROJ's reference values, and the series
factories to 0.1 mm. A SIMD factory evaluates blocks of 16 points or more over
`DoubleVector` lanes. Shorter blocks, and the points after the last whole lane of a longer
block, run the scalar factory of the same algorithm. The series SIMD factory agrees with the
series factory to nanometres; the JHS-197 one does too in practice, but may differ by up to
half a micrometre where the iteration takes one round more or less on the lanes.

Measured against PROJ over Finland and beyond, the JHS-197 factories are within 0.4 µm and
the series ones within 0.7 µm. On a laptop (AVX-512), 3067 to 4258 over 1024-point blocks
took 481, 51, 136 and 20 ns per point for the four factories in the order of the table; the
SIMD factories gain less on AVX2.

Without the flag, a SIMD factory fails with `NoClassDefFoundError` when it is created,
which is when the configuration is loaded, not on the first large request. The JVM also
prints an incubator warning at startup. `lanewise()` uses the JDK's SVML stubs where the
platform provides them; elsewhere the results are the same and the speedup does not appear.

## Status and support

This is a community module under `src-community/`. It is built and (automatically)
tested together with the Hakunapi core modules, but it is not actively developed and
is not covered by the support the National Land Survey of Finland provides for core
modules. Maintenance depends on the submitters and other contributors.

See [SUBMITTERS](SUBMITTERS) for authors and [CONTRIBUTING.md](../../CONTRIBUTING.md)
for how to contribute.
