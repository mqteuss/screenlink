import assert from 'node:assert/strict';
import { mkdtempSync } from 'node:fs';
import { readFile, stat } from 'node:fs/promises';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { setTimeout as delay } from 'node:timers/promises';
import { app, BrowserWindow, ipcMain, session } from 'electron';

// Run after npm run build: electron scripts/test-glass-desktop-picker-focus.mjs
// Exercise the production bundle and preload. Never enumerate/capture the user's displays.
const root = fileURLToPath(new URL('../', import.meta.url));
const dist = path.join(root, 'dist');
const contentTypes = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.svg': 'image/svg+xml', '.wasm': 'application/wasm', '.png': 'image/png', '.woff2': 'font/woff2' };
const pickerChannel = 'screenlink:display-picker:state';
app.setPath('userData', mkdtempSync(path.join(tmpdir(), 'screenlink-picker-motion-')));
app.disableHardwareAcceleration();

const server = createServer(async (request, response) => {
  try {
    const pathname = new URL(request.url || '/', 'http://localhost').pathname;
    const file = path.resolve(dist, '.' + (pathname === '/' ? '/index.html' : decodeURIComponent(pathname)));
    if (!file.startsWith(path.resolve(dist) + path.sep) || !(await stat(file)).isFile()) throw Error();
    response.writeHead(200, {
      'Content-Type': contentTypes[path.extname(file)] || 'application/octet-stream',
      'Permissions-Policy': 'microphone=(), camera=(), display-capture=()',
      'Cache-Control': 'no-store'
    });
    response.end(await readFile(file));
  } catch {
    response.writeHead(404).end();
  }
});

let window;
let result = 1;
async function run() {
  try {
    await app.whenReady();
    await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
    const origin = 'http://127.0.0.1:' + server.address().port;
    const isolated = session.fromPartition('glass-picker-qa');
    isolated.webRequest.onBeforeRequest((details, callback) => {
      callback({ cancel: !(details.url.startsWith(origin + '/') || /^(data|blob):/.test(details.url)) });
    });
    isolated.setPermissionRequestHandler((_wc, _type, callback) => callback(false));
    window = new BrowserWindow({
      show: false, useContentSize: true, width: 1000, height: 740,
      webPreferences: { session: isolated, contextIsolation: true, sandbox: true, backgroundThrottling: false, preload: path.join(root, 'electron', 'preload.cjs') }
    });
    const wc = window.webContents;
    const evaluate = code => wc.executeJavaScript(code);
    async function wait(code, description) {
      const deadline = Date.now() + 5000;
      while (Date.now() < deadline) {
        if (await evaluate(code)) return;
        await delay(20);
      }
      throw Error(description);
    }
    function key(code, modifiers = []) {
      wc.sendInputEvent({ type: 'keyDown', keyCode: code, modifiers });
      wc.sendInputEvent({ type: 'keyUp', keyCode: code, modifiers });
    }
    let cancels = 0;
    let selections = 0;
    ipcMain.handle('screenlink:display-picker:cancel', () => {
      cancels++;
      wc.send(pickerChannel, { open: false });
      return true;
    });
    ipcMain.handle('screenlink:display-picker:choose', () => { selections++; return false; });
    ipcMain.handle('screenlink:tray:room-active', () => true);
    ipcMain.handle('screenlink:messages:list-conversations', () => []);
    ipcMain.handle('screenlink:profile:load', () => null);
    ipcMain.handle('screenlink:profile:save', () => true);
    ipcMain.handle('screenlink:update:get-state', () => ({ status: 'development', currentVersion: 'qa', canAutoUpdate: false, notice: false }));
    await window.loadURL(origin);
    await evaluate("localStorage.setItem('screenlink-onboarding-v1','complete')");
    await window.loadURL(origin);
    await wait("Boolean(document.querySelector('.sl-home-nav-button'))", 'App did not load');
    wc.debugger.attach('1.3');
    for (const mode of ['no-preference', 'reduce']) {
      await wc.debugger.sendCommand('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-reduced-motion', value: mode }] });
      await evaluate("document.querySelector('.sl-home-nav-button').focus()");
      wc.send(pickerChannel, {
        open: true, systemAudioAvailable: false,
        sources: [{ id: 'qa-screen', kind: 'screen', name: 'QA screen' }, { id: 'qa-window', kind: 'window', name: 'QA window' }]
      });
      await wait("document.activeElement?.matches('.desktop-display-source')", 'Initial focus outside picker (' + mode + ')');
      await evaluate("document.querySelectorAll('.desktop-display-picker-tabs button')[1].click()");
      await wait("document.querySelector('.desktop-display-source')?.textContent.includes('QA window')", 'Could not select window tab');
      await evaluate("document.querySelector('.desktop-display-picker-footer button').focus()");
      key('Tab');
      await wait("document.activeElement === document.querySelector('.desktop-display-picker button')", 'Forward Tab escaped');
      key('Tab', ['shift']);
      await wait("document.activeElement === document.querySelector('.desktop-display-picker-footer button')", 'Backward Tab escaped');
      key('Escape');
      await wait("!document.querySelector('.desktop-display-picker')", 'Escape did not close');
      await wait("document.activeElement === document.querySelector('.sl-home-nav-button')", 'Focus did not return to opener');
    }
    assert.equal(cancels, 2);
    assert.equal(selections, 0);
    wc.debugger.detach();
    console.log('PASS: source selection keyboard navigation, cancellation and return in both motion modes; no media access.');
    result = 0;
  } catch (error) {
    console.error(error);
  } finally {
    window?.destroy();
    server.close();
    app.exit(result);
  }
}
void run();
