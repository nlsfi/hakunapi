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

The module has three factories. They transform the same coordinate reference systems
and differ in how the projection formulae are evaluated. The first two need nothing
beyond the JDK; the third needs a JVM flag.

### JHeProjectionTransformerFactory

The default, and the one configured above. It evaluates the JHS-197 formulae term by
term and inverts the isometric latitude iteratively.

```
proj=fi.nls.hakunapi.proj.jhe.JHeProjectionTransformerFactory
```

### JHeSeriesProjectionTransformerFactory

The same projections, evaluated with a direct inverse series and Clenshaw summation
instead of the iteration. Against PROJ, both factories agree to under a micrometre for
forward transformations from EUREF-FIN, across Finland and beyond. The inverse
transformations of the series factory are the less exact of the two, by up to 2.5
micrometres.

```
proj=fi.nls.hakunapi.proj.jhe.JHeSeriesProjectionTransformerFactory
```

### JHeVectorProjectionTransformerFactory

The series algorithm evaluated over `DoubleVector` lanes of the incubating Vector API,
for blocks of 16 points or more. Shorter blocks run the series code: the same formulae either
way, so splitting a block changes results by nanometres at most.

This factory needs the JVM flag below at run time; the other two factories do not:

```
--add-modules jdk.incubator.vector
```

Without the flag, creating the factory fails with a `NoClassDefFoundError`, so the
problem shows when the factory is configured, not on the first large request. Being an
incubator module, the JVM also prints a warning about it at startup, and the flag's
spelling may change in a future JDK.

```
proj=fi.nls.hakunapi.proj.jhe.JHeVectorProjectionTransformerFactory
```

Against the series factory, results differ by at most 17 nm on the samples measured
(1024-point blocks over every supported pair). On a laptop (Intel i7-1165G7, AVX-512)
with 1024-point blocks, it is 5.4-7.1x faster per point than the series factory and
14-21x faster than the default. The transcendental functions are evaluated with
`lanewise()`, which the JDK binds to SVML stubs where the platform has them (x86-64 with
AVX-512 or AVX2). Where it does not, the Vector API falls back to per-lane scalar calls:
the results stay correct, and the speedup does not appear.

## Status and support

This is a community module under `src-community/`. It is built and (automatically)
tested together with the Hakunapi core modules, but it is not actively developed and
is not covered by the support the National Land Survey of Finland provides for core
modules. Maintenance depends on the submitters and other contributors.

See [SUBMITTERS](SUBMITTERS) for authors and [CONTRIBUTING.md](../../CONTRIBUTING.md)
for how to contribute.
