// Renders an HTML slide deck (1280 x 720 sections) to PDF with Playwright,
// and reports slides whose content runs past the bottom margin.
//
//   node tools/render_slides.js docs/slides/pqc-intro-slides.html   -> .pdf next to it
//
// Needs Node.js and Playwright with Chromium (npm install playwright;
// npx playwright install chromium). The decks load their fonts from Google
// Fonts; offline, they fall back to DejaVu Sans.
const path = require('path');
const { chromium } = require('playwright');

(async () => {
  const src = process.argv[2];
  if (!src) {
    console.error('usage: node tools/render_slides.js <deck.html> [out.pdf]');
    process.exit(2);
  }
  const html = path.resolve(src);
  const out = path.resolve(process.argv[3] || html.replace(/\.html$/, '.pdf'));
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 1280, height: 720 } });
  await page.goto('file://' + html, { waitUntil: 'networkidle' });
  await page.evaluate(() => document.fonts.ready);
  const over = await page.evaluate(() => [...document.querySelectorAll('.s')].map((s, i) => {
    const r = s.getBoundingClientRect();
    let m = 0;
    for (const e of s.querySelectorAll('*')) {
      const q = e.getBoundingClientRect();
      if (q.height) m = Math.max(m, q.bottom - r.top);
    }
    return [i + 1, Math.round(m)];
  }).filter((x) => x[1] > 710));
  await page.pdf({ path: out, width: '1280px', height: '720px', printBackground: true });
  await browser.close();
  console.log('wrote ' + out + (over.length ? '; content past the margin on slides ' +
    over.map((x) => x[0]).join(', ') : ''));
})();
