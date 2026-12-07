// Renders the HTML mockups (scripts/captures/mockups) to JPEG in docs/assets/captures.
const { chromium } = require('playwright');
const path = require('path');
const [outDir] = process.argv.slice(2);
const items = [['fw-gates', 1240], ['fw-colors', 1160], ['fw-roadmap', 1240], ['app-menu', 1400]];
(async () => {
  const b = await chromium.launch();
  for (const [name, w] of items) {
    const p = await b.newPage({ viewport: { width: w, height: 400 }, deviceScaleFactor: 2 });
    await p.goto('file://' + path.join(__dirname, 'mockups', name + '.html'));
    await p.screenshot({ path: `${outDir}/mockup-${name}.jpg`, type: 'jpeg', quality: 90, fullPage: true });
    console.log(name);
  }
  await b.close();
})().catch(e => { console.error(e); process.exit(1); });
