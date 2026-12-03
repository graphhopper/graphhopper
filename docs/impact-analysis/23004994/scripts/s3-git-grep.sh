#!/usr/bin/env bash
# Tool 2: git grep - who uses the SIS (callers, data types, content types, config)
cd "$(git rev-parse --show-toplevel)"
echo '$ git grep -n "MapMatchingResource" -- "*.java"   # who references the resource class'
git grep -n "MapMatchingResource" -- '*.java' | grep -v "^web-bundle/src/main/java/com/graphhopper/resources/MapMatchingResource.java"
echo
echo '$ git grep -n "GpxConversions.getEntries(\|jackson.Gpx;" -- "*.java"   # who turns GPX into Observations'
git grep -n -e "GpxConversions.getEntries(" -e "import com.graphhopper.jackson.Gpx;" -- '*.java'
echo
echo '$ git grep -n -e "application/gpx+xml" -e "contentType" -e "/match" -- <main code, UI, docs>   # how clients call /match'
git grep -n -e "application/gpx+xml" -e "contentType:" -e "Content-Type" -e "/match?" -e 'basePath = "match"' -- \
  'web-bundle/src/main' 'web/src/main' 'map-matching/README.md' 'docs' 'client-hc/src/main' ':!*bundle.*.js' ':!docs/impact-analysis'
echo
echo '$ git grep -n -e "Access-Control-Allow-Headers" -A1 -- web-bundle/src/main   # CORS config for browser JSON POSTs'
git grep -n -A1 "Access-Control-Allow-Headers" -- web-bundle/src/main
echo
echo '$ git grep -n -e "addDeserializer(GHPoint" -e "fromJson(double" -- web-api/src/main   # how JSON [lon,lat] becomes GHPoint'
git grep -n -e "addDeserializer(GHPoint" -e "static GHPoint fromJson" -- web-api/src/main
echo
echo '$ git grep -n -e "gpx.trk.get(0)" -- web-bundle/src/main   # GPX-only data the resource reads'
git grep -n "gpx.trk" -- web-bundle/src/main/java/com/graphhopper/resources/MapMatchingResource.java
