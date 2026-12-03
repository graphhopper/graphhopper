# Screenshot 05 (Tool 3): git log co-change analysis. Needs the full history (a normal "git clone", not --depth).
. "$PSScriptRoot\common.ps1"
$F = 'web-bundle/src/main/java/com/graphhopper/resources/MapMatchingResource.java'
Show-Cmd "git log --follow --format=%H -- $F"
$commits = @(git log --follow --format=%H -- $F)
$files = @(); $skipped = 0
foreach ($c in $commits) {
    $n = @(git show --name-only --format= $c | Where-Object { $_ })
    if ($n.Count -gt 60) { $skipped++ } else { $files += $n }
}
Write-Host "   $($commits.Count) commits, $($commits.Count - $skipped) analysed, $skipped skipped (more than 60 files)"
Write-Host ""
Write-Host "Top files changed together with MapMatchingResource.java (Java files by class name, because the code moved between modules):" -ForegroundColor Green
$files | ForEach-Object {
    if ($_ -like '*.java') { $name = ($_ -split '/')[-1]; if ($_ -like '*/src/test/*') { "$name  (test)" } else { $name } } else { $_ }
} | Where-Object { $_ -ne 'MapMatchingResource.java' } | Group-Object | Sort-Object Count -Descending |
    Select-Object -First 20 | ForEach-Object { '   {0,3}  {1}' -f $_.Count, $_.Name }

Show-Cmd "git show --stat d87656ff0      # the last change to the request body of /match"
git -c color.ui=never show --stat --format='%h %ad %s' --date=short d87656ff0 | Out-Short
Show-Cmd "git log --follow -S Consumes --format='%h %ad %s' --date=short -- $F   # when was the accepted input format set?"
git -c color.ui=never log --follow -S Consumes --format='%h %ad %s' --date=short -- $F | Out-Short
