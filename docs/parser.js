(function(root,f){var r=f();if(typeof module!=='undefined'&&module.exports)module.exports=r;else root.ShipParser=r;})(this,function(){
const CODES={KVT:'Kavaratti',AGT:'Agatti',AMN:'Amini',KDM:'Kadmat',KDT:'Kadmat',KLP:'Kalpeni',KLT:'Kiltan',CHT:'Chetlat',BTR:'Bitra',AND:'Androth',MCY:'Minicoy',MNG:'Mangalore',KCH:'Kochi',KOCHI:'Kochi'};
const NAMES=[[/A\s*\/\s*SEA/,'MV Arabian Sea'],[/L\s*\/?\s*SEA/,'MV Lakshadweep Sea'],[/CORALS/,'MV Corals'],[/LAGOONS?/,'MV Lagoons'],[/VALIYAPANI/,'HSC Valiyapani'],[/PARALI/,'HSC Parali'],[/CHERIYAPANI/,'HSC Cheriyapani']];
const T=s=>s?s.padEnd(4,'0').replace(/^(..)(..)$/,'$1:$2'):undefined;
function parseCell(t,hsc){
 t=t.toUpperCase().replace(/\s+/g,' ').trim(); if(!t||/^#+$/.test(t))return null;
 if(/L\s?A\s?Y\s?U\s?P/.test(t))return[{p:'LAY UP'}];
 if(t.includes('KOCHI')&&/(ARR|DEPT)/.test(t)){
  const s={p:'Kochi'};for(const m of t.matchAll(/(ARR|DEPT)\.?\s*(\d{3,4})/g))s[m[1]=='ARR'?'a':'d']=T(m[2]);
  if(/NCC/.test(t))s.n='NCC';return[s];}
 const i=t.search(/\d/),pre=i<0?t:t.slice(0,i),post=i<0?'':t.slice(i);
 const ports=[...pre.matchAll(/[A-Z]{3,5}/g)].map(m=>m[0]).filter(c=>CODES[c]);
 const tk=[...post.matchAll(/(\d{3,4})(?:\s*-\s*(\d{3,4})?)?/g)].map(m=>[m[1],m[2],m[0].includes('-')]);
 return ports.map((c,k)=>{const s={p:CODES[c]},x=tk[k];if(x){const[a,b,r]=x;
  if(r){if(hsc&&k==0)s.d=T(b);else{s.a=T(a);if(b)s.d=T(b)}}else if(hsc&&k==0)s.d=T(a);else s.a=T(a);}
  return s;});
}
const DAY=/^(MON|TUE|WED|THU|FRI|SAT|SUN)$/;const D=/^(\d{2})[\/.]?(\d{2})[\/.](20\d{2}|\d{2})$/;
async function parsePdf(lib,buf){
 const doc=await lib.getDocument({data:buf}).promise;let cols=null,hsc=false;const ships={};
 for(let n=1;n<=doc.numPages;n++){
  const tc=await(await doc.getPage(n)).getTextContent();
  const it=tc.items.filter(i=>i.str.trim()).map(i=>{const t=i.transform,w=i.width||0;
   return Math.abs(t[0])<.01&&Math.abs(t[1])>0?{s:i.str.trim(),x:t[4]+t[2]/2,y:t[5]+w/2,w:0}:{s:i.str.trim(),x:t[4],y:t[5],w};});
  const hs=[];
  for(const i of it){const u=i.s.toUpperCase();if(u.length>16)continue;
   for(const[re,nm]of NAMES)if(re.test(u)){hs.push({name:nm,c:i.x+i.w/2,y:i.y});break;}}
  // ships that are new to us: read any other vessel name from the table's header row
  const dh=it.find(i=>/^DATE$/i.test(i.s));
  if(dh){const band=it.filter(i=>Math.abs(i.y-dh.y)<22),isHsc=band.some(i=>/^HSC\b/i.test(i.s));
   const title=s=>s.toLowerCase().replace(/\b[a-z]/g,c=>c.toUpperCase()).trim();
   for(const i of band){const u=i.s.toUpperCase().trim(),c=i.x+i.w/2;
    if(/^(DATE|DAY|HSC|MV|M V)$/.test(u)||/^(STANDBY|CANCELLED|LAY ?UP)$/.test(u)||CODES[u]||Object.values(CODES).some(p=>p.toUpperCase()==u)||NAMES.some(([re])=>re.test(u))||c<=dh.x+dh.w)continue;
    let m=u.match(/^M\s*\.?\s*V\s*\.?\s+([A-Z][A-Z .]{2,})$/),nm=m&&'MV '+title(m[1]);
    if(!nm&&isHsc&&(m=u.match(/^(?:HSC\s+)?([A-Z][A-Z .]{3,})$/)))nm='HSC '+title(m[1]);
    if(nm)hs.push({name:nm,c,y:i.y});}}
  let hy=null;
  if(hs.length>=2){hy=Math.max(...hs.map(h=>h.y));let v=0;const VN=['HSC Black Marlin','HSC Blue Marlin','HSC Skip Jack'];
   for(const i of it)if(i.s=='50'&&Math.abs(i.y-hy)<40){hs.push({name:VN[v]||'HSC Vessel '+(v+4),c:i.x+i.w/2,y:i.y});v++}
   hs.sort((a,b)=>a.c-b.c);cols=hs;hsc=hs.some(h=>/^HSC/.test(h.name));}
  if(!cols)continue;
  const dates=it.filter(i=>D.test(i.s)&&i.x+i.w/2<cols[0].c-60).sort((a,b)=>b.y-a.y);
  if(!dates.length)continue;
  const gap=dates.length>1?(dates[0].y-dates[dates.length-1].y)/(dates.length-1):40,cen=dates.map(d=>d.y);
  const near=(y,c)=>{let b=0;for(let k=1;k<c.length;k++)if(Math.abs(y-c[k])<Math.abs(y-c[b]))b=k;return b};
  const body=it.filter(i=>!D.test(i.s)&&!DAY.test(i.s)&&i.x+i.w/2>=cols[0].c-60&&!(hy!=null&&i.s=='50'&&Math.abs(i.y-hy)<40)&&(hy==null||i.y<hy-8));
  const offs=body.filter(i=>Math.abs(i.y-cen[near(i.y,cen)])<Math.min(gap,60)).map(i=>cen[near(i.y,cen)]-i.y).sort((a,b)=>a-b),off=offs.length?offs[offs.length>>1]:0;
  const ctr=cen.map(y=>y-off),grid=ctr.map(()=>cols.map(()=>[]));
  // continuation pages have no header and may be laid out differently: find the columns from the cells themselves
  if(hs.length<2){const xs=body.filter(i=>Math.abs(i.y-ctr[near(i.y,ctr)])<=gap*.6).map(i=>i.x+i.w/2).sort((a,b)=>a-b);
   const cuts=xs.slice(1).map((x,k)=>[x-xs[k],k+1]).sort((a,b)=>b[0]-a[0]).slice(0,cols.length-1);
   if(cuts.length==cols.length-1&&cuts.every(c=>c[0]>30)){const at=[0,...cuts.map(c=>c[1]).sort((a,b)=>a-b),xs.length];
    cols=cols.map((h,k)=>{const g=xs.slice(at[k],at[k+1]);return{...h,c:(g[0]+g[g.length-1])/2}});}}
  for(const i of body){const k=near(i.y,ctr);if(Math.abs(i.y-ctr[k])>gap*.6)continue;
   const c=i.x+i.w/2;let j=0;while(j<cols.length-1&&c>=(cols[j].c+cols[j+1].c)/2)j++;grid[k][j].push(i);}
  dates.forEach((d,k)=>{
   const m=d.s.match(D),iso=`${m[3].length>2?m[3]:'20'+m[3]}-${m[2]}-${m[1]}`;
   cols.forEach((col,j)=>{
    const txt=grid[k][j].sort((a,b)=>Math.abs(a.y-b.y)>3?b.y-a.y:a.x-b.x)
     .reduce((a,i,q,arr)=>q&&Math.abs(arr[q-1].y-i.y)<=3&&i.x-(arr[q-1].x+arr[q-1].w)<1.5?a+i.s:a+' '+i.s,'').trim();
    const pc=parseCell(txt,hsc),sh=ships[col.name]=ships[col.name]||{kind:/^HSC/.test(col.name)?'hsc':'ship',days:{}};
    sh.days[iso]=(txt===''||(pc&&!pc.length))?'':pc;
   });
  });
 }
 for(const sh of Object.values(ships)){const ks=Object.keys(sh.days).sort(),lay=k=>sh.days[k]&&sh.days[k][0]&&sh.days[k][0].p=='LAY UP';
  for(let i=ks.length-2;i>=0;i--)if(sh.days[ks[i]]===''&&lay(ks[i+1]))sh.days[ks[i]]=[{p:'LAY UP'}];
  for(let i=1;i<ks.length;i++)if(sh.days[ks[i]]===''&&lay(ks[i-1]))sh.days[ks[i]]=[{p:'LAY UP'}];
  for(const k of ks)if(!sh.days[k])delete sh.days[k];}
 return{ships};
}
function prune(d,keep){keep=keep==null?(d.retentionDays==null?2:+d.retentionDays):+keep;if(!(keep>=0)||keep>=900)return 0;
 const cut=new Date(Date.now()+19800000-keep*864e5).toISOString().slice(0,10);let n=0;
 for(const[k,sh]of Object.entries(d.ships||{})){for(const dt of Object.keys(sh.days))if(dt<cut){delete sh.days[dt];n++}if(!Object.keys(sh.days).length)delete d.ships[k]}return n}
function merge(base,add,replace){base=base||{ships:{}};
 if(replace)for(const kind of['ship','hsc']){const a=Object.values(add.ships).filter(s=>s.kind==kind),ds=a.flatMap(s=>Object.keys(s.days)).sort();
  if(a.length<2||!ds.length)continue;
  for(const[n,s]of Object.entries(base.ships)){if(s.kind!=kind)continue;for(const d of Object.keys(s.days))if(d>=ds[0]&&d<=ds[ds.length-1])delete s.days[d];
   if(!Object.keys(s.days).length&&!add.ships[n])delete base.ships[n];}}
 for(const[n,s]of Object.entries(add.ships)){const b=base.ships[n]=base.ships[n]||{kind:s.kind,days:{}};Object.assign(b.days,s.days);}return base;}
return{prune,parsePdf,parseCell,merge,CODES};
});
