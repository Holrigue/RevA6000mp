// JPEG captures of the app's web interface (demo server, see run.sh),
// in phone and desktop formats. English is the default; LANG_UI=fr captures the French option.
const { chromium } = require('playwright');
const [base, outDir] = process.argv.slice(2);
const FR = (process.env.LANG_UI || 'en') === 'fr';
const FORMATS = {
  phone: { viewport: { width: 390, height: 844 } },
  desktop: { viewport: { width: 1280, height: 800 } },
};
(async () => {
  const b = await chromium.launch();
  for (const [fmt, opt] of Object.entries(FORMATS)) {
    const ctx = await b.newContext({ ...opt, deviceScaleFactor: 2, locale: FR ? 'fr-FR' : 'en-US' });
    const p = await ctx.newPage();
    const shot = async (name, full) => {
      await p.screenshot({ path: `${outDir}/app-web-${FR ? 'fr-' : ''}${fmt}-${name}.jpg`, type: 'jpeg', quality: 88, fullPage: !!full });
      console.log(fmt, name);
    };
    await p.goto(base + '/');
    await shot('1-login');
    await p.fill('input[name=pin]', '123456');
    await Promise.all([p.waitForNavigation(), p.press('input[name=pin]', 'Enter')]);
    await p.waitForTimeout(400);
    await shot('2-gallery');
    for (const c of (await p.$$('input[type=checkbox][name=f]')).slice(0, 3)) await c.check();
    await shot('3-selection');
    await p.goto(base + '/remote');
    await p.waitForTimeout(300);
    await shot('4-remote', fmt === 'phone');
    // Series running (simulated camera: ~1.5 s per frame)
    await p.click(FR ? 'text=Lancer l\'intervallomètre' : 'text=Start the intervalometer');
    await p.waitForTimeout(2500);
    await p.evaluate(() => window.scrollTo(0, 0));
    await shot('5-series-running');
    const stop = await p.$('#stop');
    if (stop && await stop.isEnabled()) await stop.click();
    await p.waitForTimeout(3500);
    await ctx.close();
  }
  await b.close();
})().catch(e => { console.error(e); process.exit(1); });
