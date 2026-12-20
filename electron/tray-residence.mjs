import { readFileSync, writeFileSync, renameSync, rmSync } from 'node:fs';

const GET = 'screenlink:tray:get';
const SET = 'screenlink:tray:set';
const ROOM = 'screenlink:tray:room-active';

function readEnabled(file) {
  try { return JSON.parse(readFileSync(file, 'utf8'))?.keepInTray === true; }
  catch { return false; }
}
function writeEnabled(file, enabled) {
  const temp = file + '.' + process.pid + '.tmp';
  try {
    writeFileSync(temp, JSON.stringify({ keepInTray: enabled }) + '\n', 'utf8');
    renameSync(temp, file);
  } finally {
    try { rmSync(temp, { force: true }); } catch { /* cleanup best effort */ }
  }
}

export function restoreScreenLink(win) {
  if (!win || win.isDestroyed()) return;
  if (win.isMinimized()) win.restore();
  win.show();
  win.focus();
}

// A resident process is opt-in. This setting does not create startup entries or register push.
export function registerTrayResidence({ app, nativeUpdater, ipcMain, Tray, Menu, icon, getWindow, isTrustedSender,
  preferenceFile, confirmEnable, onResidentIdle = () => {}, isSupported = process.platform === 'win32' }) {
  let enabled = false, quitting = false, tray = null, pending = false;
  let hidden = false, roomActive = false;
  const syncPower = () => onResidentIdle(hidden && !roomActive);
  const windowShown = () => { hidden = false; syncPower(); };
  const windowNavigated = () => { roomActive = false; syncPower(); };
  const state = (outcome = 'ok') => ({ supported: isSupported, enabled, outcome });
  const restore = () => restoreScreenLink(getWindow());
  const beginQuit = () => { quitting = true; };
  const trusted = event => {
    const win = getWindow();
    return win && !win.isDestroyed() && event.sender === win.webContents &&
      event.senderFrame === win.webContents.mainFrame && isTrustedSender(event);
  };
  function disposeTray() {
    if (tray && !tray.isDestroyed()) tray.destroy();
    tray = null;
  }
  function ensureTray() {
    if (tray && !tray.isDestroyed()) return true;
    try {
      const image = icon();
      if (!image || image.isEmpty()) return false;
      tray = new Tray(image);
      tray.setToolTip('ScreenLink');
      tray.setContextMenu(Menu.buildFromTemplate([
        { label: 'Abrir ScreenLink', click: restore },
        { type: 'separator' },
        { label: 'Sair', click: () => { beginQuit(); app.quit(); } }
      ]));
      tray.on('click', restore);
      return true;
    } catch {
      disposeTray();
      return false;
    }
  }
  const beforeClose = (event, win) => {
    if (!enabled || quitting || !ensureTray()) return;
    // Hide the same BrowserWindow (and WebRTC session), never reopen the page.
    event.preventDefault();
    hidden = true;
    syncPower();
    win.hide();
  };

  if (isSupported && readEnabled(preferenceFile)) enabled = ensureTray();
  app.on('before-quit', beginQuit);
  nativeUpdater?.on('before-quit-for-update', beginQuit);

  ipcMain.handle(GET, event => trusted(event) ? state() : { supported: false, enabled: false, outcome: 'unavailable' });
  ipcMain.handle(ROOM, (event, active) => {
    if (!trusted(event) || typeof active !== 'boolean' || !isSupported || quitting) return;
    roomActive = active;
    syncPower();
  });
  ipcMain.handle(SET, async (event, next) => {
    if (!trusted(event) || !isSupported || typeof next !== 'boolean' || quitting) return state('unavailable');
    if (pending) return state('busy');
    if (enabled === next) return state();
    pending = true;
    try {
      if (next) {
        const win = getWindow();
        if (!win.isVisible() || !await confirmEnable(win)) return state('cancelled');
        if (!trusted(event) || quitting) return state('unavailable');
        if (!ensureTray()) return state('error');
      }
      try { writeEnabled(preferenceFile, next); }
      catch {
        if (next) disposeTray();
        return state('error');
      }
      enabled = next;
      if (!enabled) {
        const win = getWindow();
        if (win && !win.isVisible()) restore();
        disposeTray();
      }
      return state();
    } finally { pending = false; }
  });

  return {
    beforeClose,
    beginQuit,
    windowShown,
    windowNavigated,
    dispose() {
      app.removeListener('before-quit', beginQuit);
      nativeUpdater?.removeListener('before-quit-for-update', beginQuit);
      ipcMain.removeHandler(GET);
      ipcMain.removeHandler(SET);
      ipcMain.removeHandler(ROOM);
      disposeTray();
    }
  };
}
