#!/bin/sh
# Fetches MapLibre GL, OpenLayers and proj4 into vendor/ for the preview pages (works without a CDN) and creates maven-settings.xml
set -e
cd "$(dirname "$0")"
# npm_fetch <package> <version> <file in package>...: copies the files into vendor/
npm_fetch() {
  pkg=$1; ver=$2; shift 2
  TMP=$(mktemp -d)
  (cd "$TMP" && npm pack "$pkg@$ver" >/dev/null 2>&1 && tar -xzf ./*.tgz)
  for f in "$@"; do cp "$TMP/package/$f" vendor/; done
  rm -rf "$TMP"
}
mkdir -p vendor
[ -f vendor/maplibre-gl.js ] || npm_fetch maplibre-gl 4.7.1 dist/maplibre-gl.js dist/maplibre-gl.css
[ -f vendor/ol.js ] || npm_fetch ol 10.11.0 dist/ol.js ol.css
[ -f vendor/proj4.js ] || npm_fetch proj4 2.15.0 dist/proj4.js
# Maven settings for the Docker build; edit for a proxy or mirror if needed
[ -f maven-settings.xml ] || cp maven-settings.example.xml maven-settings.xml
