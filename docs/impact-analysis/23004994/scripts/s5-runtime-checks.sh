#!/usr/bin/env bash
# B4 checks against the running server (same server as s1): things a static tool cannot show
echo "# a) CORS pre-flight a browser sends before a JSON POST to /match (CORSFilter)"
echo "\$ curl -i -X OPTIONS -H 'Origin: http://example.org' -H 'Access-Control-Request-Headers: Content-Type' localhost:8989/match"
curl -s -i -X OPTIONS -H 'Origin: http://example.org' -H 'Access-Control-Request-Method: POST' -H 'Access-Control-Request-Headers: Content-Type' localhost:8989/match \
  | grep -E "^HTTP|Access-Control-Allow-(Headers|Origin)" | sed 's/^/   /'
echo
echo "# b) How a bad JSON coordinate is reported today by the existing JSON endpoint POST /route"
echo "\$ curl -X POST -H 'Content-Type: application/json' -d '{\"points\":[[\"x\",42.6],[1.54,42.62]],\"profile\":\"car\"}' localhost:8989/route"
curl -s -w '   (HTTP %{http_code})\n' -X POST -H 'Content-Type: application/json' -d '{"points":[["x",42.6],[1.54,42.62]],"profile":"car"}' localhost:8989/route | sed 's/^{/   {/'
echo "   -> GHPointDeserializer's own message ('point is invalid: ...') is lost; Dropwizard's"
echo "      JsonProcessingExceptionMapper (framework code, not in this repository) answers instead."
echo
echo "# c) A GPX trace with 0 points is accepted today and gives an empty path (no validation)"
echo "\$ curl -X POST -H 'Content-Type: application/gpx+xml' --data-binary @web/src/test/resources/no_trkpt.gpx 'localhost:8989/match?profile=car'"
cd "$(git rev-parse --show-toplevel)"
curl -s -w '\n   (HTTP %{http_code})\n' -X POST -H 'Content-Type: application/gpx+xml' --data-binary @web/src/test/resources/no_trkpt.gpx 'localhost:8989/match?profile=car' \
  | python3 -c "import sys,json;t=sys.stdin.read().split('\n');d=json.loads(t[0]);p=d['paths'][0];print('   paths[0]: distance =',p['distance'],', points = \"'+p['points']+'\", map_matching =',d['map_matching']);print(t[1])"
echo
echo "# d) The same trace with lat and lon swapped (the mistake a JSON [lon,lat] list invites)"
echo "\$ sed -E 's/lat=\"([^\"]*)\" lon=\"([^\"]*)\"/lat=\"\\2\" lon=\"\\1\"/' andorra_for_map_matching.gpx > swapped.gpx; curl ... --data-binary @swapped.gpx"
sed -E 's/lat="([^"]*)" lon="([^"]*)"/lat="\2" lon="\1"/' map-matching/files/andorra_for_map_matching.gpx > /tmp/swapped.gpx
curl -s -w '\n   (HTTP %{http_code})\n' -X POST -H 'Content-Type: application/gpx+xml' --data-binary @/tmp/swapped.gpx 'localhost:8989/match?profile=car' | sed 's/^{/   {/' | cut -c1-200
