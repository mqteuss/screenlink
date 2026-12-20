import { app } from 'electron';
import assert from 'node:assert/strict';
import { mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { registerAutoUpdates } from '../electron/update-manager.mjs';

// Drive the same IPC entries that Settings calls, without touching the installed app or downloading anything.
app.setPath('userData', mkdtempSync(join(tmpdir(), 'sl-update-contract-')));
void app.whenReady().then(async () => {
try {
  const handlers = new Map();
  process.env.PORTABLE_EXECUTABLE_FILE = 'ScreenLink-Portable-test.exe';
  const manager = registerAutoUpdates({
    ipcMain: { handle: (channel, fn) => handlers.set(channel, fn), removeHandler: channel => handlers.delete(channel) },
    app: { isPackaged: true, getVersion: () => '1.0.21' }, isTrustedSender: e => e === 'settings',
    getMainWindow: () => null
  });
  const capsule = tag => ({ tag_name: 'v' + tag, draft: false, prerelease: false, assets: [{
    name: 'ScreenLink-Portable-x64.exe', size: 55,
    browser_download_url: 'https://github.com/mqteuss/screenlink/releases/download/v' + tag + '/ScreenLink-Portable-x64.exe'
  }] });
  const calls = [];
  let reply = capsule('1.0.21');
  globalThis.fetch = async url => {
    calls.push(url);
    if (!reply) throw new TypeError('offline');
    return { ok: true, json: async () => reply };
  };
  const state = () => handlers.get('screenlink:update:get-state')('settings');
  const check = () => handlers.get('screenlink:update:check')('settings');
  assert.equal(state().status, 'portable');
  const pending = check();
  assert.equal(state().status, 'checking');
  assert.equal((await pending).status, 'current');
  assert.equal(state().version, '');
  reply = capsule('1.0.22');
  assert.equal((await check()).status, 'available');
  assert.equal(state().canAutoUpdate, false);
  assert.equal(state().version, '1.0.22');
  reply = null;
  assert.equal((await check()).status, 'error');
  assert.equal(state().version, '');
  assert.equal(calls.length, 3);
  assert.ok(calls.every(url => url === 'https://api.github.com/repos/mqteuss/screenlink/releases/latest'));
  manager.dispose();
  console.log('Portable Settings IPC: checking/current/available/error; three manifest requests and zero executable downloads.');
  app.exit(0);
} catch (error) {
  console.error(error);
  app.exit(1);
}

});
