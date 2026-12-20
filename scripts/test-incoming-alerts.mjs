import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { EventEmitter } from 'node:events';
import ts from 'typescript';
import { registerIncomingAlerts } from '../electron/incoming-alerts.mjs';

const source = async file => {
  const code = ts.transpile(await readFile(new URL('../src/' + file, import.meta.url), 'utf8'), {
    module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022
  });
  return import('data:text/javascript;base64,' + Buffer.from(code).toString('base64'));
};
const alerts = await source('incomingAlerts.ts');
const values = new Map();
const localStorage = { getItem: k => values.get(k) ?? null, setItem: (k,v) => values.set(k, v) };
const notifications = [];
class FakeNotification extends EventEmitter {
  static permission = 'default';
  static supported = true;
  static requests = 0;
  static isSupported() { return this.supported; }
  static async requestPermission() { this.requests++; return this.permission = 'granted'; }
  constructor(title, options) { super(); this.options = options || title; this.title = title; notifications.push(this); }
  show() { this.shown = true; }
  close() { this.closed = true; this.emit('close'); this.onclose?.(); }
}
let focused = false;
globalThis.window = { isSecureContext: true, Notification: FakeNotification, focus: () => { focused = true; } };
globalThis.Notification = FakeNotification;
Object.defineProperty(globalThis, 'localStorage', { value: localStorage, configurable: true });
globalThis.document = { visibilityState: 'visible', hasFocus: () => focused };
const n = 1_000_000;
assert(alerts.freshIncoming(n-30_000,n)); assert(!alerts.freshIncoming(n-120_001,n));
assert(!alerts.freshIncoming(n+70_000,n)); assert(!alerts.freshInvite('invalid', 'invalid', n));
assert(!alerts.freshInvite(new Date(n-300).toISOString(),new Date(n-10).toISOString(),n));
assert(alerts.freshInvite(new Date(n-300).toISOString(),new Date(n+500).toISOString(),n));
assert.equal(await alerts.alertPermission(), 'default'); assert.equal(FakeNotification.requests,0);
assert.equal(await alerts.alertPermission(true), 'granted'); assert.equal(FakeNotification.requests,1);
alerts.showSystemAlert('message'); assert.equal(notifications.length, 0);
localStorage.setItem(alerts.ALERT_PREF,'true'); focused = true;
alerts.showSystemAlert('message'); assert.equal(notifications.length, 0); focused = false;
alerts.showSystemAlert('message'); assert.equal(notifications.length, 1); assert.equal(notifications[0].options.silent,true);
alerts.showSystemAlert('message'); assert(notifications[0].closed); assert.equal(notifications.length, 2);
notifications[1].onclick(); assert(focused); assert(notifications[1].closed);
focused = false; alerts.showSystemAlert('invite'); assert.equal(notifications.at(-1).title,'Convite para chamada');
alerts.clearSystemAlerts(); assert(notifications.at(-1).closed);
FakeNotification.permission='denied'; assert.equal(await alerts.alertPermission(true), 'denied');
assert(await alerts.claimIncomingAlert('a:m:id',n)); assert(!await alerts.claimIncomingAlert('a:m:id',n));
assert(await alerts.claimIncomingAlert('b:m:id',n)); assert(await alerts.claimIncomingAlert('a:m:id',n+180001));
window.screenLinkDesktop = { isDesktop:true }; assert.equal(await alerts.alertPermission(), 'unsupported');
window.screenLinkAlerts = { supported:async()=>true,show:async kind=>{assert.equal(kind,'message');return true;},clear:async()=>{} };
assert.equal(await alerts.alertPermission(), 'granted'); alerts.showSystemAlert('message');
const handlers = new Map(); const frame = {};
const win = { isDestroyed:()=>false, isMinimized:()=>!focused, isFocused:()=>focused, webContents:{ mainFrame:frame },
  restore() { this.restored = true; }, show() { this.shown = true; }, focus() { focused=true; } };
const event = { sender:win.webContents, senderFrame:frame };
let t = n;
const dispose=registerIncomingAlerts({ipcMain:{handle:(k,f)=>handlers.set(k,f),removeHandler:k=>handlers.delete(k)},
  Notification:FakeNotification,getWindow:()=>win,isTrustedSender:e=>e === event,now:()=>t});
const show = handlers.get('screenlink:alerts:show');
assert(!show({...event,senderFrame:{}},'message')); assert(!show(event,'arbitrary body')); assert(show(event,'invite'));
const first=notifications.at(-1); assert(first.shown); assert(first.options.silent); assert(!show(event,'invite'));
first.emit('click'); assert(win.restored && win.shown && focused && first.closed); assert(!show(event,'message'));
focused=false; t+=1500; assert(show(event,'message')); const last=notifications.at(-1); dispose(); assert(last.closed && handlers.size===0);

// Production synthesizer, fake audio sink; test first-ever graph creation and distinguish each cue
// without playing any sound on the actual PC.
const sources = [];
const param = () => ({ value:0, setValueAtTime(){},exponentialRampToValueAtTime(){},setTargetAtTime(){} });
const node = () => ({connect(){}, gain:param(),frequency:param(),Q:param(),pan:param(),detune:param(),start(){},stop(){}});
class FakeAudioContext {
  state='running'; currentTime=100; sampleRate=48000; destination=node();
  createGain=node; createBiquadFilter=node; createStereoPanner=node;
  createDynamicsCompressor=()=>({connect(){}, threshold:param(),knee:param(),ratio:param(),attack:param(),release:param()});
  createOscillator(){const n=node();n.start=t=>sources.push(t);return n;}
}
globalThis.AudioContext = FakeAudioContext;
const sound = await source('callSounds.ts');
assert(await sound.unlockInterfaceSounds());
await new Promise(r=>setTimeout(r,95));
assert(await sound.playInterfaceSound('messageReceived')); assert.equal(sources.length,4);
assert(await sound.playInterfaceSound('incomingInvite')); assert.equal(sources.length,14);
assert(sources.at(-1)-sources[0]>.7);
console.log('PASS Web consent, mute/foreground gates, refill/dedupe, private fixed alerts, native bridge trust/focus/restore, two original earcons and cold audio graph.');
