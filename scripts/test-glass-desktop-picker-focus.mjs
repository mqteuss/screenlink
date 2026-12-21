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
    let blockedSignaling = 0;
    isolated.webRequest.onBeforeRequest((details, callback) => {
      if (/^wss?:/.test(details.url)) blockedSignaling++;
      callback({ cancel: !(details.url.startsWith(origin + '/') || /^(data|blob):/.test(details.url)) });
    });
    isolated.setPermissionRequestHandler((_wc, _type, callback) => callback(false));
    window = new BrowserWindow({
      show: false, useContentSize: true, width: 1400, height: 820,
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
    await wait("document.querySelector('.onboarding-dialog')?.classList.contains('is-open') && document.querySelector('.onboarding-counter')?.textContent.trim().startsWith('01')", 'First-run tutorial missing');
    await wait("Boolean(document.activeElement?.closest('.onboarding-dialog'))", 'First-run dialog failed to focus');
    key('Right');
    await wait("document.querySelector('.onboarding-counter')?.textContent.trim().startsWith('02')", 'Tutorial did not advance through key');
    assert(await evaluate("Boolean(document.querySelector('.preview-call-actions')) && !document.querySelector('.preview-fab-stack')"));
    key('Left');
    await wait("document.querySelector('.onboarding-counter')?.textContent.trim().startsWith('01')", 'Tutorial could not go back');
    key('Escape');
    await wait("!document.querySelector('.onboarding-dialog')", 'First-run dialog did not exit');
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
    await wc.debugger.sendCommand('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-reduced-motion', value: 'no-preference' }] });
    await evaluate("document.querySelector('.sl-home-nav-button').focus()");
    key('/', ['control']);
    await wait("document.activeElement?.matches('.sl-shortcuts-modal button') && document.querySelector('.sl-shortcuts-modal')?.classList.contains('is-open')", 'Shortcut sheet did not open/focus');
    key('Tab');
    await wait("document.activeElement?.matches('.sl-shortcuts-modal button')", 'Shortcut sheet focus escaped');
    key('Escape');
    // While visible pixels animate out, the surface must already be unusable.
    await wait("Boolean(document.querySelector('.sl-shortcuts-backdrop[inert]') || !document.querySelector('.sl-shortcuts-backdrop'))", 'Closing shortcut sheet still active');
    key('/', ['control']);
    await wait("document.activeElement?.matches('.sl-shortcuts-modal button') && document.querySelector('.sl-shortcuts-modal')?.classList.contains('is-open')", 'Could not reopen shortcut sheet during exit');
    key('Escape');
    await wait("!document.querySelector('.sl-shortcuts-modal') && document.activeElement?.matches('.sl-home-nav-button')", 'Shortcut sheet failed to restore focus');

    // Synthetic app room UI only. The fixture disallows all WebSocket and media requests.
    await evaluate("document.querySelectorAll('.sl-home-nav-button')[1].click()");
    await wait("Boolean(document.querySelector('.sl-desktop-call-actions .sl-join-call'))", 'Missing desktop join action');
    await evaluate("document.querySelector('.sl-join-call').click()");
    await wait("document.activeElement?.matches('.sl-join-modal input')", 'Join field did not receive focus');
    key('Escape');
    await wait("!document.querySelector('.sl-join-modal') && document.activeElement?.matches('.sl-join-call')", 'Join action did not regain focus');
    await evaluate("document.querySelector('.sl-create-call').click()");
    await wait("Boolean(document.querySelector('.view-room .topbar-nav-btn[title=\"Participantes e convite\"]'))", 'Synthetic room did not show invite drawer');
    await evaluate("document.querySelector('.topbar-sidebar-toggle.is-active')?.click()");
    await wait("!document.querySelector('.sl-sidebar')", 'Conversation list did not close');
    key('K', ['control']);
    await wait("document.activeElement?.matches('.sl-sidebar input[type=search]')", 'Ctrl+K failed to open and focus search');
    await evaluate("document.activeElement.blur()");
    await evaluate("document.querySelector('.sl-sidebar-brand').click()");
    assert(await evaluate("Boolean(document.querySelector('.view-room')) && !document.querySelector('.sl-create-call')"), 'Calls navigation should preserve the ongoing room');
    for (const width of [920, 1150, 1440]) {
      window.setContentSize(width, 620);
      await wait(`innerWidth === ${width} && document.querySelector('.app-topbar').classList.contains('is-compact') === ${width < 1440}`, 'Bar did not adapt to sidebar');
      const fits = await evaluate(`(() => {
        const rect = selector => document.querySelector(selector).getBoundingClientRect();
        return rect('.topbar-call-cluster').right <= rect('.topbar-nav').left &&
          rect('.topbar-profile-btn').right <= innerWidth &&
          rect('.topbar-brand').right <= rect('.topbar-call-cluster').left;
      })()`);
      assert(fits, 'Overlapping call controls at width ' + width);
    }
    await evaluate("document.querySelector('.topbar-nav-btn[title=\"Participantes e convite\"]').click()");
    await wait("Boolean([...document.querySelectorAll('.invite-actions button')].find(b => b.textContent.includes('QR Code')))", 'No invite QR');
    await evaluate("const qrOpener = [...document.querySelectorAll('.invite-actions button')].find(b => b.textContent.includes('QR Code')); qrOpener.focus(); qrOpener.click()");
    await wait("Boolean(document.activeElement?.matches('.qr-modal button') && document.querySelector('.qr-modal img'))", 'QR dialog did not focus or render');
    await wait("Boolean(document.querySelector('.qr-modal')?.style.getPropertyValue('--sl-qr-origin'))", 'QR opener was not used as motion source');
    key('Tab', ['shift']);
    await wait("document.activeElement?.matches('.qr-modal button')", 'QR backward Tab escaped');
    key('Escape');
    await wait("!document.querySelector('.qr-modal') && document.activeElement?.matches('.invite-actions button')", 'QR focus did not return');

    await wc.debugger.sendCommand('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-reduced-motion', value: 'reduce' }] });
    await evaluate("document.activeElement.click()");
    await wait("document.activeElement?.matches('.qr-modal button')", 'Reduced-motion QR did not receive focus');
    assert.equal(await evaluate("document.querySelector('.qr-modal').style.getPropertyValue('--sl-qr-origin')"), '');
    assert(await evaluate("getComputedStyle(document.querySelector('.qr-modal')).transitionDuration.split(',').every(value => parseFloat(value) < .001)"));
    key('Escape');
    await wait("!document.querySelector('.qr-modal') && document.activeElement?.matches('.invite-actions button')", 'Reduced-motion QR did not close');
    assert(blockedSignaling > 0, 'Synthetic room never exercised isolated signaling');
    assert(!await evaluate("Boolean(document.querySelector('.stage-voice-grid'))"), 'Synthetic room unexpectedly connected');
    assert.equal(cancels, 2);
    assert.equal(selections, 0);
    wc.debugger.detach();
    console.log('PASS: first-run tutorial, source selection, keyboard shortcuts and QR focus/return with isolated synthetic data; no media access.');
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
