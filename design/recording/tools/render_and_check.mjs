import fs from 'node:fs/promises';
import path from 'node:path';
import {fileURLToPath,pathToFileURL} from 'node:url';
import {spawn} from 'node:child_process';
import {Script} from 'node:vm';

const dir=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'..');
const htmlPath=path.join(dir,'jello-recording.html');
const html=await fs.readFile(htmlPath,'utf8');
for(const match of html.matchAll(/<script>([\s\S]*?)<\/script>/g))new Script(match[1],{filename:'jello-recording.inline.js'});
if(/__[A-Z_]+__/.test(html))throw new Error('Unreplaced asset placeholder');
if(/(?:src|href)=["']https?:\/\//i.test(html)||/url\(["']?https?:\/\//i.test(html))throw new Error('Unexpected external dependency');
const harnessSource=await fs.readFile(fileURLToPath(import.meta.url),'utf8');
for(const match of harnessSource.matchAll(/(?:evaluate\(|check\('[^']+',)`([\s\S]*?)`\)/g))new Script(match[1].replace(/\$\{[^}]+\}/g,'0'),{filename:'browser-evaluation-preflight.js'});
const profile=path.join(dir,'.browser','edge-'+Date.now());
await fs.mkdir(profile,{recursive:true});
const browserLog=await fs.open(path.join(profile,'browser.log'),'w');
const browser=spawn('C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe',[
 '--headless=new','--remote-debugging-port=0','--user-data-dir='+profile,'--no-first-run',
 '--no-default-browser-check','--disable-background-networking','--disable-component-update',
 '--disable-extensions','--enable-logging=stderr','about:blank'
],{stdio:['ignore',browserLog.fd,browserLog.fd]});
console.log(JSON.stringify({browserPid:browser.pid,profile}));
let spawnError=null;browser.on('error',error=>spawnError=error);
const delay=ms=>new Promise(r=>setTimeout(r,ms));
let connection;
for(let i=0;i<100;i++){
 if(spawnError)throw spawnError;
 try{connection=(await fs.readFile(path.join(profile,'DevToolsActivePort'),'utf8')).trim().split(/\r?\n/);break}catch{}
 await delay(100);
}
if(!connection){browser.kill();await browserLog.close();throw new Error('Edge debugging unavailable; exit='+browser.exitCode+'; log='+path.join(profile,'browser.log'))}
const ws=new WebSocket(`ws://127.0.0.1:${connection[0]}${connection[1]}`);
await new Promise((resolve,reject)=>{ws.addEventListener('open',resolve,{once:true});ws.addEventListener('error',reject,{once:true})});
let counter=0;const pending=new Map(),runtimeErrors=[],networkRequests=[],checks=[];
ws.addEventListener('message',event=>{const value=JSON.parse(event.data);if(value.id){const p=pending.get(value.id);if(p){pending.delete(value.id);if(value.error)p.reject(new Error(JSON.stringify(value.error)));else p.resolve(value.result)}}if(value.method==='Runtime.exceptionThrown')runtimeErrors.push(value.params.exceptionDetails);if(value.method==='Network.requestWillBeSent')networkRequests.push(value.params.request.url)});
function call(method,params={},sessionId){return new Promise((resolve,reject)=>{const id=++counter;pending.set(id,{resolve,reject});ws.send(JSON.stringify({id,method,params,...(sessionId?{sessionId}:{})}))})}
let session;
try{
 const {targetId}=await call('Target.createTarget',{url:'about:blank'});
 session=(await call('Target.attachToTarget',{targetId,flatten:true})).sessionId;
 const command=(method,params={})=>call(method,params,session);
 const evaluate=async expression=>{const result=await command('Runtime.evaluate',{expression,awaitPromise:true,returnByValue:true});if(result.exceptionDetails)throw new Error(JSON.stringify(result.exceptionDetails));return result.result.value};
 const check=async(name,expression)=>{const value=await evaluate(expression);checks.push({name,passed:!!value});if(!value)throw new Error('Check failed: '+name)};
 const size=async(width,height)=>command('Emulation.setDeviceMetricsOverride',{width,height,deviceScaleFactor:1,mobile:false});
 const key=async(key,code,windowsVirtualKeyCode,modifiers=0)=>{await command('Input.dispatchKeyEvent',{type:'keyDown',key,code,windowsVirtualKeyCode,modifiers});await command('Input.dispatchKeyEvent',{type:'keyUp',key,code,windowsVirtualKeyCode,modifiers})};
 const screenshot=async filename=>{await evaluate(`document.fonts.ready;document.getElementById('toast').classList.remove('visible')`);await delay(160);const result=await command('Page.captureScreenshot',{format:'png',fromSurface:true,captureBeyondViewport:false});await fs.writeFile(path.join(dir,filename),Buffer.from(result.data,'base64'))};
 await command('Runtime.enable');await command('Page.enable');await command('Network.enable');await size(1440,900);
 await command('Page.navigate',{url:pathToFileURL(htmlPath).href});
 for(let i=0;i<100;i++){if(await evaluate('document.readyState === "complete" && !!window.__recordingDesign'))break;await delay(100)}
 await check('standalone prototype loads','!!window.__recordingDesign');await evaluate('document.fonts.ready');
 await check('default recording library has six entries',`window.__recordingDesign.state.page==='list'&&document.querySelectorAll('.record-card').length===6`);
 await check('recordings have thumbnail, rename, kills and duration',`[...document.querySelectorAll('.record-card')].every(e=>e.querySelector('.record-art')&&e.querySelector('[data-rename]')&&e.querySelector('.kill-badge')&&e.querySelector('.duration-badge'))`);
 await check('168px sidebar and opaque shared surfaces',`getComputedStyle(document.querySelector('.sidebar')).width==='168px'&&getComputedStyle(document.querySelector('.app')).backgroundColor==='rgb(20, 22, 26)'&&getComputedStyle(document.querySelector('.sidebar')).backgroundColor==='rgb(17, 19, 23)'&&getComputedStyle(document.querySelector('.topbar')).backgroundColor==='rgb(20, 22, 26)'`);
 await check('no blur or glass panels',`[...document.querySelectorAll('*')].every(e=>getComputedStyle(e).backdropFilter==='none')`);
 const layout=await evaluate(`Object.fromEntries(['.app','.sidebar','.topbar','.content','.record-grid'].map(s=>{const e=document.querySelector(s),r=e.getBoundingClientRect();return [s,{x:r.x,y:r.y,width:r.width,height:r.height,scrollHeight:e.scrollHeight,clientHeight:e.clientHeight}]}))`);
 await screenshot('jello-recording-list.png');
 await evaluate(`document.getElementById('search-input').value='arch';document.getElementById('search-input').dispatchEvent(new Event('input',{bubbles:true}))`);
 await check('search filters name and world',`document.querySelectorAll('.record-card').length===1&&document.querySelector('.record-title').textContent==='Across the arch'`);
 await evaluate(`document.getElementById('search-input').value='nomatchxyz';document.getElementById('search-input').dispatchEvent(new Event('input',{bubbles:true}))`);
 await check('empty search provides recovery',`!!document.querySelector('.empty [data-action="clear-filters"]')`);
 await evaluate(`document.querySelector('[data-action="clear-filters"]').click();document.querySelector('[data-filter="highlights"]').click()`);
 await check('kill filter selects three demo highlights',`document.querySelectorAll('.record-card').length===3&&document.querySelectorAll('[data-filter][aria-pressed="true"]').length===1`);
 await evaluate(`document.querySelector('[data-filter="all"]').click();document.getElementById('sort').value='kills';document.getElementById('sort').dispatchEvent(new Event('change',{bubbles:true}))`);
 await check('kill sort changes actual order',`document.querySelector('.record-title').textContent==='The final round'`);
 await evaluate(`document.getElementById('sort').value='newest';document.getElementById('sort').dispatchEvent(new Event('change',{bubbles:true}));document.querySelector('[data-rename="forest"]').click()`);
 await check('rename dialog is modal and traps background',`document.querySelector('[role="dialog"]').getAttribute('aria-modal')==='true'&&document.getElementById('app').inert&&document.activeElement.id==='rename-input'`);
 await evaluate(`document.getElementById('rename-input').value='  ';document.querySelector('[data-confirm="rename"]').click()`);
 await check('rename rejects blank input',`document.getElementById('rename-error').textContent.length>0&&document.getElementById('rename-input').getAttribute('aria-invalid')==='true'`);
 await evaluate(`document.getElementById('rename-input').value='Forest highlights';document.querySelector('[data-confirm="rename"]').click()`);
 await check('rename updates list and export suggestion',`window.__recordingDesign.recordings[0].name==='Forest highlights'&&window.__recordingDesign.state.filename==='Forest highlights'&&document.querySelector('[data-record="forest"] .record-title').textContent==='Forest highlights'&&document.getElementById('modal-shade').hidden`);
 await evaluate(`document.querySelector('[data-rename="forest"]').click();document.getElementById('rename-input').value='Forest skirmish';document.querySelector('[data-confirm="rename"]').click();document.querySelector('[data-prepare="forest"]').click()`);
 await check('export action navigates to settings',`window.__recordingDesign.state.page==='settings'&&!!document.getElementById('settings-form')`);
 await check('native format and defaults are explicit',`window.__recordingDesign.state.resolution==='1920x1080'&&window.__recordingDesign.state.fps===30&&document.querySelector('.export-summary').textContent.includes('AVI / MJPEG')&&document.querySelector('.demo-note').textContent.includes('1080p / 30 FPS')`);
 await check('one combined Sigma overlay toggle, separate semantics',`document.querySelectorAll('[role="switch"]').length===1&&document.getElementById('overlay-label').textContent==='Include Sigma HUD / GUI'&&document.getElementById('overlay-semantics').textContent.includes('Both')&&document.querySelectorAll('.overlay-part').length===2`);
 await screenshot('jello-recording-settings.png');
 await evaluate(`document.getElementById('overlay-switch').click()`);
 await check('overlay switch excludes HUD and GUI together',`!window.__recordingDesign.state.overlay&&!document.querySelector('.preview .recorded-overlay')&&document.getElementById('overlay-switch').getAttribute('aria-checked')==='false'`);
 await evaluate(`document.getElementById('overlay-switch').click();document.getElementById('resolution').value='2560x1440';document.getElementById('resolution').dispatchEvent(new Event('change',{bubbles:true}));document.querySelector('[data-fps="60"]').click()`);
 await check('resolution and FPS update settings summary',`window.__recordingDesign.state.resolution==='2560x1440'&&window.__recordingDesign.state.fps===60&&document.querySelector('.export-summary').textContent.includes('1440p')`);
 await evaluate(`document.getElementById('resolution').value='1920x1080';document.getElementById('resolution').dispatchEvent(new Event('change',{bubbles:true}));document.querySelector('[data-fps="30"]').click();document.querySelector('[data-action="start-export"]').click()`);
 await check('demo export begins with honest visible labeling',`window.__recordingDesign.state.page==='export'&&window.__recordingDesign.state.export.running&&document.querySelector('.demo-callout').textContent.includes('not an actual export')&&document.querySelector('.file-info-name').textContent.endsWith('.avi')`);
 const before=await evaluate('window.__recordingDesign.state.export.progress');await delay(850);
 await check('demo progress timer advances',`window.__recordingDesign.state.export.progress>${before}`);
 await evaluate(`document.querySelector('[data-action="pause-export"]').click()`);const paused=await evaluate('window.__recordingDesign.state.export.progress');await delay(750);
 await check('demo pause freezes illustrative progress',`window.__recordingDesign.state.export.paused&&window.__recordingDesign.state.export.progress===${paused}&&document.getElementById('progress-status').textContent==='Demo paused'`);
 await evaluate(`document.querySelector('[data-action="cancel-export"]').click();document.querySelector('[data-cancel-modal]').click()`);
 await check('cancel export confirmation can keep demo',`document.getElementById('modal-shade').hidden&&window.__recordingDesign.state.page==='export'`);
 await evaluate(`document.querySelector('[data-action="cancel-export"]').click();document.querySelector('[data-confirm="cancel-export"]').click()`);
 await check('confirm cancel returns to retained settings',`window.__recordingDesign.state.page==='settings'&&window.__recordingDesign.state.export.cancelled&&window.__recordingDesign.state.overlay`);
 await evaluate(`document.querySelector('[data-action="start-export"]').click();window.__recordingDesign.setDemoProgress(42)`);
 await screenshot('jello-recording-exporting.png');
 await evaluate(`window.__recordingDesign.setDemoProgress(100)`);
 await check('completion says no file was created',`document.querySelector('.demo-callout').textContent.includes('No file was created')&&window.__recordingDesign.state.export.done&&document.querySelector('[data-page="list"].primary')`);
 await evaluate(`window.__recordingDesign.go('list');document.querySelector('[data-record="forest"] [data-open-editor]').click()`);
 await check('editor is viewport fullscreen and background inert',`window.__recordingDesign.editorOpen&&document.getElementById('editor').getBoundingClientRect().width===innerWidth&&document.getElementById('editor').getBoundingClientRect().height===innerHeight&&document.getElementById('app').inert`);
 await check('kill timestamp links are seek actions',`document.querySelectorAll('.kill-event').length===7&&document.querySelectorAll('.kill-marker').length===7`);
 await evaluate(`document.querySelectorAll('.kill-event')[2].click()`);
 await check('kill event seeks precisely',`Math.abs(window.__recordingDesign.position-38.24)<.001&&document.getElementById('current-time').textContent==='00:38.240'`);
 await screenshot('jello-recording-editor.png');
 await evaluate(`document.querySelector('[data-editor="next-kill"]').click()`);
 await check('next circular kill control seeks next event',`Math.abs(window.__recordingDesign.position-56.21)<.001`);
 await evaluate(`document.querySelector('[data-editor="previous-kill"]').click()`);
 await check('previous circular kill control seeks previous event',`Math.abs(window.__recordingDesign.position-38.24)<.001`);
 await key('k','KeyK',75);
 await check('K hides kill markers and timestamp panel',`!window.__recordingDesign.showKills&&document.querySelector('.kill-panel').hidden&&document.getElementById('kill-markers').hidden&&document.getElementById('toggle-kills').getAttribute('aria-pressed')==='false'`);
 await key('k','KeyK',75);
 await check('K restores kill markers and timestamp panel',`window.__recordingDesign.showKills&&!document.querySelector('.kill-panel').hidden&&!document.getElementById('kill-markers').hidden`);
 await evaluate(`document.getElementById('seek').focus();document.getElementById('play-toggle').click()`);await delay(200);
 await check('play changes timeline timer over still artwork',`window.__recordingDesign.playing&&window.__recordingDesign.position>38.24`);
 await key(' ','Space',32);await check('Space pauses demo playback',`!window.__recordingDesign.playing`);
 await evaluate(`window.__recordingDesign.seek(20)`);await key('i','KeyI',73);await evaluate(`window.__recordingDesign.seek(80)`);await key('o','KeyO',79);
 await check('I and O set output range',`window.__recordingDesign.edit.in===20&&window.__recordingDesign.edit.out===80`);
 await evaluate(`window.__recordingDesign.seek(40)`);await key('s','KeyS',83);await evaluate(`window.__recordingDesign.seek(50)`);await key('Delete','Delete',46);
 await check('Split then Cut removes current segment',`window.__recordingDesign.edit.splits.includes(40)&&window.__recordingDesign.edit.removed.length===1&&window.__recordingDesign.edit.removed[0][0]===40&&window.__recordingDesign.edit.removed[0][1]===80`);
 await key('z','KeyZ',90,2);
 await check('Ctrl+Z restores cut segment',`window.__recordingDesign.edit.removed.length===0&&window.__recordingDesign.edit.splits.includes(40)`);
 await evaluate(`document.getElementById('speed').value='2';document.getElementById('speed').dispatchEvent(new Event('change',{bubbles:true}))`);
 await check('speed updates output duration',`window.__recordingDesign.edit.speed===2&&document.getElementById('editor-summary').textContent.includes('00:30.000')`);
 await evaluate(`document.querySelector('[data-editor="reset"]').click();document.querySelector('[data-cancel-modal]').click()`);
 await check('reset can be cancelled',`window.__recordingDesign.edit.speed===2&&document.getElementById('modal-shade').hidden`);
 await evaluate(`document.querySelector('[data-editor="reset"]').click();document.querySelector('[data-confirm="reset"]').click()`);
 await check('reset restores full range and is undoable',`window.__recordingDesign.edit.in===0&&window.__recordingDesign.edit.out===102.6&&window.__recordingDesign.edit.speed===1&&window.__recordingDesign.edit.splits.length===0&&!document.getElementById('undo').disabled`);
 await evaluate(`document.getElementById('undo').click();document.getElementById('hide-ui').click()`);
 await check('Hide UI leaves exactly Enable UI and Back',`window.__recordingDesign.uiHidden&&[...document.querySelectorAll('#editor button')].filter(e=>e.getClientRects().length&&getComputedStyle(e).visibility!=='hidden').map(e=>e.id).sort().join(',')==='editor-back,enable-ui'&&getComputedStyle(document.querySelector('.prototype-caption')).display==='none'&&!document.getElementById('toast').classList.contains('visible')`);
 await screenshot('jello-recording-editor-hidden.png');
 await evaluate(`document.getElementById('editor-back').focus();document.getElementById('editor-back').click()`);
 await check('Back asks confirmation even with UI hidden',`!document.getElementById('modal-shade').hidden&&document.querySelector('[role="dialog"]').textContent.includes('Leave the editor?')&&document.getElementById('editor').inert`);
 await screenshot('jello-recording-editor-confirm.png');
 await evaluate(`document.querySelector('[data-cancel-modal]').click()`);
 await check('Back cancellation preserves hidden UI and edit',`window.__recordingDesign.editorOpen&&window.__recordingDesign.uiHidden&&window.__recordingDesign.edit.speed===2&&document.activeElement.id==='editor-back'`);
 await key('h','KeyH',72);
 await check('H enables editor UI',`!window.__recordingDesign.uiHidden&&!document.getElementById('hide-ui').hidden&&document.getElementById('enable-ui').hidden`);
 await key('Escape','Escape',27);await evaluate(`document.querySelector('[data-confirm="discard-edit"]').click()`);
 await check('discard Back restores entry snapshot',`!window.__recordingDesign.editorOpen&&window.__recordingDesign.state.page==='list'&&window.__recordingDesign.edit.speed===1&&window.__recordingDesign.edit.in===12&&window.__recordingDesign.edit.out===95.4&&!document.getElementById('app').inert`);
 await evaluate(`document.querySelector('[data-record="forest"] [data-open-editor]').click();window.__recordingDesign.seek(15);document.querySelector('[data-editor="in"]').click();document.getElementById('editor-back').click();document.querySelector('[data-confirm="save-edit"]').click()`);
 await check('save Back retains edit and returns to library',`!window.__recordingDesign.editorOpen&&window.__recordingDesign.edit.in===15&&window.__recordingDesign.state.page==='list'`);
 await evaluate(`window.__recordingDesign.openEditor('forest');document.getElementById('use-edit').click()`);
 await check('Use edit opens export settings with current range',`window.__recordingDesign.state.page==='settings'&&!window.__recordingDesign.editorOpen&&document.querySelector('.source-meta').textContent.includes('01:20.400')`);
 await evaluate(`window.__recordingDesign.go('store')`);
 await check('Store reuses same shared shell and original art',`!!document.querySelector('.store-hero.art-0')&&document.querySelector('[data-page="store"].tab').getAttribute('aria-selected')==='true'&&getComputedStyle(document.querySelector('.sidebar')).width==='168px'`);
 await screenshot('jello-recording-store.png');
 await evaluate(`document.querySelector('[data-action="store-install"]').click()`);
 await check('Store installation is labeled local demo',`window.__recordingDesign.state.storeInstalled&&document.querySelector('[data-action="store-install"]').textContent.includes('demo')`);
 const responsive=[];
 for(const [width,height] of [[1920,1080],[1440,900],[1024,768],[760,900],[640,820],[390,844]]){
  await size(width,height);
  for(const page of ['list','settings','export','store']){
   await evaluate(`window.__recordingDesign.go('${page}')`);
   const value=await evaluate(`(()=>{const e=document.getElementById('app'),r=e.getBoundingClientRect();const c=document.getElementById('content');return {viewport:[innerWidth,innerHeight],page:window.__recordingDesign.state.page,window:[r.width,r.height],fits:r.left>=0&&r.right<=innerWidth+.5&&r.top>=0&&r.bottom<=innerHeight+.5,noHorizontalOverflow:document.documentElement.scrollWidth<=innerWidth,contentNoHorizontalOverflow:c.scrollWidth<=c.clientWidth+1,contentScroll:c.scrollHeight>c.clientHeight}})()`);
   responsive.push(value);if(!value.fits||!value.noHorizontalOverflow||!value.contentNoHorizontalOverflow)throw new Error('Responsive overflow: '+JSON.stringify(value));
  }
  await evaluate(`window.__recordingDesign.openEditor('forest')`);
  const editorFit=await evaluate(`(()=>{const e=document.getElementById('editor'),r=e.getBoundingClientRect();return {viewport:[innerWidth,innerHeight],page:'editor',fits:r.width===innerWidth&&r.height===innerHeight,noHorizontalOverflow:e.scrollWidth<=e.clientWidth,consoleVisible:document.querySelector('.editor-console').getBoundingClientRect().bottom<=innerHeight+.5}})()`);
  responsive.push(editorFit);if(!editorFit.fits||!editorFit.noHorizontalOverflow||!editorFit.consoleVisible)throw new Error('Editor responsive overflow: '+JSON.stringify(editorFit));
  if(width===390){await screenshot('jello-recording-mobile-editor.png');await evaluate(`document.getElementById('editor-back').click();document.querySelector('[data-confirm="discard-edit"]').click();window.__recordingDesign.go('list')`);await screenshot('jello-recording-mobile.png')}
  else await evaluate(`document.getElementById('editor-back').click();document.querySelector('[data-confirm="discard-edit"]').click()`);
 }
 checks.push({name:'four pages and fullscreen editor fit six responsive sizes',passed:true});
 await size(1440,900);await evaluate(`window.__recordingDesign.go('list')`);
 await key('/','Slash',191);
 await check('slash focuses library search',`document.activeElement.id==='search-input'`);
 await evaluate(`document.getElementById('search-input').blur();document.getElementById('tab-list').focus()`);await key('ArrowRight','ArrowRight',39);
 await check('tablist arrow navigation updates page and focus',`window.__recordingDesign.state.page==='settings'&&document.activeElement.id==='tab-settings'`);
 await evaluate(`document.querySelector('[data-action="guide"]').click();document.querySelector('.modal-actions button').focus()`);await key('Tab','Tab',9);
 await check('confirmation dialogs trap keyboard focus',`document.activeElement.classList.contains('modal-close')`);
 await key('Escape','Escape',27);
 await check('Escape closes modal and restores background',`document.getElementById('modal-shade').hidden&&!document.getElementById('app').inert`);
 await check('three embedded project fonts loaded',`document.fonts.check('300 16px Jello')&&document.fonts.check('500 16px Jello')&&document.fonts.check('400 16px JelloUI')`);
 await check('all four embedded original artwork assets decode',`Promise.all(['--art-0','--art-1','--art-2','--world'].map(name=>new Promise(resolve=>{const value=getComputedStyle(document.documentElement).getPropertyValue(name).trim();const image=new Image();image.onload=()=>resolve(image.naturalWidth===1600&&image.naturalHeight===900);image.onerror=()=>resolve(false);image.src=value.slice(5,-2)}))).then(v=>v.every(Boolean))`);
 const external=networkRequests.filter(url=>/^https?:/i.test(url));
 checks.push({name:'no HTTP or HTTPS requests from standalone deliverable',passed:external.length===0});if(external.length)throw new Error('External requests: '+JSON.stringify(external));
 checks.push({name:'no JavaScript runtime exceptions',passed:runtimeErrors.length===0});if(runtimeErrors.length)throw new Error(JSON.stringify(runtimeErrors));
 const report={checks,layout,responsive,runtimeErrors,externalRequests:external,networkDependencyCount:0,browser:'Microsoft Edge headless / CDP',screenshots:['jello-recording-list.png','jello-recording-settings.png','jello-recording-exporting.png','jello-recording-editor.png','jello-recording-store.png','jello-recording-editor-hidden.png','jello-recording-editor-confirm.png','jello-recording-mobile.png','jello-recording-mobile-editor.png'],notes:['All test artifacts and browser profile files are confined to design/recording/.','Original voxel artwork and project fonts are reused verbatim from the existing Content Store deliverable.','All recordings and player kill events are demo data; playback is a timer over still artwork; exports are simulations.','Default demo format aligns with silent AVI/MJPEG, source-bounded 720p/30 FPS. Larger choices are explicitly design exploration.']};
 await fs.writeFile(path.join(dir,'validation.json'),JSON.stringify(report,null,2)+'\n','utf8');console.log(JSON.stringify(report,null,2));
}finally{try{await call('Browser.close')}catch{}ws.close();await browserLog.close()}
