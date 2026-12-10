import fs from 'node:fs/promises';
import path from 'node:path';
import {fileURLToPath,pathToFileURL} from 'node:url';
import {spawn} from 'node:child_process';
import {Script} from 'node:vm';

const dir=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'..');
const repo=path.resolve(dir,'../..');
const htmlPath=path.join(dir,'jello-content-store.html');
const html=await fs.readFile(htmlPath,'utf8');
for(const match of html.matchAll(/<script>([\s\S]*?)<\/script>/g))new Script(match[1],{filename:'jello-content-store.inline.js'});
const profile=path.join(repo,'target','content-store-preview','edge-'+Date.now());
await fs.mkdir(profile,{recursive:true});
const browserLog=await fs.open(path.join(profile,'browser.log'),'w');
const browser=spawn('C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe',[
  '--headless=new','--remote-debugging-port=0','--user-data-dir='+profile,'--no-first-run',
  '--no-default-browser-check','--disable-background-networking','--disable-component-update',
  '--disable-extensions','--enable-logging=stderr','about:blank'
],{stdio:['ignore',browserLog.fd,browserLog.fd]});
console.log(JSON.stringify({browserPid:browser.pid,profile}));
let spawnError=null;
browser.on('error',error=>{spawnError=error});
const delay=ms=>new Promise(r=>setTimeout(r,ms));
let connection;
for(let i=0;i<100;i++){
  if(spawnError)throw spawnError;
  try{connection=(await fs.readFile(path.join(profile,'DevToolsActivePort'),'utf8')).trim().split(/\r?\n/);break}catch{}
  await delay(100);
}
if(!connection){browser.kill();await browserLog.close();throw new Error('Edge debugging unavailable; exit='+browser.exitCode+'; log='+path.join(profile,'browser.log'));}
const ws=new WebSocket(`ws://127.0.0.1:${connection[0]}${connection[1]}`);
await new Promise((resolve,reject)=>{ws.addEventListener('open',resolve,{once:true});ws.addEventListener('error',reject,{once:true})});
let counter=0;const pending=new Map();const runtimeErrors=[];
ws.addEventListener('message',event=>{
  const value=JSON.parse(event.data);
  if(value.id){const p=pending.get(value.id);if(p){pending.delete(value.id);if(value.error)p.reject(new Error(JSON.stringify(value.error)));else p.resolve(value.result)}}
  if(value.method==='Runtime.exceptionThrown')runtimeErrors.push(value.params.exceptionDetails);
});
function call(method,params={},sessionId){return new Promise((resolve,reject)=>{const id=++counter;pending.set(id,{resolve,reject});ws.send(JSON.stringify({id,method,params,...(sessionId?{sessionId}:{})}))})}
const checks=[];
let session;
try{
 const {targetId}=await call('Target.createTarget',{url:'about:blank'});
 session=(await call('Target.attachToTarget',{targetId,flatten:true})).sessionId;
 const command=(method,params={})=>call(method,params,session);
 const evaluate=async expression=>{
  const result=await command('Runtime.evaluate',{expression,awaitPromise:true,returnByValue:true});
  if(result.exceptionDetails)throw new Error(JSON.stringify(result.exceptionDetails));
  return result.result.value;
 };
 const check=async(name,expression)=>{let value=await evaluate(expression);checks.push({name,passed:!!value});if(!value)throw new Error('Check failed: '+name)};
 const size=async(width,height)=>command('Emulation.setDeviceMetricsOverride',{width,height,deviceScaleFactor:1,mobile:false});
 const screenshot=async filename=>{await evaluate('document.fonts.ready');await delay(240);let result=await command('Page.captureScreenshot',{format:'png',fromSurface:true,captureBeyondViewport:false});await fs.writeFile(path.join(dir,filename),Buffer.from(result.data,'base64'))};
 await command('Runtime.enable');await command('Page.enable');await size(1600,1200);
 await command('Page.navigate',{url:pathToFileURL(htmlPath).href});
 for(let i=0;i<100;i++){let ready=await evaluate('document.readyState === "complete" && !!window.__jelloDesign');if(ready)break;await delay(100)}
 await check('prototype loaded','!!window.__jelloDesign');
 await evaluate('document.fonts.ready');
 await check('default Store selected',`document.querySelector('[data-tab="Store"]').getAttribute('aria-selected')==='true'`);
 await check('strict 16:9 Hero',`Math.abs(document.querySelector('.hero').clientWidth/document.querySelector('.hero').clientHeight-16/9)<.005`);
 await check('opaque flat panels and no blur',`getComputedStyle(document.querySelector('.store')).backgroundColor==='rgb(20, 22, 26)' && [...document.querySelectorAll('*')].every(e=>getComputedStyle(e).backdropFilter==='none')`);
 await check('no horizontal viewport overflow','document.documentElement.scrollWidth <= innerWidth');
 await check('two independently overflowing rails',`['top-rail','trending-rail'].every(id=>{const e=document.getElementById(id);return e.scrollWidth>e.clientWidth})`);
 await check('full two shelves fit presentation viewport',`document.querySelector('#trending-rail').getBoundingClientRect().bottom<=document.querySelector('#feed').getBoundingClientRect().bottom`);
 const layout=await evaluate(`Object.fromEntries(['.store','.sidebar','.main','#feed','.hero','#top-rail','#trending-rail'].map(s=>{const e=document.querySelector(s),r=e.getBoundingClientRect();return [s,{x:r.x,y:r.y,width:r.width,height:r.height,scrollHeight:e.scrollHeight,clientHeight:e.clientHeight}]}))`);
 await screenshot('jello-content-store.png');
 await evaluate(`document.querySelector('[data-hero="1"]').click()`);
 await check('carousel next and indicator',`window.__jelloDesign.state.hero===1&&document.querySelector('.hero h1').textContent==='Forest Studio'&&document.querySelector('[data-slide="1"]').getAttribute('aria-selected')==='true'`);
 await evaluate(`document.querySelector('[data-hero="-1"]').click()`);
 await check('carousel previous',`window.__jelloDesign.state.hero===0`);
 await evaluate(`document.querySelector('[data-rail="top-rail"][data-dir="1"]').click()`);await delay(500);
 await check('rank rail advances','document.getElementById("top-rail").scrollLeft>0');
 await evaluate(`document.querySelector('[data-tab="Local"]').click()`);
 await check('Local shows three installed entries',`window.__jelloDesign.state.tab==='Local'&&document.querySelectorAll('.result-card').length===3&&!document.querySelector('.hero')`);
 await evaluate(`document.querySelector('[data-tab="Store"]').click();document.getElementById('search-input').value='forest';document.getElementById('search-input').dispatchEvent(new Event('input',{bubbles:true}))`);
 await check('search filters actual content',`document.querySelectorAll('.result-card').length===1&&document.querySelector('.result-title').textContent==='Forest Studio'`);
 await evaluate(`document.getElementById('search-input').value='zzznomatch';document.getElementById('search-input').dispatchEvent(new Event('input',{bubbles:true}))`);
 await check('empty search and recovery',`!!document.querySelector('.empty')&&!!document.getElementById('reset-filters')`);
 await evaluate(`document.getElementById('reset-filters').click();document.querySelector('[data-filter="Featured"]').click()`);
 await check('single selected filter',`document.querySelectorAll('[data-filter][aria-pressed="true"]').length===1&&document.querySelectorAll('.result-card').length===3`);
 await evaluate(`document.getElementById('category-button').click();document.querySelector('[data-category-value="Themes"]').click()`);
 await check('category dropdown and navigation stay in sync',`window.__jelloDesign.state.category==='Themes'&&document.querySelector('[data-category="Themes"]').getAttribute('aria-current')==='page'&&document.querySelectorAll('.result-card').length===3`);
 await evaluate(`document.getElementById('sort-button').click();document.querySelector('[data-sort-value="Name"]').click()`);
 await check('sort works',`document.querySelector('.result-title').textContent==='Atelier'&&document.getElementById('sort-button').textContent.trim()==='Name'`);
 await evaluate(`document.getElementById('visuals-switch').click()`);
 await check('visuals switch toggles',`window.__jelloDesign.state.visuals===false&&document.getElementById('visuals-switch').getAttribute('aria-checked')==='false'`);
 await evaluate(`window.__jelloDesign.openDetails('essentials')`);
 await check('details dialog and visuals semantics',`document.querySelector('[role="dialog"]').getAttribute('aria-modal')==='true'&&document.querySelector('.detail-note').textContent.includes('current visuals')&&document.querySelector('.main').inert`);
 await screenshot('jello-content-store-details.png');
 await evaluate(`document.querySelector('.modal [data-install="essentials"]').click()`);
 await check('installation loading state',`document.querySelector('.modal [data-install] span').textContent==='Installing…'`);
 await delay(1100);
 await check('install becomes apply without automatic apply',`window.__jelloDesign.entries.find(e=>e.id==='essentials').installed&&document.querySelector('.modal [data-install] span').textContent==='Apply'&&window.__jelloDesign.state.applied===null`);
 await evaluate(`document.querySelector('.modal [data-install="essentials"]').click()`);
 await check('apply reaches stable Applied state',`window.__jelloDesign.state.applied==='essentials'&&document.querySelector('.modal [data-install]').disabled&&document.querySelector('.modal [data-install] span').textContent==='Applied'`);
 await command('Input.dispatchKeyEvent',{type:'keyDown',key:'Escape',code:'Escape',windowsVirtualKeyCode:27});
 await check('Escape closes modal first',`document.getElementById('modal-shade').hidden&&!document.getElementById('store').hidden&&!document.querySelector('.main').inert`);
 await evaluate(`document.querySelector('[data-tab="Create"]').click()`);
 await check('Create is a distinct view',`!!document.getElementById('create-form')&&document.querySelector('.toolbar').hidden`);
 await evaluate(`document.getElementById('create-name').value='My collection';document.getElementById('create-name').dispatchEvent(new Event('input',{bubbles:true}));document.querySelector('[data-art="2"]').click()`);
 await check('Create updates cover and title',`document.getElementById('create-title-preview').textContent==='My collection'&&document.querySelector('[data-art="2"]').getAttribute('aria-pressed')==='true'`);
 await evaluate(`document.getElementById('create-form').requestSubmit()`);
 await check('publish confirmation view',`document.getElementById('publish-name').value==='My collection'`);
 await evaluate(`document.getElementById('publish-form').requestSubmit()`);
 await check('publish remains a local demonstration',`document.getElementById('modal-shade').hidden&&document.getElementById('toast').textContent.includes('Nothing was uploaded')`);
 // Return to an unmodified presentation state before checking smaller viewports.
 await evaluate(`window.__jelloDesign.state.sort='Popular';document.querySelector('.sort-label').textContent='Popular';window.__jelloDesign.selectTab('Store');window.__jelloDesign.state.visuals=true;document.getElementById('visuals-switch').setAttribute('aria-checked','true')`);
 const responsive=[];
 for(const [width,height] of [[1920,1080],[1440,900],[1024,768],[760,900],[640,820],[390,844]]){
  await size(width,height);await delay(100);
  const value=await evaluate(`(()=>{const w=document.querySelector('.store').getBoundingClientRect(),h=document.querySelector('.hero').getBoundingClientRect();return {viewport:[innerWidth,innerHeight],window:[w.width,w.height],fits:w.left>=0&&w.right<=innerWidth&&w.top>=0&&w.bottom<=innerHeight,noHorizontalOverflow:document.documentElement.scrollWidth<=innerWidth,heroAspect:h.width/h.height,feedScroll:document.getElementById('feed').scrollHeight>document.getElementById('feed').clientHeight}})()`);
  responsive.push(value);if(!value.fits||!value.noHorizontalOverflow)throw new Error('Responsive overflow: '+JSON.stringify(value));
 }
 checks.push({name:'six responsive sizes stay within viewport',passed:true});
 await size(1440,900);
 // Reset demo mutations to match a fresh open for the compact screenshot.
 await evaluate(`window.__jelloDesign.entries.find(e=>e.id==='essentials').installed=false;window.__jelloDesign.state.applied=null;window.__jelloDesign.render(true);document.getElementById('toast').classList.remove('visible')`);
 await screenshot('jello-content-store-compact.png');
 await size(1600,1200);
 await check('no JavaScript runtime exceptions',String(runtimeErrors.length===0));
 const report={checks,layout,responsive,runtimeErrors,screenshots:['jello-content-store.png','jello-content-store-details.png','jello-content-store-compact.png'],browser:'Microsoft Edge headless / CDP',notes:'DOM geometry and real browser interaction checks; original artwork generated locally; no live service requests.'};
 await fs.writeFile(path.join(dir,'validation.json'),JSON.stringify(report,null,2)+'\n','utf8');
 console.log(JSON.stringify(report,null,2));
}finally{
 try{await call('Browser.close')}catch{}
 ws.close();
}
