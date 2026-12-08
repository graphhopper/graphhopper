#!/usr/bin/env bash
# Reproduces the tool output used in the impact analysis of CR #3397.
# Run from the repository root, one section at a time, and screenshot each one:
#   bash docs/impact-analysis/23005010/tools/evidence.sh b1-grep
# Sections: a1-before  b1-grep  b2-jdeps-ep  b2-jdeps-config  b2-cochange  b2-git-show  b4-grep-fp
# Needs compiled classes (mvn -q -DskipTests package) for the jdeps sections,
# and a running server on port 8999 for a1-before (see server-config.yml).
set -u
export GIT_PAGER=cat PAGER=cat   # print git output straight to the terminal (no "less" pager)
HERE="$(cd "$(dirname "$0")" && pwd)"
CLASSES="core/target/classes web-api/target/classes web-bundle/target/classes web/target/classes map-matching/target/classes reader-gtfs/target/classes tools/target/classes"

run() { printf '\n\033[1m$ %s\033[0m\n' "$*"; eval "$@"; }

case "${1:-}" in
  a1-before)
    run 'curl -s "http://localhost:8999/route?point=52.5200,13.4050&point=52.5163,13.3777&profile=car" | python3 -c "import sys,json; print(json.dumps(json.load(sys.stdin)[\"info\"], indent=2))"'
    run 'curl -s "http://localhost:8999/isochrone?point=52.52,13.405&profile=car&time_limit=60" | python3 -c "import sys,json; print(json.dumps(json.load(sys.stdin)[\"info\"], indent=2))"'
    ;;
  b1-grep)
    run 'git grep -n "copyrights" -- "*.java" ":!*/test/*"'
    run 'git grep -n "getCopyrights()" -- "*.java" ":!*/test/*"'
    run 'git grep -n -i "attribution" -- core/src/main/java/com/graphhopper/reader/dem docs/core/elevation.md'
    ;;
  b2-jdeps-ep)
    run "jdeps -verbose:class -filter:none --ignore-missing-deps $CLASSES 2>/dev/null | grep -E -- '-> com.graphhopper.reader.dem.ElevationProvider( |\$)'"
    ;;
  b2-jdeps-config)
    run "jdeps -verbose:class -filter:none --ignore-missing-deps $CLASSES 2>/dev/null | grep -E -- '-> com.graphhopper.GraphHopperConfig( |\$)' | awk '{print \$1}' | grep -v '\\\$' | sort -u | nl"
    run "jdeps -verbose:class -filter:none --ignore-missing-deps $CLASSES 2>/dev/null | grep -E -- '-> com.graphhopper.jackson.ResponsePathSerializer\\\$Info( |\$)'"
    ;;
  b2-cochange)
    run "python3 '$HERE/cochange.py' core/src/main/java/com/graphhopper/reader/dem/ElevationProvider.java core/src/main/java/com/graphhopper/reader/dem/SonnyProvider.java core/src/main/java/com/graphhopper/GraphHopperConfig.java"
    ;;
  b2-git-show)
    run 'git log -S"copyrights" --format="%h %ad %s" --date=short -- "*.java" | head -8'
    run 'git show --stat --format="%h %ad %an%n%s" --date=short 710b821a7'
    run 'git show --stat --format="%h %ad %an%n%s" --date=short 25903cd0c | head -20'
    ;;
  b4-grep-fp)
    run 'git grep -n "setCopyrights(" -- "*.java"'
    run 'git grep -n "copyrights" -- "web/src/main/java/com/graphhopper/application/GraphHopperServerConfiguration.java" "web-bundle/src/main/java/com/graphhopper/resources/InfoResource.java" || echo "(no matches)"'
    run 'git grep -n "graphhopper-maps-bundle" -- web-bundle/pom.xml'
    ;;
  *)
    sed -n '2,8p' "$0"; exit 1 ;;
esac
