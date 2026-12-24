// Browser counterpart of LayoutScan.java. web_p4.py embeds the shared LAY2 preset.
'use strict';
const indices = Int32Array.from({length:49}, (_, i) => (i/7|0)*60 + i%7*3);
function offsets(stride, w, h) {
  return Int32Array.from({length:400}, (_,i) =>
    Math.round(((i/20|0)-9.5)*h/20)*stride + Math.round((i%20-9.5)*w/20));
}
function normalize(v) {
  const mean = v.reduce((a,b) => a+b, 0)/v.length;
  const energy = Math.sqrt(v.reduce((a,b) => a+(b-mean)**2, 0));
  return Float64Array.from(v, x => (x-mean)/energy);
}
function score(lum, base, offsets, weights) {
  let sum=0, sq=0, dot=0;
  for (let i=0; i<offsets.length; i++) {
    const n=lum[base+offsets[i]];
    sum+=n; sq+=n*n; dot+=n*weights[i];
  }
  const power=sq-sum*sum/offsets.length;
  return power < 6*offsets.length || dot <= 0 ? 0 : dot/Math.sqrt(power);
}
function probes(v) {
  // Pick separated bright/dark pairs to reject flat areas before full correlation.
  const out=new Int32Array(12);
  for (let j=0; j<out.length; j++) {
    let best=-Infinity;
    next: for (let i=0; i<v.length; i++) {
      for (let k=j%2; k<j; k+=2) {
        const a=out[k];
        if (Math.abs(i%20-a%20)+Math.abs((i/20|0)-(a/20|0))<5) continue next;
      }
      const value=j%2 ? -v[i] : v[i];
      if (value>best) { best=value; out[j]=i; }
    }
  }
  return out;
}
function find(frame, small, factor, target, patch) {
  const [,code,pw,ph,d]=target, {w,h,lum}=small;
  const nominal=frame.h/1080, gap=Math.max(6,Math.round(nominal*d*.4));
  const full=normalize(patch), sparse=normalize(indices.map(i=>patch[i])), checks=probes(patch);
  const rough=[], peaks=[];
  function add(list,x,y,scale,value) {
    if (list.length===6 && list[5].value>=value) return;
    const at=list.findIndex(p=>Math.abs(p.x-x)<gap && Math.abs(p.y-y)<gap);
    if (at>=0) {
      if (list[at].value>=value) return;
      list.splice(at,1);
    }
    list.push({x,y,scale,value});
    list.sort((a,b)=>b.value-a.value);
    if (list.length>6) list.pop();
  }
  for (let level=-5;level<=5;level++) {
    const scale=nominal*1.11**level, a=pw*scale/factor, b=ph*scale/factor;
    const mx=Math.ceil(a/2), my=Math.ceil(b/2), step=Math.max(1,Math.round(Math.min(a,b)/15));
    const off=offsets(w,a,b), c=checks.map(i=>off[i]), sub=indices.map(i=>off[i]);
    for (let y=my; y<h-my; y+=step) for (let x=mx; x<w-mx; x+=step) {
      const i=y*w+x;
      let contrast=lum[i+c[0]]-lum[i+c[1]]+lum[i+c[2]]-lum[i+c[3]];
      if (contrast<7) continue;
      for (let k=4;k<12;k+=2) contrast+=lum[i+c[k]]-lum[i+c[k+1]];
      if (contrast<35 || score(lum,i,sub,sparse)<.22) continue;
      const value=score(lum,i,off,full);
      if (value>.39) add(rough,x*factor,y*factor,scale,value);
    }
  }
  function refine(p,scale,range) {
    const mx=Math.ceil(pw*scale/2), my=Math.ceil(ph*scale/2);
    const off=offsets(frame.w,pw*scale,ph*scale);
    for (let y=Math.max(my,p.y-range);y<=Math.min(frame.h-my-1,p.y+range);y++)
      for (let x=Math.max(mx,p.x-range);x<=Math.min(frame.w-mx-1,p.x+range);x++) {
        const value=score(frame.lum,y*frame.w+x,off,full);
        if (value>=.68) add(peaks,x,y,scale,value);
      }
  }
  for (const p of rough) {
    const range=Math.max(factor,Math.round(Math.min(pw,ph)*p.scale/22));
    for (let i=-2;i<=2;i++) refine(p,p.scale*(1+i*.026),range);
  }
  for (const p of peaks.slice()) {
    const level=Math.round(Math.log(p.scale/nominal)/Math.log(1.11));
    for (let j=-6;j<=6;j++) refine(p,nominal*1.11**(level+j*.25),2);
  }
  let best=peaks[0];
  if (!best || best.value<.78) return;
  if (code===240 || code===5) {
    const right=code===240 || target[0]==='副位開火模式';
    for (const p of peaks)
      if (p.value>=Math.max(.78,peaks[0].value-.15) && (right?p.x>best.x:p.x<best.x)) best=p;
  }
  return {title:target[0],code,x:best.x/frame.w,y:best.y/frame.h,r:.82*d*best.scale/(2*frame.h),score:best.value};
}
self.onmessage=({data:{pixels,w,h,model,targets}})=>{
  const raw=atob(model);
  if (raw.length!==targets.length*400) throw Error('LAY2');
  const lum=new Uint8Array(w*h);
  for (let i=0;i<lum.length;i++) lum[i]=(pixels[i*4]*3+pixels[i*4+1]*5+pixels[i*4+2]*2)/10;
  const frame={w,h,lum};
  let small=frame, factor=1;
  while (small.h>=900) {
    const {w,h,lum}=small, a=w>>1, b=h>>1, next=new Uint8Array(a*b);
    for (let y=0;y<b;y++) for (let x=0;x<a;x++) {
      const i=2*(y*w+x);
      next[y*a+x]=(lum[i]+lum[i+1]+lum[i+w]+lum[i+w+1])>>2;
    }
    small={w:a,h:b,lum:next}; factor*=2;
  }
  const matches=[];
  targets.forEach((target,i)=>{
    const patch=Uint8Array.from(raw.slice(i*400,400+i*400), c=>c.charCodeAt(0));
    const hit=find(frame,small,factor,target,patch);
    if (hit) matches.push(hit);
    postMessage({progress:(i+1)/targets.length});
  });
  const hits=[];
  for (const m of matches.sort((a,b)=>b.score-a.score)) {
    if (!hits.some(n=>Math.hypot((n.x-m.x)*w,(n.y-m.y)*h)<Math.min(n.r,m.r)*h)) hits.push(m);
  }
  const joy=hits.find(m=>m.code===-1), run=hits.find(m=>m.code===-2), lock=hits.find(m=>m.code===-3);
  if (lock) hits.splice(hits.indexOf(lock),1);
  if (run) {
    // Same guarded hold-Shift travel as LayoutScan.calibrate; never tap the lock.
    const threshold=joy && joy.y-run.y, limit=joy && lock && joy.y-lock.y-lock.r/.82;
    const reach=joy && Math.round((threshold+limit)*50/joy.r)/100;
    if (!joy || !lock || Math.abs(joy.x-run.x)*w>run.r*h || Math.abs(joy.x-lock.x)*w>lock.r*h
        || threshold<=joy.r || reach<1.1 || reach>8 || reach*joy.r*.90<=threshold || reach*joy.r*1.10>=limit)
      hits.splice(hits.indexOf(run),1);
    else { run.x=joy.x; run.y=joy.y-reach*joy.r; }
  }
  postMessage({hits,missing:targets.filter(t=>t[1]!==-3).map(t=>t[0]).filter(t=>!hits.some(m=>m.title===t))});
};
