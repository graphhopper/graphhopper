# Screenshot 02 (Tool 1): jdeps class-level dependencies. Needs the Maven build (see start-server.ps1).
. "$PSScriptRoot\common.ps1"
$mods = 'web-api','core','map-matching','web-bundle','web','navigation','reader-gtfs','client-hc' |
        ForEach-Object { "$_/target/classes" } | Where-Object { Test-Path $_ }
$out = 'docs/impact-analysis/23004994/raw/jdeps-class-dependencies.txt'
Show-Cmd "jdeps -verbose:class -filter:none -e 'com\.graphhopper\..*' <$($mods.Count) modules>/target/classes"
jdeps -verbose:class -filter:none -e 'com\.graphhopper\..*' $mods | Select-String -SimpleMatch '->' |
    ForEach-Object { ($_.Line.Trim() -replace '\s+', ' ') } | Sort-Object -Unique | Set-Content $out
$edges = Get-Content $out
Write-Host "   $($edges.Count) class -> class dependencies (saved in raw/jdeps-class-dependencies.txt)"

function Who([string]$target) {
    Write-Host ""; Write-Host "== classes that depend on $target" -ForegroundColor Green
    $edges | Where-Object { ($_ -split ' ')[2] -eq $target } | ForEach-Object { ($_ -split ' ')[0] } |
        Where-Object { $_ -ne $target -and $_ -notlike '*$*' } | Sort-Object -Unique | ForEach-Object { "   $_" }
}
Who 'com.graphhopper.resources.MapMatchingResource'
Who 'com.graphhopper.jackson.Gpx'
Who 'com.graphhopper.gpx.GpxConversions'

$used = $edges | Where-Object { ($_ -split ' ')[0] -eq 'com.graphhopper.resources.MapMatchingResource' } |
        ForEach-Object { ($_ -split ' ')[2] } | Where-Object { $_ -notlike '*$*' -and $_ -ne 'com.graphhopper.resources.MapMatchingResource' } | Sort-Object -Unique
Write-Host ""; Write-Host "== classes MapMatchingResource itself uses: $($used.Count) (full list in raw/); the ones relevant to the CR:" -ForegroundColor Green
$used | Where-Object { $_ -match 'matching\.MapMatching$|matching\.MatchResult|gpx\.|jackson\.|http\.|RouteResource|PathMerger|TranslationMap$|GraphHopper$' } | ForEach-Object { "   $_" }
Write-Host "   (note: matching.Observation is NOT listed - it only appears inside List<Observation>, a generic type jdeps cannot see)" -ForegroundColor DarkGray
Who 'com.graphhopper.http.GraphHopperBundle'
Who 'com.graphhopper.matching.Observation'
