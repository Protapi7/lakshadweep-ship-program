// Server-side version of the browser extension: reads the IRCTC alerts page in a headless browser,
// applies cancellations / revised schedules / ticket-release times and new schedule PDFs to docs/data/schedule.json.
const fs = require('fs'), path = require('path');
const { chromium } = require('playwright');
global.ShipParser = require('../docs/parser.js');
const Alerts = require('../docs/alerts.js');
const pdfjs = require('pdfjs-dist/legacy/build/pdf.js');
const FILE = path.join(__dirname, '..', 'docs', 'data', 'schedule.json');
const PDF_DIR = path.join(__dirname, '..', 'docs', 'data', 'pdfs');
const URLS = (process.env.IRCTC_URLS || 'https://lakshadweep.irctc.co.in/alert-announcements').split(',');
const MON = 'jan feb mar apr may jun jul aug sep oct nov dec'.split(' ');

async function readPdf(buf) {
  const schedule = await ShipParser.parsePdf(pdfjs, new Uint8Array(buf));
  const doc = await pdfjs.getDocument({ data: new Uint8Array(buf) }).promise;
  const head = (await (await doc.getPage(1)).getTextContent()).items.map(i => i.str).join(' ');
  const m = head.match(/Dated\s*(\d{1,2})\s*(?:st|nd|rd|th)?\s*([A-Za-z]{3,})\s*(\d{4})/i);
  const k = m ? MON.indexOf(m[2].slice(0, 3).toLowerCase()) : -1;
  return { schedule, docDate: m && k >= 0 ? `${m[3]}-${String(k + 1).padStart(2, '0')}-${m[1].padStart(2, '0')}` : '' };
}

(async () => {
  const d = JSON.parse(fs.readFileSync(FILE, 'utf8'));
  const orig = JSON.stringify(d);
  const browser = await chromium.launch();
  const ctx = await browser.newContext({
    locale: 'en-IN', timezoneId: 'Asia/Kolkata',
    userAgent: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36',
  });
  const page = await ctx.newPage();
  let text = '';
  const pdfs = new Set();
  for (const url of URLS) {
    try {
      await page.goto(url, { waitUntil: 'networkidle', timeout: 60000 });
      await page.waitForFunction(() => document.body.innerText.includes('Updated On') || document.body.innerText.length > 2000, null, { timeout: 30000 }).catch(() => {});
      text += '\n' + await page.evaluate(() => document.body.innerText);
      (await page.$$eval('a[href]', as => as.map(a => a.href))).filter(h => /\.pdf(\?|#|$)/i.test(h)).forEach(h => pdfs.add(h));
    } catch (e) { console.log('Could not load', url, e.message); }
  }
  const cards = Alerts.parseCards(text);
  console.log(`Alert cards: ${cards.length}, PDF links: ${pdfs.size}`);
  if (!cards.length && !pdfs.size) {
    console.log('Page text sample:\n' + text.slice(0, 600));
    await browser.close();
    console.log('::error::Nothing readable on the IRCTC page (site may block GitHub servers, or its layout changed).');
    process.exit(1);
  }
  // new schedule PDFs (first run only records the ones already listed)
  const list = [...pdfs], first = d._seenPdfs === undefined, seenP = new Set(d._seenPdfs || []);
  const fresh = first ? [] : list.filter(u => !seenP.has(u)), parsed = [];
  for (const u of fresh) {
    try {
      const r = await ctx.request.get(u);
      if (!r.ok()) throw new Error('HTTP ' + r.status());
      const buf = await r.body(), res = await readPdf(buf);
      const n = Object.values(res.schedule.ships).reduce((a, s) => a + Object.keys(s.days).length, 0);
      if (n > 0) parsed.push({ u, buf, ...res }); else console.log('Not a readable schedule, skipped:', u);
    } catch (e) { console.log('PDF failed', u, e.message); }
  }
  await browser.close();
  parsed.sort((a, b) => (a.docDate || '').localeCompare(b.docDate || ''));
  for (const p of parsed) {
    ShipParser.merge(d, p.schedule);
    const fn = decodeURIComponent(p.u.split('/').pop().split('?')[0]) || 'schedule.pdf';
    fs.mkdirSync(PDF_DIR, { recursive: true });
    fs.writeFileSync(path.join(PDF_DIR, `${new Date().toISOString().slice(0, 10)}-${fn.replace(/[^\w.-]/g, '_')}`), p.buf);
    (d.sources = d.sources || []).push({ name: fn, url: p.u, docDate: p.docDate, added: new Date().toISOString(), auto: true });
    console.log('New schedule PDF applied:', fn);
  }
  d._seenPdfs = [...new Set([...(d._seenPdfs || []), ...list])].slice(-200);
  const al = Alerts.applyAll(d, cards, d._seenAlerts);
  d._seenAlerts = [...new Set([...(d._seenAlerts || []), ...al.applied])].slice(-300);
  al.log.forEach(l => console.log('Applied:', l));
  ShipParser.prune(d);
  if (JSON.stringify(d) === orig) { console.log('No changes.'); return; }
  d.updated = new Date().toISOString();
  fs.writeFileSync(FILE, JSON.stringify(d));
  console.log('schedule.json updated.');
})().catch(e => { console.error(e); process.exit(1); });
