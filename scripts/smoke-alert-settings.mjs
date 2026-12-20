// Launch with Electron, not Node. Real packaged front end + isolated profile, no account or OS notification.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { mkdtemp, readFile } from 'node:fs/promises';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { app, BrowserWindow, ipcMain, Menu, nativeImage, session } from 'electron';
import { EventEmitter } from 'node:events';
import { registerTrayResidence } from '../electron/tray-residence.mjs';
import { registerIncomingAlerts } from '../electron/incoming-alerts.mjs';
const root = fileURLToPath(new URL('../',import.meta.url));
const dist = path.join(root,'dist');
const profile = await mkdtemp(path.join(tmpdir(),'screenlink-alert-qa-'));
app.setPath('userData',profile);
app.whenReady().then(async()=>{
  let win, server, dispose, trayControl, exit=0;
  try {
    server = createServer(async(req,res)=>{
      try {
        const pathname = new URL(req.url,'http://localhost').pathname;
        if(pathname === '/health' || pathname === '/runtime-config'){
          res.writeHead(200,{'Content-Type':'application/json'}); res.end('{}'); return;
        }
        const name = path.resolve(dist,'.'+(pathname==='/'?'/index.html':pathname));
        if(!name.startsWith(dist+path.sep)){res.writeHead(404).end();return;}
        const bytes = await readFile(name);
        const types={'.html':'text/html','.js':'text/javascript','.css':'text/css','.svg':'image/svg+xml','.png':'image/png','.wasm':'application/wasm'};
        res.writeHead(200,{'Content-Type':types[path.extname(name)] || 'application/octet-stream',
          'Content-Security-Policy':"default-src 'self'; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; connect-src 'self'; object-src 'none'"});res.end(bytes);
      }catch{res.writeHead(404).end();}
    });
    await new Promise(ok=>server.listen(0,'127.0.0.1',ok));
    const origin='http://127.0.0.1:'+server.address().port;
    // The throwaway shell deliberately cannot reach real APIs, accounts or sign-in.
    session.defaultSession.webRequest.onBeforeRequest((d,cb)=>cb({cancel:!d.url.startsWith(origin+'/') && !d.url.startsWith('data:') && !d.url.startsWith('blob:')}));
    class NoToast { static isSupported(){return true;} constructor(){throw new Error('Unexpected native toast');} }
    win=new BrowserWindow({show:false,width:1440,height:900,webPreferences:{
      preload:path.join(root,'electron','preload.cjs'),sandbox:true,contextIsolation:true,nodeIntegration:false,backgroundThrottling:false}});
    dispose=registerIncomingAlerts({ipcMain,Notification:NoToast,getWindow:()=>win,isTrustedSender:e=>e.senderFrame.url.startsWith(origin+'/')});
    // Exercise the real renderer, preload, main-process handlers, preferences and icon decode
    // without showing a QA app in the owner's working tray or opening a native consent dialog.
    const simulatedTray = class extends EventEmitter {
      isDestroyed(){ return false; }
      setToolTip(){}
      setContextMenu(menu){ assert.equal(menu.items[0].label, 'Abrir ScreenLink'); assert.equal(menu.items[2].label,'Sair'); }
      destroy(){}
    };
    const controllerWindow = { webContents: win.webContents, isDestroyed: () => win.isDestroyed(), isVisible: () => true };
    trayControl = registerTrayResidence({
      app, ipcMain, Tray: simulatedTray, Menu,
      preferenceFile: path.join(profile,'screenlink-tray.json'),
      icon: () => nativeImage.createFromBuffer(readFileSync(path.join(dist,'icons','icon-192.png'))),
      getWindow: () => controllerWindow, isTrustedSender: e => e.senderFrame.url.startsWith(origin+'/'),
      confirmEnable: async () => true
    });
    ipcMain.handle('screenlink:profile:load',()=>null);
    ipcMain.handle('screenlink:messages:list-conversations',()=>[]);
    ipcMain.handle('screenlink:update:get-state',()=>({status:'development',currentVersion:'1.0.21',version:'',notice:false,canAutoUpdate:false}));
    const js=(code)=>win.webContents.executeJavaScript(code);
    const wait=async(code,label)=>{const until=Date.now()+12000;while(Date.now()<until){if(await js(code))return;await new Promise(r=>setTimeout(r,70));}
      throw Error(label+'; visible controls: '+await js("Array.from(document.querySelectorAll('button')).filter(e=>e.offsetWidth).map(e=>e.getAttribute('aria-label')||e.textContent.trim().slice(0,45)).slice(0,22).join('; ')"));};
    await win.loadURL(origin);
    await js("localStorage.setItem('screenlink-onboarding-v1','complete')");
    await win.loadURL(origin);
    const openSettings=async()=>{
      const settings = "document.querySelector('button[aria-label=\"Configurações\"]')";
      await wait("!!("+settings+")","Settings trigger not found"); await js("("+settings+").click()");
      const audio = "[...document.querySelectorAll('button')].find(e=>e.offsetWidth && e.textContent.includes('Áudio e voz'))";
      await wait("!!("+audio+")",'Audio menu not found');await js("("+audio+").click()");
    };
    await openSettings();
    const toggle="[...document.querySelectorAll('button[role=switch]')].find(e=>e.offsetWidth && e.textContent.includes('Notificações de mensagens e chamadas'))";
    await wait("!!("+toggle+") && !("+toggle+").disabled",'Notification switch unavailable');
    assert.equal(await js("("+toggle+").getAttribute('aria-checked')"),'false');
    await js("("+toggle+").click()");
    await wait("("+toggle+")?.getAttribute('aria-checked') === 'true' && localStorage.getItem('screenlink.incoming-alerts.v1')==='true'",'Opt-in did not persist');
    const keepInTray="[...document.querySelectorAll('button[role=switch]')].find(e=>e.offsetWidth && e.textContent.includes('Manter na bandeja ao fechar'))";
    await wait("("+keepInTray+")?.getAttribute('aria-checked') === 'false'",'Default-off tray preference missing');
    await js("("+keepInTray+").click()");
    await wait("("+keepInTray+")?.getAttribute('aria-checked') === 'true'",'Tray preference could not be enabled');
    assert.equal(JSON.parse(await readFile(path.join(profile,'screenlink-tray.json'),'utf8')).keepInTray,true);
    await win.loadURL(origin); await openSettings();
    await wait("("+keepInTray+")?.getAttribute('aria-checked') === 'true'",'Reload lost tray preference');
    await js("("+keepInTray+").click()");
    await wait("("+keepInTray+")?.getAttribute('aria-checked') === 'false'",'Tray preference could not be disabled');
    assert.equal(JSON.parse(await readFile(path.join(profile,'screenlink-tray.json'),'utf8')).keepInTray,false);
    await wait("("+toggle+")?.getAttribute('aria-checked')==='true'",'Reload lost opt-in');
    await js("("+toggle+").click()");
    await wait("("+toggle+")?.getAttribute('aria-checked')==='false' && localStorage.getItem('screenlink.incoming-alerts.v1')==='false'",'Opt-out did not persist');
    console.log('PASS Electron: real dist → Configurações → Áudio e voz, default off, opt-in, reload, opt-out; IPC on trusted top frame. Tray preference and real menu/icon verified with isolated storage and mocked tray/confirmation. No OS toast posted.');
  }catch(e){exit=1;console.error(e);}finally{trayControl?.dispose();dispose?.();win?.destroy();server?.close();app.exit(exit);}
}).catch(e=>{console.error(e);app.exit(1);});
