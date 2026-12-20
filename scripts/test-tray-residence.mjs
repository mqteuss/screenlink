import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';
import { mkdtempSync, readFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { registerTrayResidence } from '../electron/tray-residence.mjs';

const directory = mkdtempSync(path.join(os.tmpdir(), 'screenlink-tray-test-'));
const preferenceFile = path.join(directory, 'tray.json');
const routes = new Map(), trays = [];
let allow = true, available = true, idle;
const app = new EventEmitter(), nativeUpdater = new EventEmitter();
const frame = {};
const win = {
  webContents: { mainFrame: frame }, visible: true, destroyed: false, minimized: false,
  isVisible() { return this.visible; }, isDestroyed() { return this.destroyed; },
  isMinimized() { return this.minimized; }, restore() { this.minimized = false; },
  hide() { this.visible = false; }, show() { this.visible = true; }, focus() { this.focused = true; }
};
const event = { sender: win.webContents, senderFrame: frame };
const ipcMain = { handle: (k, v) => routes.set(k,v), removeHandler: k => routes.delete(k) };
class Tray extends EventEmitter {
  destroy() { this.destroyed = true; }
  isDestroyed() { return this.destroyed; }
  setToolTip(value) { this.tooltip = value; }
  setContextMenu(menu) { this.menu = menu; }
  constructor() { super(); trays.push(this); }
}
const connect = () => registerTrayResidence({
  app, nativeUpdater, ipcMain, Tray, Menu: { buildFromTemplate: v => v }, icon: () => ({ isEmpty: () => !available }),
  getWindow: () => win, isTrustedSender: e => e === event, preferenceFile, confirmEnable: async () => allow,
  onResidentIdle: value => { idle = value; }, isSupported: true
});
const clickClose = ctrl => {
  let prevented = false;
  ctrl.beforeClose({ preventDefault: () => { prevented = true; } }, win);
  return prevented;
};
const get = () => routes.get('screenlink:tray:get')(event);
const set = value => routes.get('screenlink:tray:set')(event, value);
app.quit = () => {
  app.emit('before-quit');
  assert.equal(clickClose(ctrl), false);
  app.didQuit = true;
};
let ctrl = connect();
assert.equal(get().enabled, false); assert.equal(trays.length, 0); assert.equal(clickClose(ctrl), false);
assert.equal((await set('true')).outcome, 'unavailable');
assert.equal((await routes.get('screenlink:tray:set')({ ...event, senderFrame: {} }, true)).outcome, 'unavailable');
allow = false;
assert.equal((await set(true)).outcome, 'cancelled'); assert.equal(get().enabled, false);
allow = true; available = false;
assert.equal((await set(true)).outcome, 'error'); assert.equal(clickClose(ctrl), false);
available = true;
assert.equal((await set(true)).enabled, true); assert.equal(trays.length, 1);
assert.deepEqual(JSON.parse(readFileSync(preferenceFile, 'utf8')), { keepInTray: true });
assert.equal(clickClose(ctrl), true); assert(!win.isVisible()); assert.equal(idle,true);
routes.get('screenlink:tray:room-active')(event,true); assert.equal(idle,false);
routes.get('screenlink:tray:room-active')(event,false); assert.equal(idle,true);
trays.at(-1).emit('click'); ctrl.windowShown(); assert(win.visible && win.focused); assert.equal(idle,false);
win.minimized = true;
trays.at(-1).menu[0].click(); assert(!win.minimized);
trays.at(-1).menu[2].click(); assert(app.didQuit);
ctrl.dispose();
ctrl = connect(); assert(get().enabled); assert(clickClose(ctrl));
win.show(); nativeUpdater.emit('before-quit-for-update'); assert.equal(clickClose(ctrl), false);
ctrl.dispose();
ctrl = connect();
assert.equal((await set(false)).enabled, false); assert(trays.at(-1).destroyed);
assert.deepEqual(JSON.parse(readFileSync(preferenceFile, 'utf8')), { keepInTray: false });
assert.equal(clickClose(ctrl), false); ctrl.dispose(); assert.equal(routes.size,0);
console.log('PASS Windows resident mode: default off, explicit consent, frame trust, tray failure leaves normal close, hide/restore same window, Sair, updater bypass, persisted restart/disable.');
