// Reads IRCTC "Alerts & Announcements" cards and applies them to schedule.json data. Shared by the extension and the admin page.
(function(root,f){var r=f();if(typeof module!=='undefined'&&module.exports)module.exports=r;else root.Alerts=r;})(this,function(){
const SP=typeof ShipParser!=='undefined'?ShipParser:require('./parser.js');
const MON='jan feb mar apr may jun jul aug sep oct nov dec'.split(' '),P2=n=>String(n).padStart(2,'0');
const hash=s=>{let h=0;for(const c of s)h=(h*31+c.charCodeAt(0))|0;return 'n'+(h>>>0).toString(36)};
function datesIn(s){const o=[],re=/\b(\d{1,2})[\/.\-](\d{1,2})[\/.\-](\d{4})\b|\b(\d{1,2})\s*(?:st|nd|rd|th)?\s+([A-Za-z]{3,9})[,.]?\s+(\d{4})\b/g;let m;
 while((m=re.exec(s))){if(m[1])o.push(`${m[3]}-${P2(m[2])}-${P2(m[1])}`);else{const k=MON.indexOf(m[5].slice(0,3).toLowerCase());if(k>=0)o.push(`${m[6]}-${P2(k+1)}-${P2(m[4])}`)}}return o}
function timeIn(s){s=s.replace(/\b\d{1,2}[\/.\-]\d{1,2}[\/.\-]\d{2,4}\b/g,' ');const m=s.match(/\b(\d{1,2}):(\d{2})\s*(am|pm)?/i)||s.match(/\b(\d{2})(\d{2})\s*hrs?\b/i)||s.match(/\b(\d{1,2})()\s*(am|pm)\b/i);
 if(!m)return;let h=+m[1];const ap=(m[3]||'').toLowerCase();if(ap=='pm'&&h<12)h+=12;if(ap=='am'&&h==12)h=0;return P2(h)+':'+(m[2]||'00')}
const V=[['MV Corals',/corals?/i,0],['MV Arabian Sea',/arabian\s*sea|a\/\s*sea/i,0],['MV Lakshadweep Sea',/lakshadweep\s*sea|\blak\s*sea|l\/\s*sea/i,0],['MV Lagoons',/lagoons?/i,0],['MV Kavaratti',/mv\s*kavaratti/i,0],
 ['HSC Valiyapani',/valiyapani/i,1],['HSC Parali',/parali/i,1],['HSC Cheriyapani',/cheriyapani/i,1],['HSC Black Marlin',/black\s*marlin/i,1],['HSC Blue Marlin',/blue\s*marlin/i,1],['HSC Skip Jack',/skip\s*jack/i,1]];
const shipsIn=t=>V.map(v=>[v,t.search(v[1])]).filter(x=>x[1]>=0).sort((a,b)=>a[1]-b[1]).map(x=>x[0]);
const key=(d,v)=>Object.keys(d.ships).find(k=>v[1].test(k))||(d.ships[v[0]]={kind:v[2]?'hsc':'ship',days:{}},v[0]);
const PORT={androth:'Androth',andrott:'Androth'};for(const[c,n]of Object.entries(SP.CODES)){PORT[c.toLowerCase()]=n;PORT[n.toLowerCase()]=n}
const places=s=>s.split(/\s*[\/,&]\s*|\s+and\s+|\s*[-–—]\s*/i).map(x=>PORT[x.trim().replace(/\.$/,'').toLowerCase()]).filter(Boolean);
function parseCards(text){const i=text.indexOf('Alerts & Announcements');if(i>=0)text=text.slice(i+22);
 const re=/Updated On:\s*(\d{2})\/(\d{2})\/(\d{4})/g,out=[];let last=0,m;
 while((m=re.exec(text))){const seg=text.slice(last,m.index);last=re.lastIndex;
  const lines=seg.split('\n').map(x=>x.replace(/\s+/g,' ').trim()).filter(x=>x&&!/^\d{2}\/\d{2}\/\d{4}$/.test(x));if(!lines.length)continue;
  const title=lines[0],body=lines.slice(1).join('\n'),upd=`${m[3]}-${m[2]}-${m[1]}`;out.push({id:hash(title+'|'+upd+'|'+body),title,text:body,updated:upd})}
 return out}
function setRel(d,ship,sail,opens,time,released,id,from,exKochi){if(!ship||!sail||!opens)return;const days=d.ships[ship].days;let day=days[sail];
 if(exKochi&&d.ships[ship].kind==='ship'){if(!day)day=days[sail]=[];let k=day.find(s=>s.p=='Kochi'&&(s.d||s.n=='Additional sailing'));if(!k){k={p:'Kochi',n:'Additional sailing'};day.push(k)}k.r=opens+' '+(time||'00:00');return}
 if(!day||!day.length){const p=from&&PORT[from.toLowerCase()];if(!p)return;day=days[sail]=[{p}]}
 const st=day.find(s=>s.p=='Kochi'&&s.d)||day.find(s=>!['CANCELLED','STANDBY','LAY UP'].includes(s.p));if(st)st.r=opens+' '+(time||'00:00')}
function applyCard(d,c,log){
 const T=c.title+'\n'+c.text,lines=T.split('\n'),ships=shipsIn(T),tdate=datesIn(c.title)[0];let rev=false;
 // 1) revised programme: "09.12.2026 – Kochi" lines
 const rl=[];for(const l of lines){const m=l.match(/^(\d{1,2}[.\/]\d{1,2}[.\/]\d{4})\s*[-–—]\s*(.+?)\.?$/);if(m){const dt=datesIn(m[1])[0],pl=places(m[2]);if(dt&&pl.length)rl.push([dt,pl])}}
 if(rl.length&&ships.length&&/revis|modif|resched|updat/i.test(c.title)){rev=true;const k=key(d,ships[0]);
  for(const[dt,pl]of rl){d.ships[k].days[dt]=pl.map(p=>({p,n:'Revised'}))}log.push(`${k}: revised ${rl.map(x=>x[0].slice(5)).join(', ')}`)}
 // 2) route lines for a date: "HSC PARALI: KVT- AMN-KDT-AND ..." / "STANDBY"
 if(tdate)for(const l of lines){const m=l.match(/^(?:HSC|MV)?\s*([A-Za-z ]+?):\s*(.+)$/);if(!m)continue;const sv=shipsIn(m[1]);if(!sv.length)continue;const k=key(d,sv[0]),days=d.ships[k].days;
  if(/standby/i.test(m[2])){days[tdate]=[{p:'STANDBY'}];log.push(`${k}: standby ${tdate.slice(5)}`);continue}
  const r=m[2].match(/^((?:[A-Za-z]{3}(?:\s*[-–—\/]\s*|\s+))+[A-Za-z]{3})\b/);if(!r)continue;const np=places(r[1].trim().replace(/[\s\/\-–—]+/g,'-'));if(!np.length)continue;
  const base=(days[tdate]||[]).filter(s=>s.p!='CANCELLED'&&s.p!='STANDBY'),hadC=(days[tdate]||[]).some(s=>s.p=='CANCELLED'),same=base.map(s=>s.p).join()==np.join();
  let st=same?base:np.map(p=>({p,n:'Revised'}));const e=m[2].match(/ETD from (\w+)\s+(\d{4})\s*hrs?/i);
  if(e){const t=timeIn(e[2]+' hrs'),s0=st.find(s=>s.p.toLowerCase()==e[1].toLowerCase());if(s0&&t)s0.d=t}
  if(!same||hadC||e){days[tdate]=st;log.push(`${k}: route ${tdate.slice(5)} ${np.join('-')}`)}
  if(/ticket released/i.test(m[2]))setRel(d,k,tdate,null,null,true,c.id);
  const bo=m[2].match(/booking opens?\s+on\s+(.+)/i);if(bo)setRel(d,k,tdate,datesIn(bo[1])[0],timeIn(bo[1]),false,c.id)}
 // 3) "Online ticket booking for X ... on <sailing> will (be) open(ed) on <date> at <time>" (a card may list several ships)
 const OPEN=/(will (be )?open(ed)?|opens?) on/i;
 for(const l of lines){const sv=shipsIn(l),i=l.search(OPEN);if(!/booking for/i.test(l)||i<0||!sv.length)continue;
  const od=datesIn(l.slice(i))[0],sd=datesIn(l.slice(0,i))[0]||datesIn(T).find(x=>x!==od);if(!od||!sd)continue;
  const ex=/ex[- ]*kochi|sailing from kochi/i.test(l),fr=(l.match(/sailing from (\w+)/i)||[])[1];
  setRel(d,key(d,sv[0]),sd,od,timeIn(l.slice(i)),false,c.id,fr,ex);log.push(`${sv[0][0]}: booking for ${sd.slice(5)} opens ${od.slice(5)}`)}
 // 4) "remaining tickets will be released online on <d> at <t>"
 const rr=T.match(/released(?: online)? on\s+(.+)/i);if(rr&&ships.length&&!/Ticket released\)/.test(T)){const od=datesIn(rr[1])[0],t=timeIn(rr[1]);
  if(od&&t){const ix=T.search(/released(?: online)? on/i),pre=datesIn(T.slice(0,ix)).filter(x=>x!==od),sd=rl.length?((rl.map(x=>x[0]).sort().find(x=>x>=od))||od):(pre.length?pre[pre.length-1]:od);setRel(d,key(d,ships[0]),sd,od,t,false,c.id,undefined,/ex[- ]?kochi/i.test(T));log.push(`${ships[0][0]}: remaining tickets ${sd.slice(5)} release ${od.slice(5)} ${t}`)}}
 // 5) cancellation of whole days (only when this card is not a revised programme)
 if(!rev&&/cancel/i.test(c.title)){const dts=[...new Set(datesIn(c.text))],hsc=/\bHSC/i.test(c.title),why=/cyclon|weather/i.test(T)?'Weather':'Notice';
  const sc=ships.length?ships.map(v=>key(d,v)):Object.keys(d.ships).filter(k=>!hsc||d.ships[k].kind=='hsc');
  for(const k of sc)for(const dt of dts){const day=d.ships[k].days[dt];if(day&&!day.some(s=>s.p=='CANCELLED'))day.unshift({p:'CANCELLED',n:why})}
  log.push(`Cancelled ${dts.map(x=>x.slice(5)).join(', ')} (${hsc?'HSC':ships.length?'listed vessels':'all'})`)}}
function applyAll(d,cards,seen){d.ships=d.ships||{};const log=[],seenS=new Set(seen||[]);
 const todo=cards.map((c,i)=>[c,i]).filter(x=>!seenS.has(x[0].id)).sort((a,b)=>a[0].updated.localeCompare(b[0].updated)||b[1]-a[1]);
 for(const[c]of todo)applyCard(d,c,log);
 const mine=(d.alerts||[]).filter(a=>a.admin&&Date.now()-new Date(a.updated)<7*864e5&&!cards.some(c=>c.id==a.id));
 d.alerts=mine.concat(cards.map(c=>({id:c.id,title:c.title,text:c.text,updated:c.updated,kind:/ticket|booking|releas/i.test(c.title+c.text)?'release':'info'}))).slice(0,30);
 return{log,applied:todo.map(x=>x[0].id)}}
return{parseCards,applyAll,datesIn,timeIn,hash};
});
