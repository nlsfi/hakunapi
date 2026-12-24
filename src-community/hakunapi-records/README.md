# hakunapi-records

Community module serving [OGC API - Records - Part 1: Core](https://docs.ogc.org/is/20-004r1/20-004r1.html)
as a *Searchable Catalog*, next to OGC API - Features and Tiles or without them. The module does the
standard: addresses, parameters, GeoJSON, HTML, OpenAPI and conformance. The records come from a
`RecordSource` that the application writes; the module has no storage and no editing.

| path | what |
| --- | --- |
| `/collections/{catalogId}` | the catalog, `itemType` is `record`; also as `application/ogc-catalog+json` |
| `/collections/{catalogId}/items` | search: `q`, `bbox`, `datetime`, `type`, `ids`, `externalIds`, `limit` |
| `/collections/{catalogId}/items/{recordId}` | one record |

`f` is `json` (GeoJSON) or, when the service has the `html` format, `html`. An unknown parameter is an error (400).
As in Features, `bbox` and `datetime` also match records that have no geometry or time.

## Writing a source

1. Extend `InMemoryRecordSource` if the records are, or can be, in memory. It searches and pages; you give the catalogs
   and the records the one asking may see:

   ```java
   public class MySource extends InMemoryRecordSource {

       @Override
       public List<Catalog> getCatalogs(RequestContext request) {
           return List.of(new Catalog("data", "Datasets", "What we have published"));
       }

       @Override
       protected Collection<CatalogRecord> getRecords(RequestContext request, String catalogId) {
           CatalogRecord record = new CatalogRecord("4f6c...");
           record.setType("dataset");
           record.setTitle("Roads");
           return List.of(record);
       }

       @Override
       public void close() {
       }
   }
   ```

   Otherwise implement `RecordSource`: `RecordQuery` has the checked conditions.
2. Take it into use, either way:
   - with a configuration file: a `RecordSourceFactory` listed in
     `META-INF/services/fi.nls.hakunapi.records.RecordSourceFactory`, and its type in the configuration:
     `records.source=mytype`. Without the key the module publishes nothing.
   - in an application of your own: add `new RecordsApiExtension(source, htmlEnabled, featuresPublished)` to the
     service's API extensions.

[ExampleRecordSource](../../webapp-jakarta/hakunapi-simple-webapp-test-jakarta/src/test/java/fi/nls/hakunapi/records/ExampleRecordSource.java)
has 20 records in two languages, some of them only for those who have logged in.

Good to know:

- **Who sees what is up to the source.** It is asked on every request, with the `RequestContext`: user, headers, path
  and languages. A record or a catalog it leaves out is a 404 like one that does not exist, and is not in `numberMatched`.
- **Responses are `Cache-Control: private`** unless the source says `isPublic()`. This covers `/collections` too.
- **`getCatalogs` may answer differently each time**, so a catalog can come and go without a restart. The OpenAPI document
  has the path with a `{catalogId}`, not the catalogs. If it fails, the service goes on without the catalogs, and the
  log tells why. A catalog must not have the id of a feature collection: the
  feature collection would win.
- **Geometry is WGS 84, longitude first.**
- **`license` is an [SPDX](https://spdx.org/licenses/) id.** For any other license the standard wants `other` and a
  link with `rel=license`.
- **`language` is the language the texts are in now**, not the original one. It becomes `Content-Language`.
- **Pages of `InMemoryRecordSource` are in the order of title and id.** A record whose title changes while someone
  pages through may be missed or seen twice; other changes do no harm.

## HTML

The pages `records.ftl` and `record.ftl` can be replaced in the template directory (`formats.html.dir`). They get what
`collectionInfo.ftl` gets (`service`, `basePath`, `lang`), and as `model`: `json` (the GeoJSON as is), `catalogId`,
`catalogTitle`, `catalogHref` and `params` (the request's parameters). The built-in ones have no scripts and load
nothing. A Content-Security-Policy that forbids inline styles takes only their looks.

The page of the catalog itself is `collectionInfo.ftl` of `hakunapi-html`, which does load Bootstrap from a CDN and has
a script. Under a strict policy it needs a template of your own.

## Limits

No CQL2 filters, sorting or `profile` parameter, no writing, no harvesting.

## Status and support

Community module under `src-community/`: built and tested with the core modules, not covered by the support the
National Land Survey of Finland provides for core modules. See [SUBMITTERS](SUBMITTERS) and
[CONTRIBUTING.md](../../CONTRIBUTING.md).
