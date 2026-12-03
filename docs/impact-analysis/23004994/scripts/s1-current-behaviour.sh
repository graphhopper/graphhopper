#!/usr/bin/env bash
# Current behaviour of POST /match (server started with:
#   java -jar web/target/graphhopper-web-*.jar server config-example.yml  -Ddw.graphhopper.datareader.file=core/files/andorra.osm.pbf)
cd "$(git rev-parse --show-toplevel)"
GPX=map-matching/files/andorra_for_map_matching.gpx
URL="localhost:8989/match?profile=car&type=json&instructions=false"
# the same 21 GPS points as the GPX file, written as a JSON list of [lon, lat] (the order POST /route uses)
JSON=$(grep -o 'lat="[^"]*" lon="[^"]*"' $GPX | sed -E 's/lat="([^"]*)" lon="([^"]*)"/[\2,\1]/' | paste -sd, | sed 's/^/{"points":[/; s/$/]}/')

echo "# 1) Today: the GPS trace sent as a GPX file (21 <trkpt>) -> works"
echo "\$ curl -X POST -H 'Content-Type: application/gpx+xml' --data-binary @$GPX '$URL'"
curl -s -o /tmp/match-gpx.json -w '   HTTP %{http_code}\n' -X POST -H 'Content-Type: application/gpx+xml' --data-binary @$GPX "$URL"
python3 -c "import json;d=json.load(open('/tmp/match-gpx.json'));p=d['paths'][0];print('   paths[0].distance =',round(p['distance'],1),'m, time =',p['time'],'ms, map_matching =',d['map_matching'])"
echo
echo "# 2) The CR: the SAME 21 points sent as a JSON list of coordinates -> rejected"
echo "\$ curl -X POST -H 'Content-Type: application/json' -d '${JSON:0:70}...]}' '$URL'"
curl -s -w '\n   HTTP %{http_code}\n' -X POST -H 'Content-Type: application/json' -d "$JSON" "$URL" | sed 's/^{/   {/'
echo
echo "# 3) Why: Jersey has only ONE resource method for POST /match, and it consumes XML only"
echo "\$ grep 'POST    /match' graphhopper.log ; grep -n '@Consumes' MapMatchingResource.java"
grep -E "^ +POST +/match \(" "${GH_LOG:-graphhopper.log}" | sed 's/^ */   /'
grep -n "@Consumes" web-bundle/src/main/java/com/graphhopper/resources/MapMatchingResource.java | sed 's/^/   MapMatchingResource.java:/'
