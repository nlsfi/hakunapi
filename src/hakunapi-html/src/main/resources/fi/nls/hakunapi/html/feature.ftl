<#include "backgroundMap.ftl">
<!doctype html>
<html lang="${lang!'en'}">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
<#list links as link>
  <#if isSafeUrl(link.href)><link rel="${link.rel}" type="${link.type}" title="${link.title}" href="${link.href}"/></#if>
</#list>
  <link href="https://cdn.jsdelivr.net/npm/bootstrap@5.3.8/dist/css/bootstrap.min.css" rel="stylesheet" integrity="sha384-sRIl4kxILFvY47J16cr9ZwB07vP4J8+LH7qKQnuqkuIAvNWLzeN8tE5YBujZqJLB" crossorigin="anonymous">
  <#include "mapLibs.ftl">
  <title>${featureType.name} - ${id}</title>
  <style>
  </style>
</head>
<body>
<#assign crsUri = (srid == 84)?then("http://www.opengis.net/def/crs/OGC/1.3/CRS84", "http://www.opengis.net/def/crs/EPSG/0/" + srid?c)>
<main>
  <div class="container py-4">
    <nav class="nav justify-content-between" aria-label="breadcrumb">
      <ol class="breadcrumb">
        <li class="breadcrumb-item"><a class="d-flex align-items-center text-dark text-decoration-none" href="../../../${langQuery}">Home</a></li>
        <li class="breadcrumb-item"><a class="d-flex align-items-center text-dark text-decoration-none" href="../../../collections${langQuery}">Collections</a></li>
        <li class="breadcrumb-item"><a class="d-flex align-items-center text-dark text-decoration-none" href="../../../collections/${featureType.name?url}${langQuery}">${featureType.name}</a></li>
        <li class="breadcrumb-item"><a class="d-flex align-items-center text-dark text-decoration-none" href="../../../collections/${featureType.name?url}/items${langQuery}${langQuery?has_content?then('&', '?')}crs=${crsUri}">Items</a></li>
        <li class="breadcrumb-item active" aria-current="page">${id}</li>
      </ol>
      <ul class="nav">
<#if availableLanguages?size gt 1>
        <li class="nav-item align-self-start me-3">
          <label class="visually-hidden" for="lang-select">Language</label>
          <select class="form-select form-select-sm" id="lang-select" aria-label="Language">
            <#list availableLanguages as available>
            <option value="${available}"<#if available == lang!""> selected</#if> lang="${available}">${available}</option>
            </#list>
          </select>
        </li>
</#if>
        <li class="nav-item">
          <a class="text-decoration-none fs-5 py-1 me-3" id="json-link" target="_blank">JSON</a>
        </li>
        <li class="nav-item">
          <a href="https://github.com/nlsfi/hakunapi" target="_blank">
            <svg width="32" height="32" viewBox="0 0 98 96" xmlns="http://www.w3.org/2000/svg"><path fill-rule="evenodd" clip-rule="evenodd" d="M48.854 0C21.839 0 0 22 0 49.217c0 21.756 13.993 40.172 33.405 46.69 2.427.49 3.316-1.059 3.316-2.362 0-1.141-.08-5.052-.08-9.127-13.59 2.934-16.42-5.867-16.42-5.867-2.184-5.704-5.42-7.17-5.42-7.17-4.448-3.015.324-3.015.324-3.015 4.934.326 7.523 5.052 7.523 5.052 4.367 7.496 11.404 5.378 14.235 4.074.404-3.178 1.699-5.378 3.074-6.6-10.839-1.141-22.243-5.378-22.243-24.283 0-5.378 1.94-9.778 5.014-13.2-.485-1.222-2.184-6.275.486-13.038 0 0 4.125-1.304 13.426 5.052a46.97 46.97 0 0 1 12.214-1.63c4.125 0 8.33.571 12.213 1.63 9.302-6.356 13.427-5.052 13.427-5.052 2.67 6.763.97 11.816.485 13.038 3.155 3.422 5.015 7.822 5.015 13.2 0 18.905-11.404 23.06-22.324 24.283 1.78 1.548 3.316 4.481 3.316 9.126 0 6.6-.08 11.897-.08 13.526 0 1.304.89 2.853 3.316 2.364 19.412-6.52 33.405-24.935 33.405-46.691C97.707 22 75.788 0 48.854 0z" fill="#24292f"/></svg>
          </a>
        </li>
      </ul>
    </nav>

    <header class="pb-2 mb-2">
      <h1 class="mb-0">${featureType.title!featureType.name} / ${id}</h1>
      <small class="text-secondary">${featureType.name}</small>
      <#if featureType.description??><p class="mt-2">${featureType.description}</p></#if>
      <#if featureType.geom??>
      <label for="crs">Switch CRS:</label>
      <select name="crs" id="crs" onchange="var p = new URLSearchParams(window.location.search); p.set('crs', this.options[this.selectedIndex].value); window.location.search = p.toString()">
        <#list featureType.geom.srid as availableSRID>
        <#assign optionUri = (availableSRID == 84)?then("http://www.opengis.net/def/crs/OGC/1.3/CRS84", "http://www.opengis.net/def/crs/EPSG/0/" + availableSRID?c)>
        <option value="${optionUri}"<#if availableSRID == srid> selected</#if>><#if availableSRID == 84>CRS84<#else>EPSG:${availableSRID?c}</#if></option>
        </#list>
      </select>
      </#if>
    </header>
    
    <#if featureType.geom??>
    <div id="map" class="border pb-3 mb-3" style="height: 360px;"></div>
    </#if>
    
    <h2>Properties</h2>
    <table class="table">
      <tbody>
        <tr>
          <td>id</td>
          <td>${id}</td>
        </tr>
        <#list properties as key, value>
        <tr>
          <td>${key}</td>
              <#if value??>
              <#if value?is_enumerable>
              <td><table><#list value as vv><tr><td>${vv}</td></tr></#list></table></td>
              <#else>
              <td>${value!""}</td>
              </#if>
              <#else>
              <td/>
              </#if>
        </tr>
        </#list>
      </tbody>
    </table>
       
    <footer class="pt-3 mt-4 text-muted border-top">Powered by hakunapi</footer>
  </div>
</main>
<script>
const url = new URL(window.location.href);
url.searchParams.set('f', 'json');
document.getElementById("json-link").href = url.toString();

// Navigating from the picker keeps every other query parameter, so switching
// language does not drop f, bbox, limit and the like
const langSelect = document.getElementById("lang-select");
if (langSelect) {
  langSelect.addEventListener("change", function () {
    const target = new URL(window.location.href);
    target.searchParams.set('lang', this.value);
    window.location.assign(target.toString());
  });
}
</script>
<script src="https://cdn.jsdelivr.net/npm/bootstrap@5.3.8/dist/js/bootstrap.bundle.min.js" integrity="sha384-FKyoEForCGlyvwx9Hj09JcYn3nv7wiPVlz7YYwJrWVcXK/BmnVDxM+D2scQbITxI" crossorigin="anonymous"></script>
<#if featureType.geom??>
<script>
<#if bgProj4?has_content>
var crsConfig = {
  resolutions: [
    8192, 4096, 2048, 1024, 512, 256, 128, 64, 32, 16, 8, 4, 2, 1, 0.5, 0.25
  ]
};
<#if settings.tileOriginX?? && settings.tileOriginY??>
crsConfig.origin = [${settings.tileOriginX?trim?number?c}, ${settings.tileOriginY?trim?number?c}];
</#if>
var crs = new L.Proj.CRS("EPSG:${srid?c}",
  ${jsonString(bgProj4)},
  crsConfig)
<#elseif bgWebMercator>
var crs = L.CRS.EPSG3857;
</#if>
// Without a tile layer Leaflet has no max zoom, which breaks fitBounds for a single point
var map = L.map('map', { <#if bgProjected>crs: crs, </#if><#if !bgTileUrl?has_content>maxZoom: <#if bgProj4?has_content>15<#else>18</#if></#if> });
<#if bgTileUrl?has_content>
L.tileLayer(${jsonString(bgTileUrl)}, {
    <#if bgProj4?has_content>minZoom: 0, maxZoom: 15, </#if><#if settings.tileAttribution??>attribution: ${jsonString(settings.tileAttribution)}</#if>
}).addTo(map);
<#else>
document.getElementById('map').style.background = '#fff';
map.attributionControl.addAttribution('No background map for this coordinate system');
</#if>

<#if geometry??>
var data = ${dataJson?no_esc};
var layer = L.geoJSON(data, {
  <#if bgProjected>
  coordsToLatLng: function(coords) {
    var point = L.point(coords[0], coords[1]);
    return crs.projection.unproject(point);
  },
  </#if>
  onEachFeature: function (feature, layer) {
    // Built as a node: Leaflet would read a string as HTML
    const popup = document.createElement('span');
    popup.textContent = feature.id;
    layer.bindPopup(popup);
  }
}).addTo(map);
map.fitBounds(layer.getBounds());
</#if>
</script>
</#if>
</body>
</html>