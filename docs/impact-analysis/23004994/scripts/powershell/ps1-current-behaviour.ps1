# Screenshot 01: current behaviour of POST /match (server from start-server.ps1 must be running)
. "$PSScriptRoot\common.ps1"
$gpx = 'map-matching/files/andorra_for_map_matching.gpx'
$url = "$Base/match?profile=car&type=json&instructions=false"

Show-Note "1) Today: the GPS trace sent as a GPX file (21 <trkpt>) -> works"
Show-Cmd "Invoke-RestMethod -Method Post -ContentType 'application/gpx+xml' -InFile $gpx -Uri '$url'"
$r = Invoke-RestMethod -Method Post -ContentType 'application/gpx+xml' -InFile $gpx -Uri $url
Write-Host ("   HTTP 200   paths[0].distance = {0:N1} m, time = {1} ms" -f $r.paths[0].distance, $r.paths[0].time) -ForegroundColor Green
Write-Host ("   map_matching = " + ($r.map_matching | ConvertTo-Json -Compress))

Show-Note "2) The CR: the SAME 21 points sent as a JSON list of [lon, lat] -> rejected"
Show-Cmd "[xml]`$g = Get-Content $gpx; `$pts = `$g.gpx.trk.trkseg.trkpt | ForEach-Object { ,@([double]`$_.lon, [double]`$_.lat) }"
[xml]$g = Get-Content $gpx
$pts = $g.gpx.trk.trkseg.trkpt | ForEach-Object { ,@([double]$_.lon, [double]$_.lat) }
$json = @{ points = $pts } | ConvertTo-Json -Depth 5 -Compress
Set-Content -Path "$Tmp\points.json" -Value $json -Encoding Ascii
Write-Host ("   points.json = " + $json.Substring(0, 70) + '...]}')
Show-Cmd "curl.exe -s -X POST -H 'Content-Type: application/json' --data-binary '@points.json' '$url'"
curl.exe -s -w "`n   HTTP %{http_code}`n" -X POST -H "Content-Type: application/json" --data-binary "@$Tmp\points.json" $url

Show-Note "3) Why: only ONE resource method serves POST /match. It only accepts XML"
Show-Cmd "Select-String -Path graphhopper.log -Pattern 'POST +/match \('; Select-String -Path MapMatchingResource.java -Pattern '@Consumes'"
Select-String -Path graphhopper.log -Pattern 'POST +/match \(' -ErrorAction SilentlyContinue | Select-Object -First 1 | ForEach-Object { '   ' + $_.Line.Trim() }
Select-String -Path web-bundle/src/main/java/com/graphhopper/resources/MapMatchingResource.java -Pattern '@Consumes' |
    ForEach-Object { '   MapMatchingResource.java:' + $_.LineNumber + ':  ' + $_.Line.Trim() }
