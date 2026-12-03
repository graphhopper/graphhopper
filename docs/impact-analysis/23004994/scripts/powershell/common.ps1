# Shared helpers. Every script prints the command it runs (yellow) and then the real output.
$ErrorActionPreference = 'Continue'
$Root = (git rev-parse --show-toplevel).Trim()
Set-Location $Root
function Show-Cmd([string]$cmd) { Write-Host ""; Write-Host "PS> $cmd" -ForegroundColor Yellow }
function Show-Note([string]$text) { Write-Host "# $text" -ForegroundColor Cyan }
$Base = 'http://localhost:8989'
$Tmp = $env:TEMP   # temporary request files go here, not into the repository
