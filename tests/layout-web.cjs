// Run after generating both pages. No board or external HTTP needed.
const { chromium, webkit } = require('playwright');
const assert = require('node:assert/strict');
const root = 'touch-side/web/';
const coords = [[498,791],[498,578],[183,138],[424,135],[1992,792],[2197,746],[2165,920],
  [1746,392],[1923,392],[2075,407],[1736,905],[99,810],[226,968],[812,506],[690,487],
  [2152,503],[1340,556],[1340,652],[1594,562],[1594,658],[1125,996],[1381,996],
  [933,996],[1124,908],[1380,908],[706,311],[1864,1003],
  [1590,994],[946,504],[1824,879],[2232,611],[2176,421],[2025,208],
  [1939,622],[1627,347],[1831,313],[498,425]];

// Synthetic diagnostic sheet from the shared descriptors, not a real screenshot.
async function sheet(page, variant) {
  const src = await page.evaluate(({coords,variant})=>{
    const preset = JSON.parse(document.querySelector('#layoutPreset').textContent);
    const targets=preset.targets, model=Uint8Array.from(atob(preset.model),c=>c.charCodeAt(0));
    if (coords.length!==targets.length) throw Error('Fixture out of date');
    const c=document.createElement('canvas');
    c.width=2412; c.height=1080;
    const gc=c.getContext('2d');
    gc.fillStyle='#242628'; gc.fillRect(0,0,c.width,c.height);
    const tile=document.createElement('canvas');
    tile.width=tile.height=20;
    const g=tile.getContext('2d');
    gc.imageSmoothingEnabled=false;
    if (variant!=='blank') coords.forEach(([x,y],i)=>{
      let [,,w,h]=targets[i];
      if (variant==='missingLock' && targets[i][1]===-3) return;
      if (variant==='moved' && i===4) { x=1390; y=338; }
      if (variant==='moved' && i===2) { w*=.75; h*=.75; }
      for (let j=0;j<400;j++) {
        const n=model[i*400+j];
        g.fillStyle='rgb('+[n,n,n].join(',')+')';
        g.fillRect(j%20,j/20|0,1,1);
      }
      gc.drawImage(tile,x-w/2,y-h/2,w,h);
    });
    return c.toDataURL();
  },{coords,variant});
  return {name:variant+'.png',mimeType:'image/png',buffer:Buffer.from(src.split(',')[1],'base64')};
}

async function run(board,engine,viewport) {
  const html=board+'/build/web/CHY.html', isP4=board==='p4-single';
  const browser=await engine.launch();
  try {
    const page=await browser.newPage({viewport,hasTouch:true,isMobile:true});
    const errors=[], writes=[];
    page.on('pageerror',e=>{errors.push(e.message);console.error(e.message);});
    await page.route('http://board.test/**',route=>{
      const req=route.request(), path=new URL(req.url()).pathname;
      if (path==='/CHY.html') return route.fulfill({path:html,contentType:'text/html; charset=utf-8'});
      if (path==='/profile.js' || path==='/hand.js') return route.fulfill({path:root+path.slice(1),contentType:'application/javascript'});
      if (req.method()==='POST') {
        writes.push({path,body:req.postDataBuffer()});
        return route.fulfill({json:{result:1,r:0}});
      }
      if (path==='/api/info') return route.fulfill({json:{ios:1}});
      if (path==='/api/poll') return route.fulfill({json:{s:0,k:[],f:7,t:[],c:[0],r:0,i:1,n:1}});
      return route.fulfill({body:'',headers:{'X-Rev':'0','X-Look-Mode':'1'}});
    });
    await page.goto('http://board.test/CHY.html');
    await page.waitForFunction(()=>rev===0);
    assert.equal(await page.evaluate(()=>P4),isP4);
    assert.equal(await page.locator('#ssid').count(),isP4?0:1);
    assert.equal(await page.locator('#layoutScan').count(),1);
    async function upload(file) {
      await page.evaluate(()=>{ window.prior=shot; });
      await page.setInputFiles('#file',file);
      await page.waitForFunction(()=>shot && shot!==window.prior,null,{timeout:5000});
    }
    async function scan() {
      await page.click('#layoutScan');
      await page.waitForSelector('#layoutProgress',{state:'hidden',timeout:90000});
      console.log(board,engine.name(),await page.innerText('#layoutDialog'));
    }
    await upload(await sheet(page,'blank'));
    await scan();
    assert.equal(await page.isVisible('#layoutApply'),false);
    await page.click('#layoutCancel');
    await upload(await sheet(page,'missingLock'));
    await scan();
    assert.match(await page.innerText('#layoutNote'),/Shift/);
    await page.click('#layoutCancel');
    await upload(process.argv[2]||await sheet(page,'base'));
    const before=await page.evaluate(()=>snapshot());
    await page.click('#layoutScan');
    await page.click('#layoutCancel');
    await scan();
    assert(await page.isVisible('#layoutApply'));
    assert.match(await page.innerText('#layoutTitle'),/36 項/);
    assert.match(await page.innerText('#layoutNote'),isP4?/回遊戲/:/馬上生效/);
    assert(await page.evaluate(()=>{
      const c=document.querySelector('#layoutPreview');
      const rgba=c.getContext('2d').getImageData(0,0,c.width,c.height).data;
      return rgba.some((v,i)=>i%4===0 && v>160 && v>rgba[i+1]*1.4);
    }));
    await page.screenshot({path:board+'/build/'+engine.name()+'.png'});
    await page.click('#layoutCancel');
    assert.equal(await page.evaluate(()=>snapshot()),before);
    await upload(await sheet(page,'moved'));
    await page.evaluate(()=>{p.sprintToggle=true;});
    const previous=await page.evaluate(()=>snapshot());
    await scan();
    await page.click('#layoutApply');
    const current=await page.evaluate(()=>p);
    assert(current.joyOn && current.sprintOn && !current.sprintToggle && current.lookOn);
    const travel=current.joyR*current.sprintReach*1080;
    assert(travel*.9>213 && travel*1.1<317);
    assert.equal(current.nodes.length,34);
    assert.equal(current.nodes.filter(n=>n.code===21).length,1);
    for (const [code,x,y] of [[27,690,487],[10,1590,994],[21,1736,905],[25,946,504],
        [14,1824,879],[15,2232,611],[17,2176,421],[24,2025,208],[28,1939,622],[18,1627,347],[11,1831,313]])
      assert(current.nodes.some(n=>n.code===code && Math.hypot(n.x*2412-x,n.y*1080-y)<8),'key '+code);
    assert.equal(current.nodes.filter(n=>n.code===9).length,4);
    const fire=current.nodes.find(n=>n.code===240), crouch=current.nodes.find(n=>n.code===6);
    assert(Math.abs(fire.x*2412-1390)<6 && Math.abs(fire.y*1080-338)<6);
    assert(Math.abs(crouch.size*2160-226*.75*.82)<12);
    assert(Math.abs(fire.size*2160-228*.82)<12);
    assert.equal(writes.length,0);
    await page.evaluate(()=>undo());
    assert.equal(await page.evaluate(()=>snapshot()),previous);
    await page.evaluate(()=>document.querySelector('#layoutTool').click());
    await page.waitForSelector('#layoutApply',{timeout:90000});
    await page.click('#layoutApply');
    assert.equal(writes.length,0);
    await page.evaluate(()=>save());
    assert.equal(writes.length,1);
    assert.equal(writes[0].path,'/api/profile');
    assert.equal(await page.evaluate(b=>P.fromBytes(new Uint8Array(b)).nodes.length,[...writes[0].body]),current.nodes.length);
    assert.deepEqual(errors,[]);
  } finally { await browser.close(); }
}
(async()=>{
  for (const board of ['touch-side','p4-single']) {
    await run(board,webkit,{width:390,height:844});
    await run(board,chromium,{width:1180,height:820});
  }
})().catch(e=>{console.error(e);process.exitCode=1;});
