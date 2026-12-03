# CR: Map matching should accept a JSON list of coordinates, not only a GPX file (#2773)

**Student:** Soh Chang Zheng (23004994) · **Branch:** `assignment_SohChangZheng` · **Repository:** group fork of GraphHopper, analysed at commit `0fbbee79d` (fork `master`, 2026-12-01). All line numbers refer to that commit.

All screenshots and the graph are in [`docs/impact-analysis/23004994/`](https://github.com/DYing04/graphhopper-sme-project/tree/assignment_SohChangZheng/docs/impact-analysis/23004994). The scripts that produced every screenshot are in [`scripts/`](https://github.com/DYing04/graphhopper-sme-project/tree/assignment_SohChangZheng/docs/impact-analysis/23004994/scripts) and the full tool output is in [`raw/`](https://github.com/DYing04/graphhopper-sme-project/tree/assignment_SohChangZheng/docs/impact-analysis/23004994/raw), so every number can be checked. Paths below are relative to the repository root; `.../` stands for `src/main/java/com/graphhopper/`.

---

## A1. Describe and classify the CR

**CR:** `POST /match` (map matching, "snap a GPS trace to the road") should also accept a JSON body with a plain list of coordinates, for example `{"points": [[1.5329, 42.6236], [1.5331, 42.6235], ...]}` in the same `[lon, lat]` order that `POST /route` already uses. Today the endpoint accepts only a GPX XML file and rejects JSON with **HTTP 415 Unsupported Media Type**. The query parameters (`profile`, `type`, `gps_accuracy`, ...) and the response stay the same.
**Issue:** https://github.com/graphhopper/graphhopper/issues/2773 (open, label `new feature`; also requested in the GraphHopper forum). An open upstream pull request, graphhopper/graphhopper#3273, partly implements it with other input formats. I use it only to check my estimate in B4.

Current behaviour, measured on a running server (Andorra map, `car` profile). The same 21 GPS points work as GPX and are rejected as JSON:

![Current behaviour of POST /match](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/01-current-behaviour-match-api.png?raw=true)

**Classification: perfective** (ISO/IEC 14764). Map matching works correctly today, so this is not a fault fix (corrective). No external environment changed: GPX is still supported, and no library, platform or standard forces the change, so it is not adaptive. It does not prevent future faults, so it is not preventive. It adds a new capability that users asked for (clients that already hold coordinates in memory no longer have to build a GPX XML file first), which makes it a perfective change.

## A2. Position impact analysis in the maintenance process

In **IEEE 1219** the phases are: problem/modification identification, classification and prioritisation → **analysis** → design → implementation → system test → acceptance test → delivery. Impact analysis takes place in the **analysis** phase. In ISO/IEC 14764 it is part of the *problem and modification analysis* activity.

- **Input:** the validated modification request (issue #2773 and the forum request it links), the fork's source code and git history, the existing tests (`MapMatchingResourceTest`, `MapMatchingTest`, ...) and the existing documentation (`map-matching/README.md`, `docs/web/api-doc.md`, `CHANGELOG.md`).
- **Decision it supports:** whether to accept #2773 and how to plan it. The analysis shows that the change can be **additive**: a second resource method that consumes JSON, next to the untouched GPX method. It needs no new library, no change to the routing core and no data migration, and existing GPX clients keep working. It also shows what must be decided before design: the JSON field names and coordinate order (a public API contract), what to do with the GPX-only data (`type=gpx` output needs a track name and a start time), and how input errors are reported. So the maintainers can accept it as a small-to-medium change with low regression risk (B5).

## A3. Define the impact sets

| Set | Definition (own words) | For CR #2773 |
|---|---|---|
| **SIS**: Starting Impact Set | The components I expect to change directly, found at the start, before tracing dependencies. | `MapMatchingResource` (new JSON method plus a shared core), a new request class `MatchRequest`, and `map-matching/README.md` (B1: S1–S3). |
| **CIS**: Candidate Impact Set | The SIS plus everything that may be affected through dependencies (the ripple effect). It is an estimate made before coding. | S1–S3 plus the 20 rows of the B3 table: the bundle and JSON setup, `GpxConversions`, `MapMatching`, the error mappers, the GPX output filters, the tests, the UI, the CLI and the HTTP clients. |
| **AIS**: Actual Impact Set | The components that really get changed when the CR is implemented. It is only known after the change. | Expected: `MapMatchingResource`, `MatchRequest` (new), `MapMatchingResourceTest`, `map-matching/README.md` and `CHANGELOG.md`; possibly also an error handler for bad JSON (B4, DIS). |
| **FPIS**: False Positive Impact Set | Items in the CIS that turn out not to be affected (CIS − AIS). | `CORSFilter`, the map-matching `demo.js` page, `MatchCommand`, `ExtendedJsonResponseTest` and `pom.xml` (B3 rows 10–14). |
| **DIS**: Discovered Impact Set | Items that are affected but were missing from the CIS (AIS − CIS). They are found later. | Dropwizard's `JsonProcessingExceptionMapper` (it hides the error message for bad JSON), Bean Validation annotations on the new request class, and the external API documentation (B4). |

## A4. Traceability versus dependency analysis

- **Traceability analysis** follows links between artefacts at different levels of abstraction: requirement → design → code → test. It needs documents that record those links, such as a requirements specification, design models or a traceability matrix.
- **Dependency analysis** follows links inside the software itself: which method calls which, which class reads which data, which configuration wires which component, and which files change together in the history.

**I mainly rely on dependency analysis.** GraphHopper has no requirements specification, no design models and no traceability matrix. The documentation is a README per module (`map-matching/README.md` shows one `curl` example for `/match`), user guides in `docs/` (`docs/web/api-doc.md` describes `/route` but not `/match`) and the GitHub issues. The only traceability links are informal: commit messages that mention an issue (for example `d87656ff0 mapmatching: request body must not be null`) and test fixtures named after issues (`web/src/test/resources/issue-13.gpx`, `issue-70.gpx`, `issue-127.gpx`). I use these only to support the git-history analysis. The code, the build output and the git history are the reliable sources, so dependency analysis gives the most accurate result.

---

## B1. Identify the SIS

| # | Component (file path) | What changes | How I found it |
|---|---|---|---|
| S1 | `MapMatchingResource.match(...)` in `web-bundle/.../resources/MapMatchingResource.java` (lines 85–202) | Line 86 limits the method to `@Consumes({MediaType.APPLICATION_XML, "application/gpx+xml"})`. Add a second `@POST @Consumes(MediaType.APPLICATION_JSON)` method that takes the new `MatchRequest`, turns its points into `List<Observation>`, and calls a shared private method. The shared method holds today's lines 113–201 (profile resolving, `MapMatching`, response building). The GPX-only reads (`gpx.trk` at lines 106, 109, 134, 172 and 175) stay in the GPX method. | **Tracing from the user interface:** the `curl` call from `map-matching/README.md:20` with `Content-Type: application/json` returns 415 (screenshot above). The server start-up log lists exactly one handler, `POST /match (com.graphhopper.resources.MapMatchingResource)`, and its `@Consumes` is at line 86. **Reading the issue:** #2773 names this file as the place to change. |
| S2 | New class `MatchRequest` in `web-api/.../jackson/` (next to `Gpx.java`) | Request body: `points` as `List<GHPoint>` (parsed by the existing `GHPointDeserializer`), plus optional fields such as a track `name` for `type=gpx` output. | **Keyword search** `git grep "class Gpx"` found where the GPX body model lives (`web-api/.../jackson/Gpx.java`). **Code reading** of the existing JSON endpoint `RouteResource.doPost(@NotNull GHRequest request)` (`RouteResource.java:186–189`) shows the pattern to copy: a body class in `web-api` with `List<GHPoint> points` (`GHRequest.java:40`). |
| S3 | `map-matching/README.md` (line 20) | Document the JSON request next to the GPX `curl` example. | **Keyword search** `git grep "/match"` over the docs: this is the only place that documents how to call `/match` (screenshot 04). |

## B2. Dependency analysis with tools

I used three tools (two static, one version history), checked some results against a running server, and used an AI assistant as an extra aid.

**How the screenshots were made:** each screenshot (01–06) shows the real output of one script in `scripts/`, run with bash on a Linux machine with the fork checked out on my branch and built with Maven. Yellow lines starting with `$` are the commands, cyan lines starting with `#` are my notes, and green `==` lines are headings. Lines longer than 170 characters are cut with `…`; the full output is in `raw/`.

### Tool 1: `jdeps` (static analysis, class-level dependency graph)

I compiled the project (`mvn -DskipTests install -pl web -am`, JDK 25). Then `jdeps -verbose:class` read the compiled classes of 8 modules and produced 5,268 class-to-class dependencies (`raw/jdeps-class-dependencies.txt`). I filtered them for the classes that depend on the SIS and on each level-1 class.

![jdeps output](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/02-tool1-jdeps.png?raw=true)

**What it shows:**
- Only one production class depends on `MapMatchingResource`: `GraphHopperBundle`, which registers it with Jersey. The next level is `GraphHopperApplication`, which uses `GraphHopperBundle`.
- The GPX model `Gpx` and the converter `GpxConversions` are also used by `MatchCommand` (the `match` command-line tool), and `GpxConversions` by `RouteResource` (for `/route?type=gpx`).
- `MapMatchingResource` itself uses 41 classes. 11 of them are relevant to this CR (the GPX model and the classes the new JSON path will reuse), among them `MapMatching`, `MatchResult`, `PathMerger`, `ResponsePathSerializer`, `ProfileResolver` and `RouteResource` (for `initHints()` and `removeLegacyParameters()`).
- **Gap:** `Observation`, the input type of map matching, is *not* listed as a dependency of `MapMatchingResource`. It appears only inside the generic type `List<Observation>`, which is erased in the bytecode. jdeps also sees no test classes and no non-Java files.

### Tool 2: `git grep` (callers, data types, content types and configuration)

![git grep callers](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/03-tool2-git-grep-callers.png?raw=true)

![git grep content types and configuration](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/04-tool2-git-grep-data-config.png?raw=true)

**What it shows:**
- References to `MapMatchingResource`: `GraphHopperBundle` (lines 172–186 build the `MapMatchingRouterFactory`, line 285 binds it, line 302 registers the resource) and three test classes: `MapMatchingResourceTest`, `MapMatchingResourceTurnCostsTest` and `ExtendedJsonResponseTest` (the last only calls the static `convertToTree()`).
- `GpxConversions.getEntries()` is the only code that turns GPX into `Observation` objects. It is called by the resource (line 134), by `MatchCommand` (line 120) and by 4 test classes (`TrkTest`, `MapMatchingTest`, `MapMatching2Test`, `MapMatchingAndorraTest`; 16 call sites).
- **How clients call `/match`:** the README `curl` example uses `application/gpx+xml`, and the built-in map-matching web page sends `contentType: "application/xml"` (`web-bundle/src/main/resources/com/graphhopper/maps/map-matching/js/demo.js:98, 122`). GPX output goes through `TypeGPXFilter.java:36` and `MultiExceptionGPXMessageBodyWriter.java:43`.
- **Configuration:** `CORSFilter.java:32–33` already allows the `Content-Type` header for cross-origin requests, which a browser checks before it sends a JSON POST.
- **JSON data:** `GraphHopperModule.java:34` registers `GHPointDeserializer`, and `GHPoint.fromJson(double[] xy)` (`GHPoint.java:52`) reads `[lon, lat]` as `new GHPoint(xy[1], xy[0])`.
- **GPX-only data:** the resource reads `gpx.trk` at lines 106, 109, 134, 172 and 175. Lines 172–175 take the track **name** and **start time** for `type=gpx` output, and a JSON list of coordinates has neither.

### Tool 3: `git log` co-change analysis (version history)

`scripts/s4-git-cochange.sh` follows `MapMatchingResource.java` through its renames (`matching-web` → `map-matching` → `web-bundle`) and counts the other files in each commit. Java files are counted by class name because they moved between modules.

![co-change counts](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/05-tool3-git-cochange.png?raw=true)

**What it shows:**
- 71 commits changed the file since 2018. I analysed 70; 1 commit with more than 60 files was skipped.
- The files that change with it most often are the map-matching tests (`MapMatchingTest` 25×, `MapMatching2Test` 17×, `MapMatchingResourceTest` 9×), `MatchCommand` 23×, `MapMatching` 21×, `pom.xml` 18×, `RouteResource` 13× (shared parameter handling) and the GPX model (`Gpx`/`Trk` 8× each).
- `git log -S 'Consumes'` shows that the accepted input format was set in 2018 (`69ef82b4e Dropwizardify`) and has never changed, so JSON input was never supported. The last change to the request body handling (`d87656ff0`, 2024) only added `@NotNull` to the GPX body.

### Extra check: probing the running server (dynamic)

Static tools cannot show how the framework behaves at run time, so I sent requests to the running server (`scripts/s5-runtime-checks.sh`). I use these results in B4.

![runtime checks](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/06-b4-runtime-checks.png?raw=true)

### AI assistant (extra aid, not the main tool)

I used Claude Code (an AI coding assistant) as an extra aid. **Prompts used:**
1. *"Here is my assignment, I have upload 2 github, 1 is the original graphhopper github, another one is the graphhopper under my leader fork repository, help me to do, for my branch can create assignment_SohChangZheng, I found that one of the member Dennis Heng Shu Yi has pull request his work, maybe can refer his format? and complete my assignment, please go through the github repo first"* (with the assignment brief attached).
2. *"my matric number is 23004994, can proceed"*

The assistant listed open upstream issues, proposed #2773 because it is a different area from my teammate's CR, built the project, wrote and ran the scripts in `scripts/` (jdeps, git grep, git log, curl), and drafted the CIS, the graph and the false-positive and DIS candidates. I checked every item against the code and the tool output above. Items that came from the assistant's code reading and not directly from a tool are marked **(AI)** in the CIS table.

## B3. Candidate Impact Set with ripple levels

| # | Component | Dependency type | Ripple level | How found | Action |
|---|---|---|---|---|---|
| 1 | `GraphHopperBundle`: registers the resource (line 302), binds `MapMatchingRouterFactory` (172–186, 285) and configures the shared `ObjectMapper` that will read the JSON body (229–236): `web-bundle/.../http/GraphHopperBundle.java` | configuration | 1 | jdeps, git grep | Retest |
| 2 | `GraphHopperModule` + `GHPointDeserializer` + `GHPoint.fromJson()`: turn `[lon, lat]` into `GHPoint` (`web-api/.../jackson/GraphHopperModule.java:34`, `web-api/.../util/shapes/GHPoint.java:52`) | data | 1 | git grep + code reading **(AI)** | Retest |
| 3 | `GpxConversions.getEntries()` (line 220) and `createGPX()`: `web-bundle/.../gpx/GpxConversions.java` | call, data | 1 | jdeps, git grep | Retest (`type=gpx` needs a name and a time, see B4) |
| 4 | `MapMatching.match(List<Observation>)` (line 225) + `Observation`: `map-matching/.../matching/` | call, data | 1 | jdeps, git grep, co-change 21× | Retest |
| 5 | `PathMerger` + `ResponsePathSerializer.jsonObject()`: build the unchanged response | call | 1 | jdeps, co-change 5× | Retest |
| 6 | `RouteResource.initHints()` (line 255) and `removeLegacyParameters()` (line 235), called from the resource | call | 1 | jdeps, co-change 13× | Retest |
| 7 | `IllegalArgumentExceptionMapper` (registered at `GraphHopperBundle.java:273`): turns new input errors into HTTP 400 JSON | call (exception) | 1 | code reading **(AI)** | Retest |
| 8 | `TypeGPXFilter` (line 36) + `MultiExceptionGPXMessageBodyWriter` (line 43): `type=gpx` output and GPX error output | configuration | 1 | git grep `application/gpx+xml` | Retest |
| 9 | `MapMatchingResourceTest` (add JSON tests); `MapMatchingResourceTurnCostsTest`: `web/src/test/java/com/graphhopper/application/resources/` | call (test) | 1 | git grep, co-change 9× | **Modify** / Retest |
| 10 | `CORSFilter` (`web-bundle/.../http/CORSFilter.java:31–34`): browser pre-flight for a JSON POST | configuration | 1 | git grep | Retest only (likely FP) |
| 11 | Map-matching web page `demo.js` (lines 98, 122) | data (HTTP) | 1 | git grep | Retest only (likely FP) |
| 12 | `MatchCommand` CLI (`web/.../application/cli/MatchCommand.java:108–120`) | co-change (23×) | 1 | git log, jdeps (uses `Gpx`) | Retest only (likely FP) |
| 13 | `ExtendedJsonResponseTest` (calls `convertToTree()`, line 48) | call | 1 | git grep | Retest only (likely FP) |
| 14 | `pom.xml`, `web-bundle/pom.xml` | co-change (18×) | 1 | git log | Retest only (likely FP) |
| 15 | `CHANGELOG.md` (new API feature for 12.0) | co-change (2×) | 1 | git log | **Modify** |
| 16 | `GraphHopperApplication` (`web/.../application/GraphHopperApplication.java`): starts the bundle and adds the CORS filter (line 54) | call | 2 | jdeps | Retest |
| 17 | Other JSON endpoints that share the same `ObjectMapper` and `GHPoint` parsing: `POST /route` (`RouteResource.doPost`, line 186), `POST /navigate` (`NavigateResource.doPost`, line 162) | data | 2 | git grep `GraphHopperModule` + code reading **(AI)** | Retest |
| 18 | `MapMatching` internals: `filterObservations()` (line 398), `findCandidateSnaps()` (line 435) → `LocationIndexTree.query()` (line 454), `QueryGraph.create()` | call, data | 2 | jdeps (`Observation` users) + hand trace (B4) | Retest |
| 19 | `TrkTest`, `MapMatchingTest`, `MapMatching2Test`, `MapMatchingAndorraTest` (16 calls to `getEntries()`) | call (test) | 2 | git grep, co-change | Retest |
| 20 | HTTP clients of `/match`: scripts, Mapbox-style apps, users of the map-matching page | data (HTTP) | 3 | reading the issue and the README **(AI)** | Retest (external) |

**Ripple-effect graph** (drawn with Graphviz from [`scripts/ripple-graph.dot`](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/scripts/ripple-graph.dot)). Arrows go from the changed item to the item that depends on it, and the numbers in brackets are the B3 rows.

- **Boxes:** thick red border = SIS; thin border = retest only; green border = must be modified; dashed border = likely false positive (FPIS); dotted border = discovered item (DIS, B4).
- **Lines:** solid black = call; dashed blue = data; bold orange = configuration; dotted grey = co-change; hollow arrowhead = test.

![Ripple effect graph](https://github.com/DYing04/graphhopper-sme-project/blob/assignment_SohChangZheng/docs/impact-analysis/23004994/07-ripple-effect-graph.png?raw=true)

## B4. Check the estimate

### Hand trace: SIS → level 1 → level 2 (the coordinates of the new request)

1. **SIS:** in `MapMatchingResource.match(...)` the observations are built at line 134 (`GpxConversions.getEntries(gpx.trk.get(0))`) and passed to `matching.match(measurements)` at line 135. The new JSON method builds the same `List<Observation>` from `MatchRequest.points` and enters the same shared code.
2. **Level 1:** `MapMatching.match(List<Observation> observations)` (`MapMatching.java:225`) first calls `filterObservations(observations)` (line 226). That method (lines 398–432) reads only `observation.getPoint().getLat()` and `getLon()`. Then line 231 calls `findCandidateSnaps(o.getPoint().lat, o.getPoint().lon)` for each observation.
3. **Level 2:** `findCandidateSnaps()` (line 435) widens a search box up to 50 times and calls `findCandidateSnapsInBBox()` (line 449), which calls `locationIndex.query(queryShape, ...)` on the `LocationIndexTree` (line 454). If no road is found for the first point, `MapMatching` throws `IllegalArgumentException("Sequence is broken for submitted track at initial time step.")` (line 666).

**Result:**
- Map matching uses only latitude and longitude. Time stamps and elevation from GPX are never read, so a plain `[lon, lat]` list carries everything the algorithm needs. This confirms rows 4 and 18 as **retest only**.
- The trace also shows a risk. If a client sends `[lat, lon]` (the GPX order) instead of `[lon, lat]`, the points land in the wrong place and the user only gets the vague "Sequence is broken" message. Screenshot 06 (d) shows this with the swapped Andorra trace (HTTP 400). The new endpoint therefore needs a clear error message and clear documentation of the coordinate order.

### Likely false positives (FPIS)

- **`CORSFilter` (row 10).** A browser sends a pre-flight request before a JSON POST. Screenshot 06 (a) shows the filter already answers `Access-Control-Allow-Headers: ...,Content-Type,...` for `/match`, so it needs no change.
- **`demo.js` and `MatchCommand` (rows 11, 12).** The web page sends `application/xml`, so Jersey keeps routing it to the GPX method, which does not change. `MatchCommand` reads GPX files itself with an `XmlMapper` (`MatchCommand.java:108–120`) and never calls the HTTP resource. Git co-change lists it 23 times only because it was edited together with the resource in the past.
- **`pom.xml` (row 14).** Jackson JSON support is already on the classpath (`jackson-databind`, `web-api/pom.xml:24`), and `POST /route` already consumes JSON, so a JSON-only design needs no new dependency. (The upstream PR #3273 *does* change `pom.xml`, because it also accepts WKT/WKB through a new `jts-io-common` library. This row depends on the design choice.)
- **`ExtendedJsonResponseTest` (row 13)** tests `convertToTree()`, which builds the output and does not change.

### Possibly missing items (DIS)

- **Dropwizard's `JsonProcessingExceptionMapper` (framework code, not in this repository).** `GHPointDeserializer` throws `IllegalArgumentException("point is invalid: ...")`, but Jackson wraps it, and Dropwizard's mapper answers with only `{"code":400,"message":"Unable to process JSON"}` (screenshot 06 (b), measured on `POST /route`). None of my tools can see this, because the code is in a library and is chosen at run time by exception type. If the CR should give useful error messages, a custom exception mapper or validation step is an extra item in the AIS.
- **Bean Validation on the new `MatchRequest`.** In 2024 the GPX body got `@NotNull` (commit `d87656ff0`). The JSON body needs similar annotations (for example `@NotNull @Size(min = 2)` on `points`), which Dropwizard's Hibernate Validator applies through reflection. Screenshot 06 (c) shows that today a trace with **0 points** is accepted and returns an empty path with HTTP 200, so the new rule changes behaviour. The call graph does not show this, because annotations are not calls.
- **External API documentation.** `docs/web/api-doc.md` describes `/route` but not `/match`, and it points to the hosted documentation at docs.graphhopper.com (line 8), which lives in a separate repository. The public description of `/match` must be updated there, outside this repository.

**Checking against upstream PR #3273.** This open PR partly implements #2773, with a different design (WKT, WKB, GeoJSON and polyline input). According to its GitHub file list it changes `MapMatchingResource.java`, `MapMatchingResourceTest.java`, `GHPoint.java`, `pom.xml` and `web-bundle/pom.xml`. This confirms S1 and row 9 as actual impacts and row 2 (`GHPoint`) as a real dependency (that design had to modify it). `pom.xml` changed only because of the extra formats, as noted above.

## B5. Effort, risk and tool reflection

**Size of the change:**
- **To modify: 5 components** (about 5 files, about 150 lines of production code and 80 lines of tests):
  - Production: `MapMatchingResource` (new JSON method, existing body moved into a shared private method) and the new `MatchRequest` class.
  - Tests: `MapMatchingResourceTest` (JSON success, 415 no longer returned, wrong coordinate order, empty list, `type=gpx` with JSON input).
  - Docs: `map-matching/README.md` and `CHANGELOG.md`.
  - Possibly 1–2 more from the DIS: an exception mapper or validation for clear error messages, and the external API documentation.
- **To retest: 18 components:** rows 1–8 and 16–19 inside the server (12), the 5 likely false positives in rows 10–14 (a quick check each), and the external clients in row 20. The existing map-matching tests (rows 9, 13 and 19, 7 test classes) cover the GPX path.
- **Effort:** about 1–2 person-days, including review.

**Risk: low.**
- *Why low:* the change is additive. Jersey chooses the method by `Content-Type`, so GPX clients, the web page and the CLI keep using the existing code path. No routing algorithm, stored data, configuration file or library changes, and the JSON response format stays the same. The GPX path is covered by 7 existing test classes.
- *What could raise it:*
  - Moving lines 113–201 into a shared method touches the only code path that all current clients use. A mistake there breaks GPX matching, so the full existing test suite must pass.
  - The JSON field names and the `[lon, lat]` order become a public API that is hard to change later.
  - Bad input gives poor error messages unless the DIS items are handled.

**Tool reflection:**

| Tool | Strength | Limitation |
|---|---|---|
| `jdeps` | Exact and complete for compiled Java: reads the bytecode of all 8 modules (5,268 dependencies) without an IDE and shows the real class-level links, for example that only `GraphHopperBundle` depends on the resource. | Class level only. It misses types inside generics (`List<Observation>`), test classes, annotation-driven behaviour (validation, Jersey `@Consumes` dispatch) and non-Java files (`demo.js`, README). It also over-reports usage, for example `MatchCommand` through the shared `Gpx` class. |
| `git grep` | Finds dependencies that the compiler cannot see: content types in JavaScript, the CORS header string, documentation, GPX-only fields, and every test call site. | Pure text matching. It depends on choosing the right search words, finds only what the chosen paths cover, and cannot follow behaviour inside libraries (the Dropwizard exception mapper). |
| `git log` co-change | Shows what really changed together in the past (tests, `MapMatching`, `RouteResource`), and `-S` shows when the input format was decided (2018). | History is noisy: the file moved across three modules, and past co-change (`MatchCommand`, `pom.xml`) does not mean the new change needs those files, which produced false positives. |
| Running server (`curl`) | Shows real run-time behaviour that static tools cannot see: the 415, the CORS answer, the hidden error message and the empty-trace behaviour. | Shows only the cases I chose to try, and needs a built server and map data. |
| AI assistant | Reads code across modules quickly, writes the analysis scripts and proposes false-positive and DIS candidates to check. | Can be confidently wrong. Every item had to be checked against the code or the tool output, and it cannot replace the tools. |
