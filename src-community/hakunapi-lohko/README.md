# hakunapi-lohko

An output format of features as columns in blocks ("lohko" is Finnish for block). It is meant for an application that reads
features from its own service: the response is smaller than GeoJSON and quicker to read, and the first features can be drawn
while the rest are still on the way.

| | |
| --- | --- |
| Id in `formats` and `f=` | `lohko` |
| Media type | `application/vnd.hakunapi.lohko; version=1` |

It has the same features, ids, properties and coordinates as the GeoJSON of the same request.

## Enabling

```
formats=json,html,lohko
```

```xml
<dependency>
    <groupId>fi.nls.hakunapi</groupId>
    <artifactId>hakunapi-lohko</artifactId>
</dependency>
```

**List it after `json`.** Of the formats that a request accepts equally, such as with `Accept: */*`, the one listed first is
the answer.

`formats.lohko.formatter.degrees` and `formats.lohko.formatter.meters` are the numbers of decimals, as for GeoJSON
(`minFloat,maxFloat,minDouble,maxDouble,minOrdinate,maxOrdinate`; `0,5,0,8,0,7` and `0,5,0,8,0,3` by default). A service
that has set them for GeoJSON should set the same here.

Ask with GeoJSON as the alternative, and a service without this format answers too:

```
Accept: application/vnd.hakunapi.lohko; version=1, application/geo+json;q=0.9
```

- `/collections/{collectionId}/items` and `/collections/{collectionId}/items/{featureId}`.
- `/items?collections=...` with exactly one collection, otherwise `400 Bad Request`.
- The response has no compression of its own. It is made to be compressed: use gzip, or zstd
  ([hakunapi-encoding-zstd-jakarta](../hakunapi-encoding-zstd-jakarta/README.md)).
- Hakunapi does not compare the parameters of a media type, so also one that asks for another `version` gets this one. The
  version is in `Content-Type` and in the response.

## The format, version 1

Everything needed for writing a reader is here. Integers are little-endian. *u8, u16, u32* are unsigned, *i32, i64* signed
two's complement, *f64* is IEEE 754. Text is UTF-8.

**varint**: an unsigned integer as LEB128: seven bits in each byte, the lowest first, the high bit set in all bytes but the
last; at most 10 bytes. **difference**: a signed integer *v* as the varint of its zigzag form: `2v` when `v >= 0`, else
`-2v - 1`.

### Frames

The response is a sequence of frames, with nothing between them or after the last:

| | |
| --- | --- |
| u8 | kind, an ASCII letter |
| u32 | length of the body in bytes |
| | body |

| Kind | Body | How many |
| --- | --- | --- |
| `H` | JSON: what the blocks have | one, the first |
| `B` | a block of features | any number, also none |
| `E` | JSON: the end | one, the last |

- **A response without `E` has been cut off** and a reader must treat it as an error. HTTP does not always tell it: the
  status was sent before the failure.
- A reader skips a frame of a kind it does not know. New kinds may be added to version 1. So may new members of the JSON
  objects.
- The length comes from the network. A reader should reserve memory as the bytes come, not by the length.

### `H`

```json
{"version":1,"decimals":7,"axes":"xy","id":"i64","columns":[{"name":"name","type":"text"},{"name":"floors","type":"i32"}]}
```

| | |
| --- | --- |
| `version` | 1. A reader must reject any other |
| `decimals` | of the coordinates: a coordinate is its integer divided by 10^`decimals` |
| `axes` | what the coordinate sections are, in order: `xy`, `xyz` or `xyzm`, or `yxz`... when the axis order of the CRS is northing (latitude) first, see below |
| `id` | the type of the ids: `i64` or `text` |
| `columns` | the properties of the features, in the order of their sections in a block |

`columns` has the properties that were written: those chosen with `properties` when the request has it. When the response has no
features it is empty.

The CRS is not told: it is the one asked with `crs`, CRS84 by default. **The first coordinate section always has x (easting,
longitude) and the second y (northing, latitude).** `axes` beginning with `yx` means that GeoJSON in this CRS has them the
other way round, unless GeoJSON has been configured with `forceLonLat`; a reader that wants the CRS's own order swaps them.

Types:

| Type | Values | Property types |
| --- | --- | --- |
| `bool` | u8, 0 or 1 | `BOOLEAN` |
| `i32` | i32 | `INT` |
| `i64` | i64 | `LONG` |
| `f64` | f64 | `FLOAT`, `DOUBLE`, rounded to the decimals that GeoJSON has. Never NaN or infinite: they are null |
| `text` | text | `STRING`, `UUID`; `DATE`, `TIMESTAMP` and `TIMESTAMPTZ` as GeoJSON has them |
| `json` | a JSON document as text | `JSON`, `ARRAY`, and a geometry that is not the feature's own, as GeoJSON |

### `B`

| | |
| --- | --- |
| u32 | *count*: features in the block, at least 1 |
| u32 | *points*: coordinates in the block, the size of each coordinate section |
| u32 × *n* | length of each section in bytes |
| | the sections |

There are *n* = 2 + (length of `axes`) + (length of `columns`) sections: **ids**, **shapes**, one for **each ordinate** and one
for **each column**. Each begins at the next multiple of 8 bytes from the beginning of the body, so that numbers can be read
through an aligned array when the body is; the bytes between are zero and not in the lengths. The body, too, is padded to a
multiple of 8.

A block is read without the others. A reader must not assume anything of the sizes of the blocks. (Written now: 100
features in the first block, 1000 in the others, or fewer when the block has 256 kB of coordinates or 1 MB of text.)

### Values: the ids and the columns

| | |
| --- | --- |
| u8 | *encoding* |
| u8 | 1 when there is a bitmap of nulls, else 0 |
| u16 | 0 |
| u32 | *texts*: for `text` and `json` the number of texts, else 0 |
| | bitmap, if any: bit *i* mod 8 (0 = the lowest) of byte *i* div 8 is 1 when the value of feature *i* is null. Padded with zeros to a multiple of 8 bytes |
| | the values |

There is always a value for each of the *count* features. What it is for a null has no meaning. Ids are never null.

| Encoding | For | The values |
| --- | --- | --- |
| 0 | all types | `bool`, `i32`, `i64`, `f64`: *count* numbers. `text`, `json`: *texts* (= *count*) lengths in bytes, u32, and after them the texts one after another |
| 1 | `text` | a list of words: *count* × u16, which of the texts each feature has (from 0), padded with zeros to a multiple of 8 bytes from the beginning of the section; then *texts* lengths and the texts as above |
| 2 | `i64` ids | *count* differences from the id before, the first from 0. Only when every id is within ±2^51, so that a reader that has only 64-bit floats is exact |

A reader must reject an encoding it does not know.

### Shapes

For each feature varints: the type of the geometry, then the numbers of its members.

| | Type | Numbers |
| --- | --- | --- |
| none | 0 | |
| Point | 1 | |
| LineString | 2 | points |
| Polygon | 3 | rings; for each ring its points |
| MultiPoint | 4 | points |
| MultiLineString | 5 | lines; for each line its points |
| MultiPolygon | 6 | polygons; for each polygon: rings, for each ring its points |

An empty Point is written as 0, and an empty Point in a MultiPoint is left out. A GeometryCollection cannot be written; neither
does Hakunapi's GeoJSON write it.

**A ring of a polygon is without its closing point**, in the numbers of points and in the coordinates. The reader adds the
first point of the ring to its end, if the ring has any points. A closing point that has another z or m than the first one
gets those of the first one.

### Coordinates

A section has *points* differences: the first from 0, each of the others from the one before it in the same section,
whichever feature that belongs to. The sum so far, divided by 10^`decimals`, is the coordinate. The points are in the order of
the features, in each in the order of the numbers of its shape.

z and m are there when the CRS is configured with them (`srid.<code>.geometryDimension`), also in GeoJSON. For a
geometry without them they are 0. A coordinate that is not a number, z and m too, fails the response.

### `E`

```json
{"numberReturned":1000,"next":"https://example.org/collections/buildings/items?limit=1000&next=1001"}
```

`numberReturned` is the number of features in the blocks. `next` is the address of the next page, and is missing from the last.

### Example

A point with the id 5 at 24.5, 60.25 and the property `floors` 3, in hexadecimal:

```
42                       # B
58 00 00 00              # the body is 88 bytes
01 00 00 00              # one feature
01 00 00 00              # one point
09 00 00 00              # the sections' lengths: ids
01 00 00 00              # shapes
05 00 00 00              # x
05 00 00 00              # y
0c 00 00 00              # floors
00 00 00 00              # up to a multiple of 8

02 00 00 00 00 00 00 00  # ids: differences, no nulls
0a                       # 5
00 00 00 00 00 00 00

01                       # shapes: Point
00 00 00 00 00 00 00

80 9d d3 e9 01           # x: 245000000
00 00 00

c0 ae cb be 04           # y: 602500000
00 00 00

00 00 00 00 00 00 00 00  # floors: values, no nulls
03 00 00 00              # 3
00 00 00 00
```

## How it is written

- A block is gathered in memory before it is written, so what a response takes is the size of a block, not of the response. A
  single feature larger than the limits makes a block as large as it is.
- Nothing is written before the first block is full. An error until then is an ordinary error response.
- Every block is flushed, but what is on the way may still hold it back: Jersey until there are
  `hakuna.content-length-buffer` (8192) bytes, Hakunapi's gzip until its own buffers are full (zstd passes a flush on), and a
  proxy that buffers responses (nginx, `proxy_buffering`).
- `GET` headers do not run the query a second time: the number of features and the next page are in `E`.

## Status and support

This is a community module under `src-community/`. It is built and (automatically)
tested together with the Hakunapi core modules, but it is not actively developed and
is not covered by the support the National Land Survey of Finland provides for core
modules. Maintenance depends on the submitters and other contributors.

See [SUBMITTERS](SUBMITTERS) for authors and [CONTRIBUTING.md](../../CONTRIBUTING.md)
for how to contribute.
