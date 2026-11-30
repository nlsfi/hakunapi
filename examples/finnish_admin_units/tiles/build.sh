#!/bin/sh
# Builds the reference webapp with the tiles modules added, into stage/features
set -e
cd "$(dirname "$0")/../../.."
mvn -DskipTests -pl webapp-jakarta/hakunapi-simple-webapp-jakarta,src-community/hakunapi-tiles-servlet-jakarta,src-community/hakunapi-tiles-source-vectortile -am package
STAGE=examples/finnish_admin_units/tiles/stage/features
rm -rf "$STAGE" && mkdir -p "$STAGE"
python3 -m zipfile -e webapp-jakarta/hakunapi-simple-webapp-jakarta/target/features.war "$STAGE"
cp src-community/hakunapi-tiles-core/target/hakunapi-tiles-core-*-SNAPSHOT.jar \
   src-community/hakunapi-tiles-servlet-jakarta/target/hakunapi-tiles-servlet-jakarta-*-SNAPSHOT.jar \
   src-community/hakunapi-tiles-source-vectortile/target/hakunapi-tiles-source-vectortile-*-SNAPSHOT.jar \
   "$STAGE/WEB-INF/lib/"

# MapLibre for index.html, served locally so the preview works without a CDN
VENDOR=examples/finnish_admin_units/tiles/vendor
if [ ! -f "$VENDOR/maplibre-gl.js" ]; then
  mkdir -p "$VENDOR" && TMP=$(mktemp -d)
  (cd "$TMP" && npm pack maplibre-gl@4.7.1 >/dev/null && tar -xzf maplibre-gl-4.7.1.tgz package/dist)
  cp "$TMP"/package/dist/maplibre-gl.js "$TMP"/package/dist/maplibre-gl.css "$VENDOR/"
  rm -rf "$TMP"
fi
