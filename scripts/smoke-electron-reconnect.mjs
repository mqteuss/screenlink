// Run with the installed Electron binary after npm run build (not plain Node).
// Two real Chromium clients against a disposable localhost room; microphones are synthetic.
import assert from 'node:assert/strict';
import { app, BrowserWindow, session } from 'electron';
import { createServer } from 'node:net';
import { mkdtempSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';

app.setPath('userData', mkdtempSync(path.join(os.tmpdir(), 'sl-electron-reconnect-')));
app.commandLine.appendSwitch('disable-background-networking');
app.commandLine.appendSwitch('use-fake-device-for-media-stream');
app.commandLine.appendSwitch('use-fake-ui-for-media-stream');

const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
const waitFor = async (work, label, budget = 25_000) => {
  const end = Date.now() + budget;
  let last;
  while (Date.now() < end) {
    try { last = await work(); if (last) return last; } catch (error) { last = String(error); }
    await delay(100);
  }
  throw Error(label + ': ' + String(last));
};
const run = (window, code) => window.webContents.executeJavaScript(code);
const init = () => {
  if (window.fixturePrimed || location.protocol !== 'http:') return;
  window.fixturePrimed = true;
  try {
    localStorage.setItem('screenlink-onboarding-v1', 'complete');
    localStorage.setItem('screenlink-interface-motion-v1', 'false');
  } catch {}

  window.rtcRecords = [];
  window.readyEvents = [];
  window.sentOffers = 0;
  window.firstOfferRestarts = 0;
  window.RTCPeerConnection = new Proxy(window.RTCPeerConnection, {
    construct(Target, args) {
      // Avoid a dependency on STUN/DNS: two local peers should connect using host candidates.
      const pc = new Target({ ...args[0], iceServers: [] });
      const createOffer = pc.createOffer.bind(pc);
      pc.createOffer = options => {
        if (!pc.currentLocalDescription && options?.iceRestart) window.firstOfferRestarts++;
        return createOffer(options);
      };
      window.rtcRecords.push(pc);
      return pc;
    }
  });
  window.WebSocket = new Proxy(window.WebSocket, {
    construct(Target, args) {
      const ws = new Target(...args);
      const send = ws.send.bind(ws);
      ws.send = payload => {
        const note = JSON.parse(payload);
        if (note.type === 'peer-signal' && note.kind === 'offer') window.sentOffers++;
        if (note.type === 'peer-signal' && note.kind === 'answer' && window.dropOneAnswer) {
          window.dropOneAnswer = false;
          window.answerWasDropped = true;
          return;
        }
        return send(payload);
      };
      ws.addEventListener('message', event => {
        const message = JSON.parse(event.data);
        if (message.type === 'room-ready') window.readyEvents.push({ id: message.selfId, resumed: !!message.resumed, code: message.joinCode });
      });
      return ws;
    }
  });
  window.callDiagnostic = () => ({
    offers: window.sentOffers, dropped: !!window.answerWasDropped,
    peerStates: window.rtcRecords.map(pc => ({ connection: pc.connectionState, ice: pc.iceConnectionState,
      gather: pc.iceGatheringState, signaling: pc.signalingState, remote: pc.remoteDescription?.type,
      senders: pc.getSenders().map(sender=>sender.track?.kind || null) })),
    label: document.querySelector('.topbar-connection-pill')?.textContent,
    mic: document.querySelector('.host-call-dock [data-label="Microfone"]')?.getAttribute('aria-label'),
    alert: document.querySelector('.call-error-toast')?.textContent
  });
  window.sampleAudio = async () => {
    const pc = window.rtcRecords.findLast(item => item.connectionState === 'connected');
    if (!pc) return null;
    const stats = [...(await pc.getStats()).values()];
    const audio = stats.find(row => row.type === 'inbound-rtp' && row.kind === 'audio' && row.packetsReceived > 0);
    return audio && { packets: audio.packetsReceived, ssrc: audio.ssrc };
  };
};
const windows = [];
app.whenReady().then(async () => {
try {
  const probe = createServer();
  await new Promise(resolve => probe.listen(0, '127.0.0.1', resolve));
  const port = probe.address().port;
  await new Promise(resolve => probe.close(resolve));
  const origin = 'http://127.0.0.1:' + port;
  process.env.HOST = '127.0.0.1';
  process.env.PORT = String(port);
  process.env.PUBLIC_ORIGIN = origin;
  process.env.PARTICIPANT_RECONNECT_GRACE_MS = '12000';
  await import('../server.mjs');
  await delay(150); // The server binds asynchronously after its module is evaluated.
  const open = async name => {
    console.log('Opening local fixture renderer:', name);
    const context = session.fromPartition(name);
    context.webRequest.onBeforeRequest((req, done) => done({
      cancel: !(req.url.startsWith(origin + '/') || req.url.startsWith('ws://127.0.0.1:' + port + '/') ||
        req.url.startsWith('blob:') || req.url.startsWith('data:'))
    }));
    context.setPermissionCheckHandler((_, permission, source) =>
      permission === 'media' && source === origin);
    context.setPermissionRequestHandler((wc, permission, done) =>
      done(permission === 'media' && wc?.getURL().startsWith(origin + '/')));
    const win = new BrowserWindow({ show: false, width: 1280, height: 800, webPreferences: {
      session: context, sandbox: true, contextIsolation: true, backgroundThrottling: false
    }});
    windows.push(win);
    win.webContents.on('console-message', event => { if (event.level === 'error') console.error('Renderer:', event.message); });
    await win.loadURL(origin + '/health');
    win.webContents.debugger.attach('1.3');
    await win.webContents.debugger.sendCommand('Page.enable');
    await win.webContents.debugger.sendCommand('Page.addScriptToEvaluateOnNewDocument', {
      source: '(' + init.toString() + ')()'
    });
    console.log('Navigating:', name);
    await win.loadURL(origin);
    await run(win, '(' + init.toString() + ')()');
    assert.equal(await run(win, 'typeof window.readyEvents'), 'object');
    console.log('Loaded:', name);
    return win;
  };
  const host = await open('reconnect-host');
  await waitFor(() => run(host, '!!document.querySelector(".sl-fab-main")'), 'Host Calls CTA');
  await run(host, 'document.querySelector(".sl-fab-main").click()');
  await waitFor(() => run(host, '!document.querySelector(".sl-fab-actions").inert'), 'Host new-call actions');
  await run(host, 'document.querySelector(".sl-fab-action.is-first").click()');
  const code = await waitFor(() => run(host, 'window.readyEvents?.[0]?.code'), 'Room code');
  assert.match(code, /^[A-Z2-9]{6,8}$/);
  const dropFirst = process.env.SCREENLINK_QA_KEEP_FIRST_ANSWER !== '1';
  if (dropFirst) await run(host, 'window.dropOneAnswer = true; true');
  const guest = await open('reconnect-guest');
  await waitFor(() => run(guest, '!!document.querySelector(".sl-fab-main")'), 'Guest Calls CTA');
  await run(guest, 'document.querySelector(".sl-fab-main").click()');
  await waitFor(() => run(guest, '!document.querySelector(".sl-fab-actions").inert'), 'Guest join actions');
  await run(guest, 'document.querySelector(".sl-fab-action.is-second").click()');
  await waitFor(() => run(guest, '!!document.querySelector(".sl-join-modal input")'), 'Code form');
  await run(guest, `(() => {
    const input=document.querySelector('.sl-join-modal input');
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(input, ${JSON.stringify(code)});
    input.dispatchEvent(new Event('input',{bubbles:true}));
  })()`);
  await waitFor(() => run(guest, '!document.querySelector(".sl-join-modal button[type=submit]").disabled'), 'Valid code submit');
  await run(guest, 'document.querySelector(".sl-join-modal button[type=submit]").click()');
  console.log('Guest submitted room code');
  const id = await waitFor(() => run(guest, 'window.readyEvents?.[0]?.id'), 'Guest room-ready');
  console.log('Guest admitted');
  const audioOnBoth = async () => {
    const first = await Promise.all([host,guest].map(w => run(w, 'sampleAudio()')));
    if (first.some(value => !value)) return false;
    await delay(350);
    const last = await Promise.all([host,guest].map(w => run(w, 'sampleAudio()')));
    return last.every((value,i) => value?.packets > first[i].packets) ? { first, last } : false;
  };
  const initial = await waitFor(audioOnBoth, 'Two-way RTP after dropping the first answer').catch(async error => {
    console.error(JSON.stringify(await Promise.all([host,guest].map(w => run(w, 'callDiagnostic()')))));
    throw error;
  });
  if (dropFirst) {
    assert.equal(await run(host, 'answerWasDropped'), true, 'Host sent an answer that the fixture intentionally lost');
    assert.ok(await run(guest, 'sentOffers >= 2'), 'Guest produced a replacement offer without leaving');
    assert.equal(await run(guest, 'firstOfferRestarts'), 0, 'A replacement peer must start with its own fresh ICE credentials');
  }
  console.log('Measured RTP received on both local renderers before reload');
  host.setContentSize(920, 620);
  await waitFor(() => run(host, 'innerWidth === 920 && !!document.querySelector(".chat-composer textarea:not(:disabled)")'), 'Narrow room composer');
  assert(await run(host, `(() => {
    const rect = selector => document.querySelector('.chat-composer' + selector).getBoundingClientRect();
    const box = rect(''), emoji = rect(' .emoji-picker-anchor button'), text = rect(' textarea'), send = rect(' button[type=submit]');
    return box.left <= emoji.left && emoji.right <= text.left && text.width > 0 &&
      text.right <= send.left && send.right <= box.right && box.right <= innerWidth;
  })()`), 'Room controls must fit in the composer with both panels open');
  await run(host, 'document.querySelector(".chat-composer textarea").focus()');
  await host.webContents.insertText('Teste local de envio no chat');
  await waitFor(() => run(host, '!!document.querySelector(".chat-composer button[type=submit]:enabled")'), 'Send button ready');
  await run(host, 'document.querySelector(".chat-composer button[type=submit]").click()');
  await waitFor(() => run(guest, 'document.querySelector(".chat-log")?.innerText.includes("Teste local de envio no chat")'), 'Room chat delivered');
  // This kills the guest renderer's socket and peer but preserves the tab's resume credential.
  // It is a normal reload, not a mobile airplane, TURN, or connectivity benchmark.
  await guest.webContents.debugger.sendCommand('Page.reload', { scriptToEvaluateOnLoad: '(' + init.toString() + ')()' });
  const resumed = await waitFor(() => run(guest, 'window.readyEvents?.[0]'), 'Guest automatic resume');
  assert.equal(resumed.id, id, 'Guest identity must survive resume');
  assert.equal(resumed.resumed, true, 'The server must confirm actual resumption');
  // Reload creates a new document and destroys its local tracks (not just radio down/up).
  // Respect the application's muted-by-default policy on restored browser navigation.
  await waitFor(() => run(guest, `!!document.querySelector('.host-call-dock button[aria-label="Ativar microfone"]')`),
    'Microphone control after reload');
  await run(guest, `document.querySelector('.host-call-dock button[aria-label="Ativar microfone"]').click()`);
  const after = await waitFor(audioOnBoth, 'Two-way RTP after resume').catch(async error => {
    console.error(JSON.stringify(await Promise.all([host,guest].map(w => run(w, 'callDiagnostic()')))));
    throw error;
  });
  assert.notEqual(after.last[0].ssrc, initial.last[0].ssrc, 'Host received the replacement guest audio producer');
  console.log('PASS advancing two-way RTP ' + (dropFirst ? 'after one lost answer and ' : '') + 'after guest reload; confirmed same-participant resume');
  console.log(JSON.stringify({ initial: initial.first.map((row,i)=>initial.last[i].packets-row.packets), after: after.first.map((row,i)=>after.last[i].packets-row.packets) }));
  for (const win of windows) win.destroy();
  app.exit(0);
} catch (error) {
  console.error(error);
  for (const win of windows) if (!win.isDestroyed()) win.destroy();
  app.exit(1);
}
});
