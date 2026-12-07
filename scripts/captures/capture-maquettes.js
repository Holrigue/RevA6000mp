// Rend les maquettes HTML (scripts/captures/maquettes) en JPEG dans docs/assets/captures.
const { chromium } = require('playwright');
const path = require('path');
const [outDir] = process.argv.slice(2);
const items = [['fw-paliers', 1240], ['fw-couleurs', 1040], ['app-menu', 1400]];
(async () => {
  const b = await chromium.launch();
  for (const [name, w] of items) {
    const p = await b.newPage({ viewport: { width: w, height: 400 }, deviceScaleFactor: 2 });
    await p.goto('file://' + path.join(__dirname, 'maquettes', name + '.html'));
    await p.screenshot({ path: `${outDir}/maquette-${name}.jpg`, type: 'jpeg', quality: 90, fullPage: true });
    console.log(name);
  }
  await b.close();
})().catch(e => { console.error(e); process.exit(1); });
