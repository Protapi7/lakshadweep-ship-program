const fs = require('fs'), path = require('path');
const { chromium } = require('playwright');
const T = require('./telegram-parse.js');
const DATA = path.join(__dirname, '..', 'docs', 'data');
const FILE = path.join(DATA, 'schedule.json'), SFILE = path.join(DATA, 'telegram-status.json');
const CHANNEL = 'https://t.me/s/lakport';
function status(st) {
  let old = {}; try { old = JSON.parse(fs.readFileSync(SFILE, 'utf8')); } catch (e) {}
  if (old.ok === st.ok && Date.now() - new Date(old.lastRun || 0) < 6 * 3600e3) return;
  fs.writeFileSync(SFILE, JSON.stringify({ ...st, lastRun: new Date().toISOString() }));
}
(async () => {
  const browser = await chromium.launch(), page = await browser.newPage(), posts = [];
  try {
    let url = CHANNEL;
    for (let i = 0; i < 3 && url; i++) {
      await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 45000 });
      const got = await page.$$eval('.tgme_widget_message[data-post]', els => els.map(el => ({
        id: +el.dataset.post.split('/')[1],
        time: (el.querySelector('.tgme_widget_message_date time') || {}).dateTime || '',
        text: (el.querySelector('.tgme_widget_message_text:not(.js-message_reply_text)') || {}).innerText || '' })));
      posts.push(...got.filter(p => p.time));
      url = got.length ? `${CHANNEL}?before=${Math.min(...got.map(p => p.id))}` : '';
    }
  } finally { await browser.close(); }
  if (!posts.length) throw new Error('No posts readable');
  status({ ok: true, posts: posts.length });
  const d = JSON.parse(fs.readFileSync(FILE, 'utf8')), before = JSON.stringify(d);
  T.apply(d, posts).forEach(l => console.log('Telegram:', l));
  if (JSON.stringify(d) === before) return console.log('Telegram: no changes.');
  d.updated = new Date().toISOString();
  fs.writeFileSync(FILE, JSON.stringify(d));
})().catch(e => { status({ ok: false, error: String(e.message || e).slice(0, 300) }); console.log('::warning::Telegram: ' + e.message); });
