// Reads posts of the volunteer-run (unofficial) @lakport channel. Official IRCTC / Port data always wins:
// this only adds live movement lines, delay/cancellation notices and ticket times that are still missing.
const SP = require('../docs/parser.js'), A = require('../docs/alerts.js');
const SHIPS = [['MV Corals', /\bcorals\b/i], ['MV Lagoons', /\blagoons?\b/i], ['MV Arabian Sea', /arabian\s*sea|\ba\/\s*sea/i],
  ['MV Lakshadweep Sea', /(lakshadweep|\blak)\s*sea|\bl\/\s*sea/i], ['MV Kavaratti', /\bm\.?\s*v\.?\s*kavaratti/i],
  ['HSC Valiyapani', /valiyapani/i], ['HSC Parali', /\bparali\b/i], ['HSC Cheriyapani', /cheriyapani/i],
  ['HSC Black Marlin', /black\s*marlin/i], ['HSC Blue Marlin', /blue\s*marlin/i], ['HSC Skip Jack', /skip\s*jack/i]];
const PORTS = { COK: 'Kochi', BEYPORE: 'Beypore', AMINI: 'Amini', ANDROTT: 'Androth' };
for (const [c, n] of Object.entries(SP.CODES)) { PORTS[c] = n; PORTS[n.toUpperCase()] = n; }
const PORT = new RegExp('\\b(' + Object.keys(PORTS).sort((a, b) => b.length - a.length).join('|') + ')\\b', 'i');
const clean = t => t.replace(/[*_`]+/g, '').replace(/(\+?91[\s-]?)?\b\d{5}[\s-]?\d{5}\b/g, '').replace(/[ \t]+/g, ' ').trim();
const IST = iso => new Date(new Date(iso).getTime() + 19800000).toISOString();

function movement(text) {
  const t = clean(text).replace(/\s+/g, ' ').replace(/\b\d{1,2}[\/.\-]\d{1,2}[\/.\-]\d{2,4}\b/g, ' ').replace(/\b\d{1,2}\/(?=\d{4}\b)/g, ' ');
  const after = (re) => { const m = t.match(re); if (!m) return null; const s = t.slice(m.index + m[0].length, m.index + m[0].length + 40).split(/\bETA\b/i)[0];
    const p = s.match(PORT), tm = s.match(/\b([01]\d|2[0-3])([0-5]\d)(?!\d)/); return { port: p ? PORTS[p[1].toUpperCase()] : '', time: tm ? tm[1] + ':' + tm[2] : '' }; };
  const out = [], dep = after(/\b(depart(ed|ure)?|dprtd|cast off)\b/i), arr = after(/\b(arrived|alongside|along side)\b/i);
  if (dep && dep.port) out.push(`Departed ${dep.port} ${dep.time}`.trim()); else if (arr) out.push(`${arr.port ? 'Arrived ' + arr.port : 'Alongside'} ${arr.time}`.trim());
  const e = t.match(/\bETA\b/i);
  if (e) { const s = t.slice(e.index + 3, e.index + 60), p = s.match(PORT), tm = s.match(/\b([01]\d|2[0-3])([0-5]\d)(?!\d)/);
    if (p && tm) out.push(`ETA ${PORTS[p[1].toUpperCase()]} ${tm[1]}:${tm[2]}`); }
  return out.join(' · ');
}

// posts: [{id, time (ISO), text}]
function apply(d, posts, now = Date.now()) {
  const log = [];
  d.ships = d.ships || {}; d.alerts = d.alerts || []; d.live = d.live || {};
  for (const [k, v] of Object.entries(d.live)) if (now - new Date(v.t) > 36 * 3600e3) delete d.live[k];
  for (const p of [...posts].sort((a, b) => a.time.localeCompare(b.time))) {
    const age = now - new Date(p.time), text = clean(p.text), url = 'https://t.me/lakport/' + p.id;
    if (!(age < 36 * 3600e3) || !text) continue;
    const ships = SHIPS.filter(s => s[1].test(text)).map(s => s[0]), day = IST(p.time).slice(0, 10);

    if (/booking[\s\S]{0,120}(will (be )?open|opens?) on/i.test(text)) {
      // fill only release times that official data does not have yet
      const copy = JSON.parse(JSON.stringify(d));
      A.applyAll(copy, [{ id: 'tg' + p.id, title: 'Ticket Booking', text, updated: day }], []);
      for (const [n, sh] of Object.entries(d.ships)) for (const [dt, stops] of Object.entries(sh.days))
        { const c = ((copy.ships[n] || {}).days || {})[dt] || [], h = !stops.some(x => x.r) && c.find(x => x.r);
          const st = h && stops.find(x => x.p === h.p); if (st) { st.r = h.r; log.push(`${n}: ticket time ${dt}`); } }
      continue;
    }
    if (/\b(cancel+ed|cancellation|delayed|postponed|rescheduled|preponed)\b/i.test(text) && /sail|voyage|trip|schedule|programme|vessel|ship|hsc/i.test(text)
        && !/no change|withdrawn|revoked|lifted|ticket/i.test(text) && (ships.length || /\bHSCs?\b|\bships?\b/i.test(text))) {
      const cancel = /cancel/i.test(text) && !/delay|postpone|resched|prepone/i.test(text), who = ships.join(', ') || 'Sailing';
      if (!d.alerts.some(a => a.id === 'tg-' + p.id)) {
        d.alerts.unshift({ id: 'tg-' + p.id, title: `${who}: ${cancel ? 'cancellation' : 'delay / change'} reported`,
          text: `${text.replace(/\s+/g, ' ').slice(0, 220)}\nUnofficial report: ${url}`, updated: day, kind: 'info', admin: true, tg: true });
        d.alerts = d.alerts.slice(0, 30); log.push(`${who}: notice ${p.id}`);
      }
      if (cancel && ships.length === 1) for (const dt of A.datesIn(text)) {
        const s = ((d.ships[ships[0]] || {}).days || {})[dt];
        if (s && !s.some(x => x.p === 'CANCELLED')) { s.unshift({ p: 'CANCELLED', n: 'Telegram report' }); log.push(`${ships[0]}: cancelled ${dt}`); }
      }
      continue;
    }
    if (ships.length === 1 && !/ticket|booking|schedule|programme|planned/i.test(text)) {
      const m = movement(text);
      if (m && (!d.live[ships[0]] || d.live[ships[0]].t < p.time)) {
        const when = IST(p.time);
        d.live[ships[0]] = { s: `${m} (reported ${when.slice(8, 10)}/${when.slice(5, 7)} ${when.slice(11, 16)})`, t: p.time, url };
        log.push(`${ships[0]}: ${m}`);
      }
    }
  }
  if (!Object.keys(d.live).length) delete d.live;
  return log;
}
module.exports = { apply, movement };
