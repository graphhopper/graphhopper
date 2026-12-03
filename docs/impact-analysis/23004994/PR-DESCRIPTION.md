# CR: Map matching should accept a JSON list of coordinates, not only a GPX file (#2773)

**Student:** Soh Chang Zheng (23004994) · **Branch:** `assignment_SohChangZheng` · **Repository:** group fork of GraphHopper, analysed at commit `0fbbee79d` (fork `master`, 1 Dec 2026). All line numbers refer to this commit.

All screenshots and the graph are in [`docs/impact-analysis/23004994/`](https://github.com/DYing04/graphhopper-sme-project/tree/assignment_SohChangZheng/docs/impact-analysis/23004994). The PowerShell scripts that made the screenshots are in [`scripts/powershell/`](https://github.com/DYing04/graphhopper-sme-project/tree/assignment_SohChangZheng/docs/impact-analysis/23004994/scripts/powershell). The full tool output is in [`raw/`](https://github.com/DYing04/graphhopper-sme-project/tree/assignment_SohChangZheng/docs/impact-analysis/23004994/raw), so every number can be checked. Paths are relative to the repository root. `.../` means `src/main/java/com/graphhopper/`.

---

## A1. Describe and classify the CR

**CR:** The map matching endpoint `POST /match` ("snap a GPS trace to the road") should also accept a JSON body with a simple list of coordinates, for example `{"points": [[1.5329, 42.6236], [1.5331, 42.6235], ...]}`. The points use the `[lon, lat]` order that `POST /route` already uses. Today the endpoint only accepts a GPX (XML) file. A JSON body is rejected with **HTTP 415 Unsupported Media Type**. The query parameters (`profile`, `type`, `gps_accuracy` ...) and the response stay the same.

**Issue:** https://github.com/graphhopper/graphhopper/issues/2773 (open, label `new feature`). Users also asked for it in the GraphHopper forum. An open upstream pull request, graphhopper/graphhopper#3273, solves part of it with other input formats. I use it only to check my estimate in B4.

Current behaviour on a running server (Andorra map, `car` profile). The same 21 GPS points work as GPX but fail as JSON:

![Current behaviour of POST /match](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/01-current-behaviour-match-api.png?raw=true)

**Classification: perfective** (ISO/IEC 14764).
- It is not **corrective**: map matching works correctly today. Nothing is broken.
- It is not **adaptive**: nothing in the environment changed. GPX still works. No new platform, library or standard forces this change.
- It is not **preventive**: it does not stop future faults.
- It is **perfective**: it adds a new feature that users asked for. Clients that already have the coordinates in memory no longer need to build a GPX file first.

## A2. Position impact analysis in the maintenance process

The **IEEE 1219** process has these phases: problem identification (classification and priority) → **analysis** → design → implementation → system test → acceptance test → delivery. Impact analysis happens in the **analysis** phase. In ISO/IEC 14764 it is part of the *problem and modification analysis* activity.

- **Input:** the accepted change request (issue #2773 and the forum request), the source code of the fork, the git history, the existing tests (`MapMatchingResourceTest`, `MapMatchingTest` ...) and the existing documents (`map-matching/README.md`, `docs/web/api-doc.md`, `CHANGELOG.md`).
- **Decision it supports:** whether to accept #2773 and how to plan it. The analysis shows that the change can be **added on the side**. A second method that reads JSON can sit next to the GPX method, which stays the same. The change needs no new library, no change to the routing core and no data migration. Existing GPX clients keep working. The analysis also shows what the team must decide before design:
  - the JSON field names and the coordinate order (these become a public API);
  - what to do with data that only GPX has (`type=gpx` output needs a track name and a start time);
  - how input errors are reported.

  With this, the maintainers can accept it as a small-to-medium change with low risk (see B5).

## A3. Define the impact sets

| Set | Definition (in my own words) | For CR #2773 |
|---|---|---|
| **SIS**: Starting Impact Set | The parts I expect to change directly. I find them at the start, before I trace any dependencies. | `MapMatchingResource` (new JSON method plus shared code), a new request class `MatchRequest` and `map-matching/README.md` (B1: S1–S3). |
| **CIS**: Candidate Impact Set | The SIS plus everything that may be affected through dependencies (the ripple effect). It is an estimate made before coding. | S1–S3 plus the 20 rows of the B3 table: the server setup and JSON setup, `GpxConversions`, `MapMatching`, the error handlers, the GPX output filters, the tests, the web page, the command-line tool and the HTTP clients. |
| **AIS**: Actual Impact Set | The parts that really change when the CR is built. We only know it after the change. | Expected: `MapMatchingResource`, `MatchRequest` (new), `MapMatchingResourceTest`, `map-matching/README.md` and `CHANGELOG.md`. Maybe also an error handler for bad JSON (B4, DIS). |
| **FPIS**: False Positive Impact Set | Items in the CIS that turn out not to be affected (CIS − AIS). | `CORSFilter`, the map-matching web page `demo.js`, `MatchCommand`, `ExtendedJsonResponseTest` and `pom.xml` (B3 rows 10–14). |
| **DIS**: Discovered Impact Set | Items that are affected but were missing from the CIS (AIS − CIS). We find them later. | Dropwizard's `JsonProcessingExceptionMapper` (it hides the error message for bad JSON), validation annotations on the new request class and the external API documentation (B4). |

## A4. Traceability versus dependency analysis

- **Traceability analysis** follows links between documents at different levels: requirement → design → code → test. It needs documents that keep these links, such as a requirements specification, design models or a traceability matrix.
- **Dependency analysis** follows links inside the software itself: which method calls which, which class reads which data, which configuration connects which part and which files change together in the history.

**I mainly use dependency analysis.** GraphHopper has no requirements specification, no design models and no traceability matrix. The documentation is:
- a README for each module (`map-matching/README.md` has one `curl` example for `/match`);
- user guides in `docs/` (`docs/web/api-doc.md` explains `/route` but not `/match`);
- the GitHub issues.

The only traceability links are informal. Some commit messages name the change (for example `d87656ff0 mapmatching: request body must not be null`). Some test files are named after issues (`web/src/test/resources/issue-13.gpx`, `issue-70.gpx`, `issue-127.gpx`). I use these only to support the git history analysis. The code, the compiled classes and the git history are the reliable sources. So dependency analysis gives the most accurate result.

---

## B1. Identify the SIS

| # | Component (file path) | What changes | How I found it |
|---|---|---|---|
| S1 | `MapMatchingResource.match(...)` in `web-bundle/.../resources/MapMatchingResource.java` (lines 85–202) | Line 86 only allows XML: `@Consumes({MediaType.APPLICATION_XML, "application/gpx+xml"})`. Add a second `@POST @Consumes(MediaType.APPLICATION_JSON)` method. It reads the new `MatchRequest`, turns the points into `List<Observation>` and calls a shared private method. The shared method holds today's lines 113–201 (profile, `MapMatching`, response). The GPX-only reads (`gpx.trk` at lines 106, 109, 134, 172 and 175) stay in the GPX method. | **Tracing from the user side:** I sent the `curl` call from `map-matching/README.md:20` with `Content-Type: application/json`. It returns 415 (screenshot above). The server start-up log shows only one handler: `POST /match (com.graphhopper.resources.MapMatchingResource)`. Its `@Consumes` is at line 86. **Reading the issue:** #2773 names this file as the place to change. |
| S2 | New class `MatchRequest` in `web-api/.../jackson/` (next to `Gpx.java`) | The request body: `points` as `List<GHPoint>` (read by the existing `GHPointDeserializer`). Maybe also an optional track `name` for `type=gpx` output. | **Keyword search:** `git grep "class Gpx"` shows where the GPX body class lives (`web-api/.../jackson/Gpx.java`). **Code reading:** the existing JSON endpoint `RouteResource.doPost(@NotNull GHRequest request)` (`RouteResource.java:186–189`) shows the pattern to follow: a body class in `web-api` with `List<GHPoint> points` (`GHRequest.java:40`). |
| S3 | `map-matching/README.md` (line 20) | Show the JSON request next to the GPX `curl` example. | **Keyword search:** `git grep "/match"` in the documents. This is the only place that shows how to call `/match` (screenshot 04). |

## B2. Dependency analysis with tools

I used three tools: two static tools (`jdeps` and `git grep`) and one version history tool (`git log`). I also checked some results on a running server. I used an AI assistant as an extra helper.

**How the screenshots were made:** each screenshot (01–06) shows the real output of one PowerShell script in `scripts/powershell/`. I ran them in Windows PowerShell on my PC. The fork was checked out on my branch and built with Maven. In the screenshots, yellow lines starting with `PS>` are the commands. Cyan lines starting with `#` are my notes. Green `==` lines are headings. To fit the window, long paths are shortened (`.../` = `src/main/java/com/graphhopper/`) and very long lines are cut with `...`. The same analysis is also available as bash scripts in `scripts/`.

### Tool 1: `jdeps` (static analysis, class dependency graph)

I compiled the project (`mvn -DskipTests install -pl web -am`, JDK 25). Then `jdeps -verbose:class` read the compiled classes of 8 modules. It found 5,268 class-to-class dependencies (`raw/jdeps-class-dependencies.txt`). I filtered them for the classes that depend on the SIS and on each level-1 class.

![jdeps output](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/02-tool1-jdeps.png?raw=true)

**What it shows:**
- Only one production class depends on `MapMatchingResource`: `GraphHopperBundle`. It registers the resource with Jersey (the web framework). The next level is `GraphHopperApplication`, which uses `GraphHopperBundle`.
- The GPX classes `Gpx` and `GpxConversions` are also used by `MatchCommand` (the `match` command-line tool). `RouteResource` also uses `GpxConversions` (for `/route?type=gpx`).
- `MapMatchingResource` itself uses 41 classes. 11 of them matter for this CR. Examples: `MapMatching`, `MatchResult`, `PathMerger`, `ResponsePathSerializer`, `ProfileResolver` and `RouteResource` (for `initHints()` and `removeLegacyParameters()`).
- **Gap:** `Observation`, the input of map matching, is *not* listed for `MapMatchingResource`. It only appears inside the generic type `List<Observation>`. Generic types are removed in the compiled code. jdeps also does not see test classes or non-Java files.

### Tool 2: `git grep` (callers, data types, content types and configuration)

![git grep callers](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/03-tool2-git-grep-callers.png?raw=true)

![git grep content types and configuration](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/04-tool2-git-grep-data-config.png?raw=true)

**What it shows:**
- **Who uses `MapMatchingResource`:** `GraphHopperBundle` (lines 172–186 build the `MapMatchingRouterFactory`, line 285 binds it, line 302 registers the resource). Three test classes also use it: `MapMatchingResourceTest`, `MapMatchingResourceTurnCostsTest` and `ExtendedJsonResponseTest`. The last one only calls the static method `convertToTree()`.
- **GPX to observations:** `GpxConversions.getEntries()` is the only code that turns GPX into `Observation` objects. It is called by the resource (line 134), by `MatchCommand` (line 120) and by 4 test classes (`TrkTest`, `MapMatchingTest`, `MapMatching2Test`, `MapMatchingAndorraTest`) at 16 places.
- **How clients call `/match`:** the README `curl` example sends `application/gpx+xml`. The built-in map-matching web page sends `contentType: "application/xml"` (`web-bundle/src/main/resources/com/graphhopper/maps/map-matching/js/demo.js:98, 122`). GPX output goes through `TypeGPXFilter.java:36` and `MultiExceptionGPXMessageBodyWriter.java:43`.
- **Configuration:** `CORSFilter.java:32–33` already allows the `Content-Type` header for requests from other websites. A browser checks this before it sends a JSON POST.
- **JSON data:** `GraphHopperModule.java:34` registers `GHPointDeserializer`. `GHPoint.fromJson(double[] xy)` (`GHPoint.java:52`) reads `[lon, lat]` as `new GHPoint(xy[1], xy[0])`.
- **Data that only GPX has:** the resource reads `gpx.trk` at lines 106, 109, 134, 172 and 175. Lines 172–175 take the track **name** and **start time** for `type=gpx` output. A JSON list of coordinates has neither.

### Tool 3: `git log` co-change analysis (version history)

`scripts/s4-git-cochange.sh` follows `MapMatchingResource.java` through its moves (`matching-web` → `map-matching` → `web-bundle`). For each commit it counts the other files that changed together with it. Java files are counted by class name because they moved between modules.

![co-change counts](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/05-tool3-git-cochange.png?raw=true)

**What it shows:**
- 71 commits changed the file since 2018. I analysed 70. I skipped 1 commit with more than 60 files.
- The files that change with it most often are:
  - the map-matching tests (`MapMatchingTest` 25×, `MapMatching2Test` 17×, `MapMatchingResourceTest` 9×);
  - `MatchCommand` 23×, `MapMatching` 21× and `pom.xml` 18×;
  - `RouteResource` 13× (shared parameter code);
  - the GPX classes (`Gpx` and `Trk` 8× each).
- `git log -S 'Consumes'` shows that the accepted input format was set in 2018 (`69ef82b4e Dropwizardify`) and never changed. So JSON input was never supported. The last change to the request body (`d87656ff0`, 2024) only added `@NotNull` to the GPX body.

### Extra check: testing the running server

Static tools cannot show how the framework behaves at run time. So I sent test requests to the running server (`scripts/s5-runtime-checks.sh`). I use these results in B4.

![runtime checks](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/06-b4-runtime-checks.png?raw=true)

### AI assistant (extra helper, not the main tool)

I used Claude Code (an AI coding assistant) as an extra helper. **Prompts used** (shortened and written in formal wording; the meaning is the same as my original messages):
1. *"Using the assignment brief and our group's fork, suggest a suitable change request that does not overlap with my team members' CRs. Then carry out the impact analysis on my branch `assignment_SohChangZheng`, following the report structure used by my group."*
2. *"My matric number is 23004994. Please continue."*
3. *"Keep the pull request as a draft for my review."* After reviewing it: *"Revise the draft: simplify the language, redraw the graph in draw.io in black and white, fix the punctuation and re-check the report against the brief and the code."*

What the assistant did:
- **Prompts 1–2:** listed open upstream issues and suggested #2773, because it is in a different area from my team's CRs. It built the project, wrote and ran the scripts in `scripts/` (jdeps, git grep, git log, curl) and drafted the CIS, the graph and the candidate false positives and DIS items.
- **Prompt 3:** revised the report as asked. It checked the report against every task in the brief and checked all 28 file and line references against the code at commit `0fbbee79d`. All of them matched; one reference (`web-api/pom.xml`) was made more exact.

My own part: I confirmed the CR with my team, reviewed the draft and asked for the corrections above.

I checked every item against the code and the tool output above. Items that came from the assistant's code reading (not directly from a tool) are marked **(AI)** in the CIS table.

## B3. Candidate Impact Set with ripple levels

| # | Component | Dependency type | Ripple level | How found | Action |
|---|---|---|---|---|---|
| 1 | `GraphHopperBundle`: registers the resource (line 302), binds `MapMatchingRouterFactory` (172–186, 285) and sets up the shared `ObjectMapper` that will read the JSON body (229–236). `web-bundle/.../http/GraphHopperBundle.java` | configuration | 1 | jdeps, git grep | Retest |
| 2 | `GraphHopperModule` + `GHPointDeserializer` + `GHPoint.fromJson()`: turn `[lon, lat]` into `GHPoint` (`web-api/.../jackson/GraphHopperModule.java:34`, `web-api/.../util/shapes/GHPoint.java:52`) | data | 1 | git grep + code reading **(AI)** | Retest |
| 3 | `GpxConversions.getEntries()` (line 220) and `createGPX()`: `web-bundle/.../gpx/GpxConversions.java` | call, data | 1 | jdeps, git grep | Retest (`type=gpx` needs a name and a time, see B4) |
| 4 | `MapMatching.match(List<Observation>)` (line 225) + `Observation`: `map-matching/.../matching/` | call, data | 1 | jdeps, git grep, co-change 21× | Retest |
| 5 | `PathMerger` + `ResponsePathSerializer.jsonObject()`: build the response (no change) | call | 1 | jdeps, co-change 5× | Retest |
| 6 | `RouteResource.initHints()` (line 255) and `removeLegacyParameters()` (line 235), called by the resource | call | 1 | jdeps, co-change 13× | Retest |
| 7 | `IllegalArgumentExceptionMapper` (registered at `GraphHopperBundle.java:273`): turns new input errors into HTTP 400 JSON | call (exception) | 1 | code reading **(AI)** | Retest |
| 8 | `TypeGPXFilter` (line 36) + `MultiExceptionGPXMessageBodyWriter` (line 43): `type=gpx` output and GPX error output | configuration | 1 | git grep `application/gpx+xml` | Retest |
| 9 | `MapMatchingResourceTest` (add JSON tests); `MapMatchingResourceTurnCostsTest`. Both in `web/src/test/java/com/graphhopper/application/resources/` | call (test) | 1 | git grep, co-change 9× | **Modify** / Retest |
| 10 | `CORSFilter` (`web-bundle/.../http/CORSFilter.java:31–34`): browser pre-flight check before a JSON POST | configuration | 1 | git grep | Retest only (likely FP) |
| 11 | Map-matching web page `demo.js` (lines 98, 122) | data (HTTP) | 1 | git grep | Retest only (likely FP) |
| 12 | `MatchCommand` command-line tool (`web/.../application/cli/MatchCommand.java:108–120`) | co-change (23×) | 1 | git log, jdeps (uses `Gpx`) | Retest only (likely FP) |
| 13 | `ExtendedJsonResponseTest` (calls `convertToTree()`, line 48) | call | 1 | git grep | Retest only (likely FP) |
| 14 | `pom.xml`, `web-bundle/pom.xml` | co-change (18×) | 1 | git log | Retest only (likely FP) |
| 15 | `CHANGELOG.md` (new API feature for version 12.0) | co-change (2×) | 1 | git log | **Modify** |
| 16 | `GraphHopperApplication` (`web/.../application/GraphHopperApplication.java`): starts the bundle and adds the CORS filter (line 54) | call | 2 | jdeps | Retest |
| 17 | Other JSON endpoints that share the same `ObjectMapper` and `GHPoint` reading: `POST /route` (`RouteResource.doPost`, line 186) and `POST /navigate` (`NavigateResource.doPost`, line 162) | data | 2 | git grep `GraphHopperModule` + code reading **(AI)** | Retest |
| 18 | `MapMatching` internals: `filterObservations()` (line 398), `findCandidateSnaps()` (line 435) → `LocationIndexTree.query()` (line 454), `QueryGraph.create()` | call, data | 2 | jdeps (users of `Observation`) + hand trace (B4) | Retest |
| 19 | `TrkTest`, `MapMatchingTest`, `MapMatching2Test`, `MapMatchingAndorraTest` (16 calls to `getEntries()`) | call (test) | 2 | git grep, co-change | Retest |
| 20 | HTTP clients of `/match`: scripts, apps and users of the map-matching web page | data (HTTP) | 3 | reading the issue and the README **(AI)** | Retest (external) |

**Ripple-effect graph.** I drew it in draw.io. The source file is [`07-ripple-effect-graph.drawio`](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/07-ripple-effect-graph.drawio) and can be opened at app.diagrams.net. Arrows go from the changed item to the item that depends on it. The numbers in brackets are the B3 rows.

- **Boxes:** very thick border = SIS; thin border = retest only; thick border with bold text = must be modified; dashed border = likely false positive (FPIS); dotted border = discovered item (DIS, B4).
- **Lines:** solid = call; dashed = data; dash-dot = configuration; dotted = co-change; hollow arrowhead = test.

![Ripple effect graph](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/07-ripple-effect-graph.png?raw=true)

## B4. Check the estimate

### Hand trace: SIS → level 1 → level 2 (the coordinates of the new request)

1. **SIS:** in `MapMatchingResource.match(...)` the observations are built at line 134 (`GpxConversions.getEntries(gpx.trk.get(0))`). They are passed to `matching.match(measurements)` at line 135. The new JSON method builds the same `List<Observation>` from `MatchRequest.points` and then runs the same shared code.
2. **Level 1:** `MapMatching.match(List<Observation> observations)` (`MapMatching.java:225`) first calls `filterObservations(observations)` (line 226). This method (lines 398–432) only reads `observation.getPoint().getLat()` and `getLon()`. Then line 231 calls `findCandidateSnaps(o.getPoint().lat, o.getPoint().lon)` for each observation.
3. **Level 2:** `findCandidateSnaps()` (line 435) makes a search box bigger, up to 50 times. Each time it calls `findCandidateSnapsInBBox()` (line 449), which calls `locationIndex.query(queryShape, ...)` on the `LocationIndexTree` (line 454). If no road is found for the first point, `MapMatching` throws `IllegalArgumentException("Sequence is broken for submitted track at initial time step.")` (line 666).

**Result:**
- Map matching only uses latitude and longitude. It never reads the time or the elevation from GPX. So a simple `[lon, lat]` list has everything the algorithm needs. This confirms rows 4 and 18 as **retest only**.
- The trace also shows a risk. A client may send `[lat, lon]` (the GPX order) instead of `[lon, lat]`. Then the points land in the wrong place and the user only gets the unclear message "Sequence is broken". Screenshot 06 (d) shows this with the Andorra trace with swapped numbers (HTTP 400). So the new endpoint needs a clear error message and clear documentation of the coordinate order.

### Likely false positives (FPIS)

- **`CORSFilter` (row 10).** A browser sends a pre-flight request before a JSON POST. Screenshot 06 (a) shows that the filter already answers `Access-Control-Allow-Headers: ...,Content-Type,...` for `/match`. So it needs no change.
- **`demo.js` and `MatchCommand` (rows 11 and 12).** The web page sends `application/xml`, so Jersey still sends it to the GPX method, which does not change. `MatchCommand` reads GPX files by itself with an `XmlMapper` (`MatchCommand.java:108–120`). It never calls the HTTP resource. git log lists it 23 times only because it was often edited together with the resource in the past.
- **`pom.xml` (row 14).** JSON support (Jackson) is already in the project (`jackson-databind`, `web-api/pom.xml` lines 24–25). `POST /route` already reads JSON. So a JSON-only design needs no new library. Note: the upstream PR #3273 *does* change `pom.xml`, because it also reads WKT/WKB with a new `jts-io-common` library. So this row depends on the design.
- **`ExtendedJsonResponseTest` (row 13)** tests `convertToTree()`, which builds the output. That method does not change.

### Possibly missing items (DIS)

- **Dropwizard's `JsonProcessingExceptionMapper` (library code, not in this repository).** `GHPointDeserializer` throws `IllegalArgumentException("point is invalid: ...")`. But Jackson wraps this error. Then Dropwizard only answers `{"code":400,"message":"Unable to process JSON"}` (screenshot 06 (b), tested on `POST /route`). None of my tools can see this, because the code is in a library and is chosen at run time by the error type. If the CR should give useful error messages, a custom error handler or a validation step is an extra item in the AIS.
- **Validation annotations on the new `MatchRequest`.** In 2024 the GPX body got `@NotNull` (commit `d87656ff0`). The JSON body needs similar annotations, for example `@NotNull @Size(min = 2)` on `points`. Dropwizard's Hibernate Validator applies them at run time through reflection. Screenshot 06 (c) shows that today a trace with **0 points** is accepted and returns an empty path with HTTP 200. So the new rule changes behaviour. The call graph does not show this, because annotations are not method calls.
- **External API documentation.** `docs/web/api-doc.md` explains `/route` but not `/match`. It points to the online documentation at docs.graphhopper.com (line 8), which lives in a separate repository. The public description of `/match` must be updated there, outside this repository.

**Check against upstream PR #3273.** This open PR solves part of #2773 with a different design (WKT, WKB, GeoJSON and polyline input). Its GitHub file list shows changes to `MapMatchingResource.java`, `MapMatchingResourceTest.java`, `GHPoint.java`, `pom.xml` and `web-bundle/pom.xml`. This confirms S1 and row 9 as real impacts. It also confirms row 2 (`GHPoint`) as a real dependency, since that design had to change it. `pom.xml` changed only because of the extra formats, as explained above.

## B5. Effort, risk and tool reflection

**Size of the change:**
- **To modify: 5 components** (about 5 files, about 150 lines of code and 80 lines of tests):
  - Code: `MapMatchingResource` (new JSON method; the existing body moves into a shared private method) and the new `MatchRequest` class.
  - Tests: `MapMatchingResourceTest` (JSON works, no more 415, wrong coordinate order, empty list, `type=gpx` with JSON input).
  - Documents: `map-matching/README.md` and `CHANGELOG.md`.
  - Maybe 1–2 more from the DIS: an error handler or validation for clear error messages plus the external API documentation.
- **To retest: 18 components:**
  - 12 inside the server (rows 1–8 and 16–19);
  - the 5 likely false positives (rows 10–14), with a quick check each;
  - the external clients (row 20).

  The existing map-matching tests (rows 9, 13 and 19: 7 test classes) cover the GPX path.
- **Effort:** about 1–2 person-days, including review.

**Risk: low.**
- *Why low:* the change only adds a new path. Jersey picks the method by `Content-Type`, so GPX clients, the web page and the command-line tool keep using the old code path. No routing algorithm, stored data, configuration file or library changes. The JSON response format stays the same. 7 existing test classes cover the GPX path.
- *What could make it higher:*
  - Moving lines 113–201 into a shared method touches the only code path that all current clients use. A mistake there breaks GPX matching, so all existing tests must pass.
  - The JSON field names and the `[lon, lat]` order become a public API that is hard to change later.
  - Bad input gives unclear error messages unless the DIS items are handled.

**Tool reflection:**

| Tool | Strength | Limitation |
|---|---|---|
| `jdeps` | Exact and complete for compiled Java. It reads the compiled code of all 8 modules (5,268 dependencies) without an IDE. It shows real class links, for example that only `GraphHopperBundle` depends on the resource. | Works at class level only. It misses types inside generics (`List<Observation>`), test classes, behaviour driven by annotations (validation, Jersey `@Consumes`) and non-Java files (`demo.js`, README). It also reports too much, for example `MatchCommand` through the shared `Gpx` class. |
| `git grep` | Finds links that the compiler cannot see: content types in JavaScript, the CORS header text, documents, GPX-only fields and every test call. | Only matches text. The result depends on choosing the right search words and paths. It cannot look inside libraries (the Dropwizard error handler). |
| `git log` co-change | Shows what really changed together in the past (tests, `MapMatching`, `RouteResource`). `-S` shows when the input format was decided (2018). | History is noisy. The file moved across three modules. Past co-change (`MatchCommand`, `pom.xml`) does not mean the new change needs those files, so it gave false positives. |
| Running server (`curl`) | Shows real run-time behaviour that static tools cannot see: the 415, the CORS answer, the hidden error message and the empty-trace result. | Only shows the cases I chose to test. It needs a built server and map data. |
| AI assistant | Reads code across modules quickly, writes the analysis scripts and suggests false positives and DIS items to check. | Can be wrong while sounding sure. Every item had to be checked against the code or the tool output. It cannot replace the tools. |
