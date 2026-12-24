# hakunapi-encoding-zstd-jakarta

Responses compressed with [zstd](https://facebook.github.io/zstd/) (RFC 8878) for the clients that read it, with gzip
for the others. zstd at level 1 makes GeoJSON about as small as Hakunapi's gzip (level 5) does, in a quarter to a seventh
of the time, and gzip is most of the CPU time of a large GeoJSON response.

| | gzip 5 | zstd 1 |
| --- | --- | --- |
| buildings, 5.4 MB | 1056 kB, 96 ms | 1058 kB, 15 ms |
| 32 columns, 11.6 MB | 2285 kB, 235 ms | 2354 kB, 58 ms |
| detailed areas, 18.0 MB | 5555 kB, 670 ms | 5522 kB, 100 ms |
| HTML page, 81 kB | 24.0 kB | 28.2 kB |

Chrome and Edge 123, Firefox 126 and Safari 26.3 (on a new enough system) send `zstd` in `Accept-Encoding`.

libzstd is used through its C API with Java's FFM API, so the module needs **Java 22 or newer** and is only built when
Maven runs on one (the `ffm` profile in `src-community/pom.xml`).

## Enabling

The module is not bundled in the reference webapp. Add it to your own deployment:

```xml
<dependency>
    <groupId>fi.nls.hakunapi</groupId>
    <artifactId>hakunapi-encoding-zstd-jakarta</artifactId>
</dependency>
```

and register it **in place of `GzipFilter`**. `GzipInterceptor`, `GunzipInterceptor` and `PreEncodedBytesWriter` stay:

```java
Zstd zstd = Zstd.load(ZstdSettings.from(parser::get)); // once per JVM; parser is the HakunaConfigParser
register(new ZstdFeature(zstd));
register(GzipInterceptor.class);
register(PreEncodedBytesWriter.class);
register(GunzipInterceptor.class);
```

## libzstd

The module does not ship libzstd. It loads the system's, version 1.4.0 or newer: `libzstd.so.1` (`libzstd.1.dylib`,
`zstd.dll`) on the dynamic linker's search path. Debian and Ubuntu, also their container images, always have it
(`libzstd1`); on Alpine it is the package `zstd-libs`.

When it cannot be loaded, `Zstd.load` logs one line at `WARN` and returns null, with which `ZstdFeature` serves gzip.

Calling native code is a restricted operation: start the JVM with `--enable-native-access=ALL-UNNAMED` to avoid a
warning (a future Java release will require it).

## Settings

| Key | Default | Description |
| --- | --- | --- |
| `zstd.library` | the system's | Path of the libzstd file |
| `zstd.level` | `1` | Compression level, -100-19. Levels 2-4 do not make GeoJSON smaller than 1 does; 6 does by 5-9 % in four to five times the time |
| `zstd.window_log` | `16` | log2 of the window, 10-23 (browsers refuse more). Most of the memory: at level 1 a response being written takes 0.5 MB with 16, 1.0 MB with 17 and 1.1 MB with 18 of native memory. A larger window does not make GeoJSON smaller |
| `zstd.min_size` | `1024` | A shorter response, in bytes, is sent as it is: it is one packet either way |
| `zstd.idle_contexts` | `8` | Native contexts kept for the next responses. There is no limit to those in use, other than the number of responses being written |

Values that are not valid fail with `IllegalArgumentException`.

## What it does

- The encoding is the one with the greatest weight (`q`) in `Accept-Encoding`; of equal ones zstd, then gzip, then none.
  `*` is taken for gzip: a client that names no encoding hardly means one as new as zstd. (`GzipFilter` does not read
  weights: it sends gzip also for `gzip;q=0`.)
- `Vary: Accept-Encoding` is added whenever the answer depends on it, also when it is not compressed.
- As with `GzipFilter`, not compressed: a response with a `Content-Encoding` or `Content-Length` of its own, images other
  than SVG, and one without an entity. Tiles stored gzipped are sent as they are.
- The response is streamed. With the default window compressed bytes leave after every 64 kB, which is also what the
  JSON writer hands over at a time. `flush()` on the stream makes everything so far readable to the client.
- A response that fails before it is committed is replaced by the error response as usual. After that Jersey ends the
  HTTP response as if it was whole, and Chromium takes a zstd frame without its end for a whole one, too. So a block of
  the reserved type is written, which every decoder must reject: the client gets an error instead of a part of the data.
  For this the writer has to fail: sources that log an error and end the stream are not noticed.

A shared cache in front that keeps responses by the text of `Accept-Encoding` (nginx does, when it sees `Vary`) will keep
one for each browser. Normalise the header there.

The module's tests skip themselves when the library is not found (unless `ZSTD_REQUIRED` is set).

## Status and support

This is a community module under `src-community/`. It is built and (automatically)
tested together with the Hakunapi core modules, but it is not actively developed and
is not covered by the support the National Land Survey of Finland provides for core
modules. Maintenance depends on the submitters and other contributors.

See [SUBMITTERS](SUBMITTERS) for authors and [CONTRIBUTING.md](../../CONTRIBUTING.md)
for how to contribute.
