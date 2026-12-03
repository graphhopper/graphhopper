# Shared helpers. Every script prints the command it runs (yellow) and then the real output.
$ErrorActionPreference = 'Continue'
$Root = (git rev-parse --show-toplevel).Trim()
Set-Location $Root
function Show-Cmd([string]$cmd) { Write-Host ""; Write-Host "PS> $cmd" -ForegroundColor Yellow }
function Show-Note([string]$text) { Write-Host "# $text" -ForegroundColor Cyan }
$Base = 'http://localhost:8989'
$Tmp = $env:TEMP   # temporary request files go here, not into the repository

# Makes tool output fit the window: shortens the long Java package path and cuts lines at the window width.
# .../ = src/main/java/com/graphhopper/   and   .../test/ = src/test/java/com/graphhopper/
function Out-Short {
    process {
        $line = [string]$_
        $line = $line -replace 'src/main/java/com/graphhopper/', '.../' -replace 'src/test/java/com/graphhopper/', '.../test/' -replace '\s{2,}', '  '
        $max = [Math]::Max(80, $Host.UI.RawUI.WindowSize.Width - 1)
        if ($line.Length -gt $max) { $line = $line.Substring(0, $max - 3) + '...' }
        $line
    }
}
