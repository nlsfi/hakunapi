#!/bin/sh
# Fetches MapLibre GL into vendor/ for the preview page (works without a CDN) and creates maven-settings.xml
set -e
cd "$(dirname "$0")"
if [ ! -f vendor/maplibre-gl.js ]; then
  mkdir -p vendor && TMP=$(mktemp -d)
  (cd "$TMP" && npm pack maplibre-gl@4.7.1 >/dev/null && tar -xzf maplibre-gl-4.7.1.tgz package/dist)
  cp "$TMP"/package/dist/maplibre-gl.js "$TMP"/package/dist/maplibre-gl.css vendor/
  rm -rf "$TMP"
fi
# Maven settings for the Docker build; edit for a proxy or mirror if needed
[ -f maven-settings.xml ] || cp maven-settings.example.xml maven-settings.xml
