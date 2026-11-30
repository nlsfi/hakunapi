# Division into Administrative Areas (vector)

This example project demonstrates how to create an OGC API Features service with hakunapi to provide Finland's administrative boundaries available from the National Land Survey of Finland (Maanmittauslaitos).

The dataset depicts the municipalities, regions, Regional State Administrative Agencies, Wellbeing Services Counties, and the national border of Finland.

## About the Dataset

The Division into Administrative Areas dataset is produced and maintained by the National Land Survey of Finland. It includes comprehensive administrative boundary data for Finland at multiple hierarchical levels and map scales.

The 2026 dataset contains five administrative hierarchy levels: Municipalities (Kunta), Regions (Maakunta), Regional State Administrative Agencies (Aluehallintovirasto), Wellbeing Services Counties (Hyvinvointialue), and Nations (Valtakunta). Each level is available at five map scales: 1:10,000, 1:100,000, 1:250,000, 1:1,000,000, and 1:4,500,000, resulting in 25 total feature collections.

The dataset is updated annually in January to reflect municipal boundary changes. For complete technical specifications, see the [official product description](https://www.maanmittauslaitos.fi/en/maps-and-spatial-data/datasets-and-interfaces/product-descriptions/division-administrative-areas-vector).

## Getting the Data

### Download from Maanmittauslaitos

The GeoPackage files can be downloaded from the National Land Survey of Finland's open data portal:

1. Visit [Maanmittauslaitos Open Data](https://www.maanmittauslaitos.fi/en/maps-and-spatial-data/datasets-and-interfaces)
2. Navigate to the Division into Administrative Areas (vector) dataset
3. Download the zip files for your desired scales
4. Extract each zip file to obtain the GeoPackage files

The extracted GeoPackage files should follow this naming convention:
- `SuomenHallinnollisetKuntajakopohjaisetAluejaot_2026_10k.gpkg`
- `SuomenHallinnollisetKuntajakopohjaisetAluejaot_2026_100k.gpkg`
- `SuomenHallinnollisetKuntajakopohjaisetAluejaot_2026_250k.gpkg`
- `SuomenHallinnollisetKuntajakopohjaisetAluejaot_2026_1000k.gpkg`
- `SuomenHallinnollisetKuntajakopohjaisetAluejaot_2026_4500k.gpkg`

Each GeoPackage file contains all five administrative levels as separate tables (Kunta, Maakunta, Aluehallintovirasto, Hyvinvointialue, Valtakunta).

### License

The dataset is available under the **National Land Survey open data Attribution CC 4.0 licence**.

When using this data, include the attribution:
```
Contains data from Division into administrative areas (vector), National Land Survey of Finland
```

See the [official license](https://www.maanmittauslaitos.fi/en/opendata-licence-cc40) for details.

## Setting Up the Data

This example uses GeoPackage files directly, so no database setup is required.

1. Place the downloaded GeoPackage files in the `examples/finnish_admin_units/` directory (or update the paths in `administrative_areas.properties`)

2. Each GeoPackage file contains tables for all five administrative levels:
   - Kunta (Municipalities)
   - Maakunta (Regions)
   - Aluehallintovirasto (Regional State Administrative Agencies)
   - Hyvinvointialue (Wellbeing Services Counties)
   - Valtakunta (Nations)

## Configuring and running hakunapi with tomcat

hakunapi by default builds into a war package called `features.war`. For the following we'll assume you have a tomcat instance running on localhost on port 8080.

First build the project with `mvn clean package` and give the built war to your tomcat instance to load.

Now we need to tell hakunapi where to look for the configuration file. First, create a directory to contain the configuration files. We will create ours in `/app/features_admin_areas/`.
```
mkdir -p /app/features_admin_areas
```

and copy the example config file there
```
cp examples/finnish_admin_units/administrative_areas.properties /app/features_admin_areas/
```

If you placed your GeoPackage files somewhere other than the example directory, update the `collections.*.db` paths in `administrative_areas.properties` to point to the correct locations.

On startup hakunapi will look for system property `{context_path}.hakuna.config.path` (e.g. `features.hakuna.config.path`) followed by `hakuna.config.path` if the first one didn't work. This property is used to control where hakunapi searches for the main configuration file of the hakunapi instance. In our case we'll need to add `-Dfeatures.hakuna.config.path=/app/features_admin_areas/administrative_areas.properties` to the tomcat launch options.

Now hakunapi can find the configuration file and the GeoPackage data files.

Restart your tomcat instance and navigate to http://localhost:8080/features

The service provides 25 feature collections (5 administrative levels × 5 scales each). Browse the collections at http://localhost:8080/features/collections

## Preparing for Production

### Configure Contact Information

Edit `administrative_areas.properties` and update the contact information:

```properties
api.contact.name=Your Name or Organization
api.contact.email=contact@example.com
api.contact.url=https://your-organization.com
```

### Configure Server Endpoints

Update the server URL configuration to match your production environment:

```properties
servers=production
servers.production.url=https://your-domain.com/features
servers.production.description=Production server
```

### Output Formats

The service provides three output formats by default:
- **GeoJSON** (`f=json`) - Default format for spatial data
- **HTML** (`f=html`) - Human-readable web interface
- **CSV** (`f=csv`) - Tabular data export with geometries as WKT (Well-Known Text)

### API Limits

Configure request limits in `administrative_areas.properties`:

```properties
getfeatures.limit.default=1000
getfeatures.limit.max=10000
```

## Vector tiles (OGC API - Tiles)

The `tiles/` directory publishes the municipalities (Kunta) as Mapbox Vector Tiles from the same GeoPackage files. Both scales are served as one MVT layer `kunta`: the 1:100k data is used at low zoom levels and the 1:10k data at high zoom levels (WebMercatorQuad: zoom 0-9 / 10-24, ETRS-TM35FIN: zoom 0-6 / 7-13).

### Data

The tiles are made from the 1:10,000 and 1:100,000 GeoPackage files, downloaded as described in [Getting the Data](#getting-the-data) above. Place the two 2026 files in `examples/finnish_admin_units/tiles/data/` (ignored by git). For another year, update the paths in `tiles/cfg-kunta/tiles.properties`.

### Running

Requires Docker (Maven runs inside the image build). The preview pages load MapLibre GL, OpenLayers and proj4 from unpkg.com. Run from `examples/finnish_admin_units/tiles/`:

```
docker compose -f docker-compose.kunta.yml up --build
```

The Docker build passes `maven-settings.xml` to Maven as a build secret (it does not end up in the image). The committed file is plain Maven Central access. If the build needs a proxy or a mirror, point to your own file instead of editing it: `MAVEN_SETTINGS_XML=$HOME/.m2/settings.xml docker compose -f docker-compose.kunta.yml up --build`.

- Map preview (Web Mercator, MapLibre GL): http://localhost:8094/
- Map preview (ETRS-TM35FIN, OpenLayers): http://localhost:8094/tm35.html
- API: http://localhost:8094/features/

### Tile URLs

Tile URLs follow the OGC API - Tiles order `/{tileMatrix}/{tileRow}/{tileCol}`, i.e. row (y) before column (x). This differs from the common XYZ `/{z}/{x}/{y}` order, so adapt URL templates accordingly. Find the exact tile endpoints from the `tiles` links of the collection or dataset at http://localhost:8094/features/.

### Tiles only (without the Features API)

To publish only the tiles, uncomment `hakuna.features=false` in `tiles/cfg-kunta/tiles.properties` and restart the example. The Features operations and conformance classes are then left out (`/collections/{id}/items` etc. return 404). The collections stay configured, because the dataset tile layer reads the data from them. Only the dataset tiles `/tiles/...` are served, and the service has no `/collections`. The Features output formats are no longer needed, so `formats=geojson,html` can be reduced to `formats=html`.
