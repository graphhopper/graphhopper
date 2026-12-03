# Screenshots 03 and 04 (Tool 2): git grep.  Run ".\ps3-git-grep.ps1 1" for screenshot 03 and ".\ps3-git-grep.ps1 2" for 04.
param([int]$Part = 1)
. "$PSScriptRoot\common.ps1"
if ($Part -eq 1) {
    Show-Cmd 'git grep -n "MapMatchingResource" -- "*.java"        # who references the resource class'
    git grep -n "MapMatchingResource" -- "*.java" | Where-Object { $_ -notlike 'web-bundle/src/main/java/com/graphhopper/resources/MapMatchingResource.java*' }
    Show-Cmd 'git grep -n -e "GpxConversions.getEntries(" -e "import com.graphhopper.jackson.Gpx;" -- "*.java"   # GPX -> Observation'
    git grep -n -e "GpxConversions.getEntries(" -e "import com.graphhopper.jackson.Gpx;" -- "*.java"
} else {
    Show-Cmd 'git grep -n -e "application/gpx+xml" -e "contentType:" -e "Content-Type" -e "/match?" -- <main code, web page, docs>'
    git grep -n -e "application/gpx+xml" -e "contentType:" -e "Content-Type" -e "/match?" -e 'basePath = .match.' -- `
        web-bundle/src/main web/src/main map-matching/README.md docs client-hc/src/main ':!*bundle.*.js'
    Show-Cmd 'git grep -n -A1 "Access-Control-Allow-Headers" -- web-bundle/src/main   # CORS for browser JSON POSTs'
    git grep -n -A1 "Access-Control-Allow-Headers" -- web-bundle/src/main
    Show-Cmd 'git grep -n -e "addDeserializer(GHPoint" -e "static GHPoint fromJson" -- web-api/src/main   # JSON [lon,lat] -> GHPoint'
    git grep -n -e "addDeserializer(GHPoint" -e "static GHPoint fromJson" -- web-api/src/main
    Show-Cmd 'git grep -n "gpx.trk" -- web-bundle/src/main/java/com/graphhopper/resources/MapMatchingResource.java   # GPX-only data'
    git grep -n "gpx.trk" -- web-bundle/src/main/java/com/graphhopper/resources/MapMatchingResource.java
}
