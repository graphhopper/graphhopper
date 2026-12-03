// Renders a .drawio file (uncompressed mxGraphModel) to PNG with the mxGraph engine that draw.io is built on.
// usage: node render-drawio.js <file.drawio> <out.png> <path to mxgraph/javascript>   (mxgraph from: npm pack mxgraph@4.2.2)
const { chromium } = require('playwright');
const fs = require('fs'), path = require('path');
const [input, output, mxDir] = process.argv.slice(2);
const xml = fs.readFileSync(input, 'utf8');
const model = xml.substring(xml.indexOf('<mxGraphModel'), xml.indexOf('</mxGraphModel>') + '</mxGraphModel>'.length);
const page = `<html><head><style>body{margin:0;background:#fff;font-family:Helvetica,Arial,sans-serif}</style>
<script>mxBasePath='file://${path.resolve(mxDir)}/src';mxLoadResources=false;mxLoadStylesheet=false;</script>
<script src="file://${path.resolve(mxDir)}/mxClient.js"></script></head><body><div id="g" style="position:relative;overflow:hidden"></div>
<script>
const c = document.getElementById('g');
const graph = new mxGraph(c); graph.setHtmlLabels(true); graph.setEnabled(false);
const doc = mxUtils.parseXml(${JSON.stringify(model)});
new mxCodec(doc).decode(doc.documentElement, graph.getModel());
const b = graph.getGraphBounds();
c.style.width = (b.x + b.width + 20) + 'px'; c.style.height = (b.y + b.height + 20) + 'px';
window.done = true;
</script></body></html>`;
const tmp = path.join(path.dirname(path.resolve(output)), '.render-drawio.html');
fs.writeFileSync(tmp, page);
(async () => {
  const br = await chromium.launch({ args: ['--allow-file-access-from-files'] });
  const p = await br.newPage({ viewport: { width: 1500, height: 1200 }, deviceScaleFactor: 2 });
  p.on('pageerror', e => console.error('page error:', e.message));
  await p.goto('file://' + tmp);
  await p.waitForFunction(() => window.done === true);
  await (await p.$('#g')).screenshot({ path: output });
  await br.close();
  fs.unlinkSync(tmp);
})();
