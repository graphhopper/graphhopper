# Screenshot 06: B4 checks against the running server (start-server.ps1 must be running)
. "$PSScriptRoot\common.ps1"
Show-Note "a) CORS pre-flight that a browser sends before a JSON POST to /match"
Show-Cmd "curl.exe -s -i -X OPTIONS -H 'Origin: http://example.org' -H 'Access-Control-Request-Headers: Content-Type' $Base/match"
curl.exe -s -i -X OPTIONS -H "Origin: http://example.org" -H "Access-Control-Request-Method: POST" -H "Access-Control-Request-Headers: Content-Type" "$Base/match" |
    Select-String -Pattern '^HTTP|Access-Control-Allow-(Headers|Origin)' | ForEach-Object { '   ' + $_.Line } | Out-Short

Show-Note "b) How a bad JSON coordinate is reported today by the existing JSON endpoint POST /route"
Set-Content -Path "$Tmp\bad.json" -Value '{"points":[["x",42.6],[1.54,42.62]],"profile":"car"}' -Encoding Ascii
Show-Cmd "curl.exe -s -X POST -H 'Content-Type: application/json' --data-binary '@bad.json' $Base/route    # bad.json: {""points"":[[""x"",42.6],[1.54,42.62]]}"
curl.exe -s -w "   (HTTP %{http_code})`n" -X POST -H "Content-Type: application/json" --data-binary "@$Tmp\bad.json" "$Base/route"

Show-Note "c) A GPX trace with 0 points is accepted today and gives an empty path"
Show-Cmd "Invoke-RestMethod -Method Post -ContentType 'application/gpx+xml' -InFile web/src/test/resources/no_trkpt.gpx -Uri '$Base/match?profile=car'"
$r = Invoke-RestMethod -Method Post -ContentType 'application/gpx+xml' -InFile web/src/test/resources/no_trkpt.gpx -Uri "$Base/match?profile=car"
Write-Host ("   HTTP 200   paths[0].distance = {0}, points = '{1}', map_matching = {2}" -f $r.paths[0].distance, $r.paths[0].points, ($r.map_matching | ConvertTo-Json -Compress))

Show-Note "d) The same trace with lat and lon swapped (the mistake a [lon, lat] list invites)"
Show-Cmd "(Get-Content andorra_for_map_matching.gpx -Raw) -replace 'lat=""([^""]*)"" lon=""([^""]*)""','lat=""`$2"" lon=""`$1""' | Set-Content swapped.gpx"
(Get-Content map-matching/files/andorra_for_map_matching.gpx -Raw) -replace 'lat="([^"]*)" lon="([^"]*)"', 'lat="$2" lon="$1"' | Set-Content -Path "$Tmp\swapped.gpx" -Encoding Ascii
Show-Cmd "curl.exe -s -X POST -H 'Content-Type: application/gpx+xml' --data-binary '@swapped.gpx' '$Base/match?profile=car'"
curl.exe -s -w "`n   (HTTP %{http_code})`n" -X POST -H "Content-Type: application/gpx+xml" --data-binary "@$Tmp\swapped.gpx" "$Base/match?profile=car" | Out-Short
