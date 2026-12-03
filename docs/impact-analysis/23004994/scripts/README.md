# Scripts behind the screenshots (CR #2773, student 23004994)

Run from the repository root with bash, on branch `assignment_SohChangZheng` (analysed commit `0fbbee79d`).

| Script | Screenshot | What it runs |
|---|---|---|
| `s1-current-behaviour.sh` | `01-current-behaviour-match-api.png` | `curl` POST /match with GPX vs JSON against a running server |
| `s2-jdeps.sh` | `02-tool1-jdeps.png` | `jdeps -verbose:class` on 8 compiled modules (needs `mvn -DskipTests install -pl web -am`, JDK 25) |
| `s3-git-grep.sh` | `03-…callers.png`, `04-…data-config.png` | `git grep` for callers, content types, CORS, JSON parsing, GPX-only data |
| `s4-git-cochange.sh` | `05-tool3-git-cochange.png` | `git log --follow` co-change counts (needs full history, not a shallow clone) |
| `s5-runtime-checks.sh` | `06-b4-runtime-checks.png` | `curl` checks used in B4 (CORS, JSON error message, empty trace, swapped lat/lon) |
| `render-terminal.js` | all of 01–06 | renders a `raw/*.out` file as a PNG with Playwright/Chromium |
| `make-ripple-drawio.py` | `07-ripple-effect-graph.drawio` | writes the draw.io file of the ripple-effect graph (open it at app.diagrams.net to edit) |
| `render-drawio.js` | `07-ripple-effect-graph.png` | renders the .drawio file to PNG with mxGraph, the engine draw.io uses (`npm pack mxgraph@4.2.2`) |

Server used by s1 and s5: `java -jar web/target/graphhopper-web-*.jar server <config>` with `config-example.yml`
reduced to the `car` profile, `graph.elevation.provider: noop` and `-Ddw.graphhopper.datareader.file=core/files/andorra.osm.pbf`
(the sandbox could not download SRTM elevation data). Set `GH_LOG` to the server log file for s1 step 3.
