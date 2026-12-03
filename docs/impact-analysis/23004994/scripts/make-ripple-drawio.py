#!/usr/bin/env python3
"""Writes 07-ripple-effect-graph.drawio (open it in https://app.diagrams.net or draw.io desktop).
Black and white only: the meaning is shown by border and line styles (see the legend in the drawing)."""
import html, os, sys

OUT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), '..', '07-ripple-effect-graph.drawio')
cells = []
nid = [1]

def new_id():
    nid[0] += 1
    return f"c{nid[0]}"

BASE = "rounded=1;whiteSpace=wrap;html=1;fillColor=#FFFFFF;strokeColor=#000000;fontColor=#000000;fontSize=12;arcSize=12;"
KIND = {
    'sis':    "strokeWidth=3;",
    'retest': "strokeWidth=1;",
    'modify': "strokeWidth=2;",
    'fp':     "strokeWidth=1;dashed=1;dashPattern=6 4;",
    'dis':    "strokeWidth=1.5;dashed=1;dashPattern=1 3;",
}
EDGE_BASE = "html=1;rounded=0;strokeColor=#000000;fontColor=#000000;endArrow=block;endFill=1;endSize=7;"
ETYPE = {
    'call':   "strokeWidth=1.2;",
    'data':   "strokeWidth=1.2;dashed=1;dashPattern=6 4;",
    'config': "strokeWidth=1.2;dashed=1;dashPattern=10 3 2 3;",
    'cochg':  "strokeWidth=1.2;dashed=1;dashPattern=1 3;",
    'test':   "strokeWidth=1.2;endFill=0;",
}

def box(label, x, y, w, h, kind='retest', extra=""):
    i = new_id()
    cells.append(f'<mxCell id="{i}" value="{html.escape(label)}" style="{BASE}{KIND[kind]}{extra}" vertex="1" parent="1">'
                 f'<mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')
    return i

def frame(label, x, y, w, h, dashed=False):
    i = new_id()
    st = ("rounded=1;arcSize=3;whiteSpace=wrap;html=1;fillColor=#FFFFFF;strokeColor=#000000;fontColor=#000000;"
          "verticalAlign=top;align=center;fontStyle=1;fontSize=14;strokeWidth=1;" + ("dashed=1;dashPattern=1 3;" if dashed else ""))
    cells.append(f'<mxCell id="{i}" value="{html.escape(label)}" style="{st}" vertex="1" parent="1">'
                 f'<mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')
    return i

def text(label, x, y, w, h, size=12, style=""):
    i = new_id()
    st = f"text;html=1;whiteSpace=wrap;fillColor=none;strokeColor=none;fontColor=#000000;fontSize={size};align=left;verticalAlign=middle;{style}"
    cells.append(f'<mxCell id="{i}" value="{html.escape(label)}" style="{st}" vertex="1" parent="1">'
                 f'<mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')
    return i

def edge(src, dst, etype, points=(), exit_=None, entry=None):
    i = new_id()
    st = EDGE_BASE + ETYPE[etype] + "edgeStyle=orthogonalEdgeStyle;"
    if exit_:
        st += f"exitX={exit_[0]};exitY={exit_[1]};exitDx=0;exitDy=0;"
    if entry:
        st += f"entryX={entry[0]};entryY={entry[1]};entryDx=0;entryDy=0;"
    pts = "".join(f'<mxPoint x="{px}" y="{py}"/>' for px, py in points)
    pts = f'<Array as="points">{pts}</Array>' if points else ""
    cells.append(f'<mxCell id="{i}" style="{st}" edge="1" parent="1" source="{src}" target="{dst}">'
                 f'<mxGeometry relative="1" as="geometry">{pts}</mxGeometry></mxCell>')

def sample_edge(x1, y, x2, etype):
    i = new_id()
    cells.append(f'<mxCell id="{i}" style="{EDGE_BASE}{ETYPE[etype]}" edge="1" parent="1">'
                 f'<mxGeometry relative="1" as="geometry"><mxPoint x="{x1}" y="{y}" as="sourcePoint"/>'
                 f'<mxPoint x="{x2}" y="{y}" as="targetPoint"/></mxGeometry></mxCell>')

# ---------- title ----------
text("<b>Ripple effect of CR #2773: POST /match accepts a JSON list of coordinates</b>", 20, 10, 1380, 30, 20, "align=center;")
text("Arrow = from the changed item to the item that depends on it. [n] = row number in the B3 CIS table.",
     20, 40, 1380, 22, 13, "align=center;")

# ---------- columns ----------
frame("SIS (changed directly)", 20, 80, 300, 470)
frame("Ripple level 1", 400, 80, 330, 940)
frame("Ripple level 2", 790, 80, 330, 340)
frame("Ripple level 3", 1180, 80, 220, 230)
frame("DIS (found in B4, not by the tools)", 20, 600, 300, 300, dashed=True)

S2 = box("<b>S2  new MatchRequest class</b><br>points: [lon, lat] list<br><font style='font-size:10px'>web-api/.../jackson/ (new file)</font>", 40, 120, 260, 66, 'sis')
S1 = box("<b>S1  MapMatchingResource</b><br>new method for JSON input,<br>GPX method unchanged<br><font style='font-size:10px'>web-bundle/.../resources/</font>", 40, 290, 260, 80, 'sis')
S3 = box("<b>S3  map-matching/README.md</b><br>how to call /match", 40, 460, 260, 50, 'sis')

W, H, X1 = 290, 46, 420
rows = [  # (key, label, kind, y)
    ('MODULE', "[2] GraphHopperModule +<br>GHPointDeserializer  (data)", 'retest'),
    ('BUNDLE', "[1] GraphHopperBundle<br>registers the resource  (config)", 'retest'),
    ('GPXC',   "[3] GpxConversions.getEntries() /<br>createGPX()  (call, data)", 'retest'),
    ('MM',     "[4] MapMatching.match() +<br>Observation  (call, data)", 'retest'),
    ('OUT',    "[5] PathMerger +<br>ResponsePathSerializer  (call)", 'retest'),
    ('RRH',    "[6] RouteResource.initHints() /<br>removeLegacyParameters()  (call)", 'retest'),
    ('IAEM',   "[7] IllegalArgumentExceptionMapper<br>(call, exception)", 'retest'),
    ('GPXOUT', "[8] TypeGPXFilter +<br>MultiExceptionGPXMessageBodyWriter  (config)", 'retest'),
    ('TESTS1', "<b>[9] MapMatchingResourceTest  (MODIFY)</b><br>+ MapMatchingResourceTurnCostsTest", 'modify'),
    ('LOG',    "<b>[15] CHANGELOG.md  (MODIFY)</b><br>(co-change)", 'modify'),
    ('CORS',   "[10] CORSFilter  (config)", 'fp'),
    ('UI',     "[11] map-matching page demo.js<br>(data, HTTP)", 'fp'),
    ('CLI',    "[12] MatchCommand CLI  (co-change)", 'fp'),
    ('EXT',    "[13] ExtendedJsonResponseTest  (call)", 'fp'),
    ('POM',    "[14] pom.xml, web-bundle/pom.xml<br>(co-change)", 'fp'),
]
L1 = {}
for n, (key, label, kind) in enumerate(rows):
    L1[key] = box(label, X1, 120 + n * 58, W, H, kind)

X2 = 810
ROUTE = box("[17] POST /route, POST /navigate<br>(share the ObjectMapper)  (data)", X2, 120, W, H)
APP = box("[16] GraphHopperApplication<br>starts the server  (call)", X2, 178, W, H)
TESTS2 = box("[19] TrkTest, MapMatchingTest,<br>MapMatching2Test, MapMatchingAndorraTest", X2, 236, W, H)
HMM = box("[18] MapMatching internals:<br>filterObservations(), findCandidateSnaps()<br>-&gt; LocationIndexTree.query()", X2, 300, W, 62)
CLIENTS = box("[20] HTTP clients of /match<br>(scripts, apps, web page users)  (data)", 1195, 168, 190, 66)

DW = box("Dropwizard JsonProcessingExceptionMapper<br>(hides the error message)", 40, 640, 260, 56, 'dis')
BV = box("Bean Validation on MatchRequest<br>(@NotNull, @Size)", 40, 725, 260, 50, 'dis')
DOC = box("External API docs<br>(docs.graphhopper.com)", 40, 805, 260, 50, 'dis')

# ---------- edges: SIS -> level 1 ----------
edge(S2, L1['MODULE'], 'data')
s1_types = {'BUNDLE': 'config', 'GPXC': 'call', 'MM': 'call', 'OUT': 'call', 'RRH': 'call', 'IAEM': 'call',
            'GPXOUT': 'config', 'TESTS1': 'test', 'LOG': 'cochg', 'CORS': 'config', 'UI': 'data', 'CLI': 'cochg',
            'EXT': 'call', 'POM': 'cochg'}
for key, t in s1_types.items():
    edge(S1, L1[key], t, exit_=(1, 0.5), entry=(0, 0.5))
# ---------- level 1 -> level 2 -> level 3 ----------
edge(L1['MODULE'], ROUTE, 'data')
edge(L1['BUNDLE'], APP, 'call')
edge(L1['GPXC'], TESTS2, 'test')
edge(L1['MM'], HMM, 'call', exit_=(1, 0.5), entry=(0, 0.3))
edge(L1['MM'], TESTS2, 'test', exit_=(1, 0.25), entry=(0, 0.75))
edge(APP, CLIENTS, 'data', entry=(0, 0.5))
edge(S3, CLIENTS, 'data', exit_=(1, 0.5), entry=(0.5, 1), points=[(335, 485), (335, 1045), (1290, 1045)])
# ---------- SIS -> DIS ----------
edge(S2, DW, 'data', exit_=(0, 0.3), entry=(0, 0.5), points=[(28, 140), (28, 668)])
edge(S2, BV, 'config', exit_=(0, 0.7), entry=(0, 0.5), points=[(32, 166), (32, 750)])
edge(S3, DOC, 'cochg', exit_=(0, 0.5), entry=(0, 0.5), points=[(36, 485), (36, 830)])

# ---------- legend ----------
frame("Legend", 790, 460, 360, 560)
lx = 810
legend_boxes = [('sis', "SIS item (changed directly)"), ('retest', "CIS item: retest only"),
                ('modify', "<b>CIS item: MODIFY</b>"), ('fp', "likely false positive (FPIS)"), ('dis', "discovered item (DIS)")]
for n, (kind, label) in enumerate(legend_boxes):
    box("", lx, 495 + n * 50, 70, 32, kind)
    text(label, lx + 90, 495 + n * 50, 240, 32, 12)
legend_lines = [('call', "call"), ('data', "data"), ('config', "configuration"), ('cochg', "co-change (git history)"),
                ('test', "test (hollow arrowhead)")]
for n, (t, label) in enumerate(legend_lines):
    sample_edge(lx, 761 + n * 50, lx + 70, t)
    text(label, lx + 90, 745 + n * 50, 240, 32, 12)

xml = ('<mxfile host="drawio" type="device"><diagram id="ripple" name="Ripple effect CR 2773">'
       '<mxGraphModel dx="1400" dy="1060" grid="0" gridSize="10" guides="1" tooltips="1" connect="1" arrows="1" '
       'fold="1" page="0" pageScale="1" pageWidth="1420" pageHeight="1080" background="#FFFFFF" math="0" shadow="0">'
       '<root><mxCell id="0"/><mxCell id="1" parent="0"/>' + "".join(cells) + '</root></mxGraphModel></diagram></mxfile>')
open(OUT, 'w').write(xml)
print("wrote", OUT)
