#!/usr/bin/env bash
# Tool 1: jdeps (static, class-level dependency analysis on compiled bytecode)
# Needs: mvn -DskipTests install -pl web -am   (compiles all modules below)
cd "$(git rev-parse --show-toplevel)"
MODS="web-api core map-matching web-bundle web navigation reader-gtfs client-hc"
CP=""; for m in $MODS; do [ -d $m/target/classes ] && CP="$CP $m/target/classes"; done
OUT=docs/impact-analysis/23004994/raw/jdeps-class-dependencies.txt
jdeps -verbose:class -filter:none -e 'com\.graphhopper\..*' $CP 2>/dev/null | grep -- '->' | sed 's/^ *//' | sort -u > "$OUT"
echo "\$ jdeps -verbose:class -e 'com\\.graphhopper\\..*' <8 modules>/target/classes   # $(wc -l < $OUT) class->class edges"
show() { # $1 = target class, prints who depends on it
  echo; echo "== classes that depend on $1"
  grep -E -- "-> $1( |\$)" "$OUT" | awk '{print "   " $1}' | grep -v "$1\$" | grep -v "\\$" | sort -u
}
show com.graphhopper.resources.MapMatchingResource
show com.graphhopper.jackson.Gpx
show com.graphhopper.gpx.GpxConversions
USED=$(grep -E "^com\.graphhopper\.resources\.MapMatchingResource +->" "$OUT" | awk '{print $3}' | grep -v "\\$" | sort -u | grep -v "MapMatchingResource")
echo; echo "== classes MapMatchingResource itself uses: $(echo "$USED" | wc -l) (full list in raw/); the ones relevant to the CR:"
echo "$USED" | grep -E "matching\.MapMatching$|matching\.MatchResult|gpx\.|jackson\.|http\.|RouteResource|PathMerger|TranslationMap$|GraphHopper$" | sed 's/^/   /'
echo "   (note: matching.Observation is NOT listed - it only appears inside List<Observation>, a generic type that jdeps cannot see)"
show com.graphhopper.http.GraphHopperBundle
show com.graphhopper.matching.Observation
