# PowerShell scripts for the screenshots (Windows PC)

Each script prints the command (yellow `PS> ...`) and then the real output. Take one screenshot of the PowerShell window per script
and save it over the PNG with the same name in `docs/impact-analysis/23004994/`, so the links in the report keep working.

| Script | Save screenshot as | Needs the server? |
|---|---|---|
| `ps1-current-behaviour.ps1` | `01-current-behaviour-match-api.png` | yes |
| `ps2-jdeps.ps1` | `02-tool1-jdeps.png` | no (needs the Maven build) |
| `ps3-git-grep.ps1 1` | `03-tool2-git-grep-callers.png` | no |
| `ps3-git-grep.ps1 2` | `04-tool2-git-grep-data-config.png` | no |
| `ps4-git-cochange.ps1` | `05-tool3-git-cochange.png` | no |
| `ps5-runtime-checks.ps1` | `06-b4-runtime-checks.png` | yes |

Needs: Git for Windows, JDK 25 (`java -version` shows 25) and Maven 3.9 on the PATH. `curl.exe` is built into Windows 10/11.
`start-server.ps1` uses `config-andorra-car.yml` (car profile only, no elevation download).
