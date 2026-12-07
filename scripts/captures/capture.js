// Captures JPEG de l'interface web de l'app (serveur de démo, voir run.sh),
// en format téléphone et en format ordinateur.
const { chromium } = require('playwright');
const [base, outDir] = process.argv.slice(2);
const FORMATS = {
  telephone: { viewport: { width: 390, height: 844 } },
  ordinateur: { viewport: { width: 1280, height: 800 } },
};
(async () => {
  const b = await chromium.launch();
  for (const [fmt, opt] of Object.entries(FORMATS)) {
    const ctx = await b.newContext({ ...opt, deviceScaleFactor: 2, locale: 'fr-FR' });
    const p = await ctx.newPage();
    const shot = async (name, full) => {
      await p.screenshot({ path: `${outDir}/app-web-${fmt}-${name}.jpg`, type: 'jpeg', quality: 88, fullPage: !!full });
      console.log(fmt, name);
    };
    await p.goto(base + '/');
    await shot('1-connexion');
    await p.fill('input[name=pin]', '123456');
    await Promise.all([p.waitForNavigation(), p.press('input[name=pin]', 'Enter')]);
    await p.waitForTimeout(400);
    await shot('2-galerie');
    for (const c of (await p.$$('input[type=checkbox][name=f]')).slice(0, 3)) await c.check();
    await shot('3-selection');
    await p.goto(base + '/remote');
    await p.waitForTimeout(300);
    await shot('4-telecommande', fmt === 'telephone');
    // Série en cours (boîtier simulé : ~1,5 s par image)
    await p.click('text=Lancer l\'intervallomètre');
    await p.waitForTimeout(2500);
    await p.evaluate(() => window.scrollTo(0, 0));
    await shot('5-serie-en-cours');
    const stop = await p.$('#stop');
    if (stop && await stop.isEnabled()) await stop.click();
    await p.waitForTimeout(3500);
    await ctx.close();
  }
  await b.close();
})().catch(e => { console.error(e); process.exit(1); });
