# Screenshots 03 and 04 (Tool 2): git grep.  Run ".\ps3-git-grep.ps1 1" for screenshot 03 and ".\ps3-git-grep.ps1 2" for 04.
param([int]$Part = 1)
. "$PSScriptRoot\common.ps1"
Show-Note "Long paths are shortened: .../ = src/main/java/com/graphhopper/ (full output: run the same git grep yourself)"
if ($Part -eq 1) {
    Show-Cmd 'git grep -n "MapMatchingResource" -- "*.java"        # who references the resource class'
    git -c color.ui=never grep -n "MapMatchingResource" -- "*.java" | Where-Object { $_ -notlike 'web-bundle/src/main/java/com/graphhopper/resources/MapMatchingResource.java*' } | Out-Short
    Show-Cmd 'git grep -n -e "GpxConversions.getEntries(" -e "import com.graphhopper.jackson.Gpx;" -- "*.java"   # GPX -> Observation'
    git -c color.ui=never grep -n -e "GpxConversions.getEntries(" -e "import com.graphhopper.jackson.Gpx;" -- "*.java" | Out-Short
} else {
    Show-Cmd 'git grep -n -e "application/gpx+xml" -e "contentType:" -e "Content-Type" -e "/match?" -- <main code, web page, docs>'
    git -c color.ui=never grep -n -e "application/gpx+xml" -e "contentType:" -e "Content-Type" -e "/match?" -e 'basePath = .match.' -- `
        web-bundle/src/main web/src/main map-matching/README.md docs client-hc/src/main ':!*bundle.*.js' ':!docs/impact-analysis' | Out-Short
    Show-Cmd 'git grep -n -A1 "Access-Control-Allow-Headers" -- web-bundle/src/main   # CORS for browser JSON POSTs'
    git -c color.ui=never grep -n -A1 "Access-Control-Allow-Headers" -- web-bundle/src/main | Out-Short
    Show-Cmd 'git grep -n -e "addDeserializer(GHPoint" -e "static GHPoint fromJson" -- web-api/src/main   # JSON [lon,lat] -> GHPoint'
    git -c color.ui=never grep -n -e "addDeserializer(GHPoint" -e "static GHPoint fromJson" -- web-api/src/main | Out-Short
    Show-Cmd 'git grep -n "gpx.trk" -- web-bundle/src/main/java/com/graphhopper/resources/MapMatchingResource.java   # GPX-only data'
    git -c color.ui=never grep -n "gpx.trk" -- web-bundle/src/main/java/com/graphhopper/resources/MapMatchingResource.java | Out-Short
}
