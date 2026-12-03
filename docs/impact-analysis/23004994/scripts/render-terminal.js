// Renders a captured tool output (raw/*.out) as a terminal-style PNG.
// usage: node render-terminal.js <title> <input.out> <output.png> [fromLine] [toLine]
const { chromium } = require('playwright');
const fs = require('fs');
const [title, input, output, from, to] = process.argv.slice(2);
let lines = fs.readFileSync(input, 'utf8').replace(/\s+$/, '').split('\n');
if (from) lines = lines.slice(Number(from) - 1, to ? Number(to) : undefined);
const MAX = 170; // long lines are cut here; the full text is in raw/
lines = lines.map(l => l.length > MAX ? l.slice(0, MAX - 1) + '…' : l);
const esc = s => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
const cls = l => l.startsWith('$ ') ? 'cmd' : l.startsWith('# ') ? 'note' : l.startsWith('==') ? 'head'
  : /HTTP 4\d\d|"code":4\d\d/.test(l) ? 'bad' : /HTTP 200/.test(l) ? 'good' : /^\s+->|\(note:/.test(l) ? 'hint' : '';
const body = lines.map(l => `<div class="${cls(l)}">${esc(l) || '&nbsp;'}</div>`).join('');
const html = `<html><head><style>
body{margin:0;width:fit-content;min-width:100%;background:#1e1e1e;font:13px/1.45 "DejaVu Sans Mono",monospace;color:#d4d4d4}
.bar{background:#323233;color:#ccc;padding:6px 12px;font:12px "DejaVu Sans",sans-serif}
.bar b{color:#fff}.dot{display:inline-block;width:11px;height:11px;border-radius:50%;margin-right:6px;vertical-align:-1px}
pre{margin:0;padding:10px 14px;white-space:pre}
.cmd{color:#e5c07b}.note{color:#56b6c2}.head{color:#98c379;font-weight:bold}.bad{color:#f48771}.good{color:#89d185}.hint{color:#9da5b4;font-style:italic}
</style></head><body><div class="bar"><span class="dot" style="background:#ff5f57"></span><span class="dot" style="background:#febc2e"></span><span class="dot" style="background:#28c840"></span>
&nbsp;<b>bash</b> — graphhopper-sme-project (branch assignment_SohChangZheng) — ${esc(title)}</div><pre>${body}</pre></body></html>`;
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 800, height: 200 }, deviceScaleFactor: 2 });
  await p.setContent(html);
  const w = await p.evaluate(() => Math.max(document.querySelector('pre').scrollWidth + 40, 900));
  await p.setViewportSize({ width: Math.min(w, 2400), height: 200 });
  await p.screenshot({ path: output, fullPage: true });
  await b.close();
})();
