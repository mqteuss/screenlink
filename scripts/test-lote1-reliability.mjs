import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import {
  createAsyncRequestGuard,
  createDraftRegistry,
  evaluateScreenDeliveryState,
  makeDmScopeKey
} from '../src/dmStateGuards.ts';
import {
  decryptRelayEnvelope,
  encryptRelayEnvelope,
  generateE2eeKeyPair,
  getOrCreateLocalE2eeDevice
} from '../src/e2eeCrypto.ts';
import { createMessagesDb } from '../electron/messages-db.mjs';

// 1. makeDmScopeKey + createDraftRegistry isolation
{
  assert.equal(makeDmScopeKey('acct-a', 'dm:bob'), 'acct-a::dm:bob');
  assert.equal(makeDmScopeKey('acct-b', 'dm:bob'), 'acct-b::dm:bob');
  assert.equal(makeDmScopeKey('', 'dm:bob'), 'guest::dm:bob');
  assert.equal(makeDmScopeKey(null, 'dm:bob'), 'guest::dm:bob');

  const registry = createDraftRegistry();
  const aBob = makeDmScopeKey('acct-a', 'dm:bob');
  const aCarol = makeDmScopeKey('acct-a', 'dm:carol');
  const bBob = makeDmScopeKey('acct-b', 'dm:bob');

  registry.set(aBob, {
    draft: 'Rascunho A->Bob',
    replyTarget: { id: 'm1', senderName: 'Bob', text: 'Oi' }
  });
  registry.set(aCarol, {
    draft: 'Rascunho A->Carol',
    replyTarget: null
  });
  registry.set(bBob, {
    draft: 'Rascunho B->Bob',
    replyTarget: null
  });

  // Strict isolation across conversations and accounts
  assert.equal(registry.get(aBob).draft, 'Rascunho A->Bob');
  assert.equal(registry.get(aBob).replyTarget?.id, 'm1');
  assert.equal(registry.get(aCarol).draft, 'Rascunho A->Carol');
  assert.equal(registry.get(aCarol).replyTarget, null);
  assert.equal(registry.get(bBob).draft, 'Rascunho B->Bob');

  // Empty entry prunes cleanly
  registry.set(aCarol, { draft: '', replyTarget: null });
  assert.deepEqual(registry.get(aCarol), { draft: '', replyTarget: null });

  // Failed send restores ONLY into empty origin scope
  registry.set(aBob, { draft: '', replyTarget: null });
  const restored = registry.restoreFailedDraft(aBob, 'Mensagem que falhou');
  assert.equal(restored.restored, true);
  assert.equal(registry.get(aBob).draft, 'Mensagem que falhou');
  assert.equal(registry.get(aCarol).draft, '');
  assert.equal(registry.get(bBob).draft, 'Rascunho B->Bob');

  // Never overwrites newer text typed after failed send started
  registry.set(aBob, { draft: 'Texto novo', replyTarget: null });
  const refused = registry.restoreFailedDraft(aBob, 'Mensagem antiga que falhou');
  assert.equal(refused.restored, false);
  assert.equal(registry.get(aBob).draft, 'Texto novo');

  // Account switch / clearAccount removes only that account's drafts
  registry.clearAccount('acct-a');
  assert.deepEqual(registry.get(aBob), { draft: '', replyTarget: null });
  assert.equal(registry.get(bBob).draft, 'Rascunho B->Bob');

  registry.clearAll();
  assert.deepEqual(registry.get(bBob), { draft: '', replyTarget: null });
}

// 2. createAsyncRequestGuard for stale getMessages & late getUserMedia
{
  // 2a. Stale getMessages response discarded on rapid conversation switch
  const loadGuard = createAsyncRequestGuard();
  const applied = [];
  let activeScope = makeDmScopeKey('acct-a', 'dm:conv-1');
  const req1 = loadGuard.begin(activeScope);

  // User switches to conv-2 before conv-1 resolves
  activeScope = makeDmScopeKey('acct-a', 'dm:conv-2');
  const req2 = loadGuard.begin(activeScope);

  if (loadGuard.isCurrent(req2.token, activeScope)) applied.push('conv-2');
  if (loadGuard.isCurrent(req1.token, activeScope)) applied.push('conv-1');
  assert.deepEqual(applied, ['conv-2']);

  // Invalidate on sign-out discards even latest in-flight request
  loadGuard.invalidate();
  assert.equal(loadGuard.isCurrent(req2.token, activeScope), false);

  // 2b. Late getUserMedia resolution after conversation switch or unmount stops all tracks
  const micGuard = createAsyncRequestGuard();
  let stoppedCount = 0;
  let recorderCreated = false;
  let isRecording = false;
  let mounted = true;
  let currentScope = makeDmScopeKey('acct-a', 'dm:conv-1');

  const createDeferred = () => {
    let resolve;
    const promise = new Promise(res => { resolve = res; });
    return { promise, resolve };
  };

  const deferredMic = createDeferred();
  const startPromise = (async () => {
    const { token } = micGuard.begin(currentScope);
    const stream = await deferredMic.promise;
    if (!mounted || !micGuard.isCurrent(token, currentScope)) {
      for (const track of stream.getTracks()) track.stop();
      return;
    }
    recorderCreated = true;
    isRecording = true;
  })();

  // Switch conversation (invalidates pending mic request)
  currentScope = makeDmScopeKey('acct-a', 'dm:conv-2');
  micGuard.invalidate();
  deferredMic.resolve({
    getTracks: () => [
      { stop: () => { stoppedCount += 1; } },
      { stop: () => { stoppedCount += 1; } }
    ]
  });
  await startPromise;
  assert.equal(stoppedCount, 2, 'all late mic tracks must be stopped immediately');
  assert.equal(recorderCreated, false, 'late mic resolution must not create MediaRecorder');
  assert.equal(isRecording, false, 'late mic resolution must not start recording');

  // Unmount invalidation check
  const deferredUnmountMic = createDeferred();
  let unmountStopped = 0;
  const unmountPromise = (async () => {
    const { token } = micGuard.begin(currentScope);
    const stream = await deferredUnmountMic.promise;
    if (!mounted || !micGuard.isCurrent(token, currentScope)) {
      for (const track of stream.getTracks()) track.stop();
      return;
    }
    isRecording = true;
  })();
  mounted = false;
  micGuard.invalidate();
  deferredUnmountMic.resolve({ getTracks: () => [{ stop: () => { unmountStopped += 1; } }] });
  await unmountPromise;
  assert.equal(unmountStopped, 1);
  assert.equal(isRecording, false);
}

// 3. Simulated clearConversation returning false / rejecting + duplicate clear lock
{
  const makeClearHarness = () => {
    const lock = new Set();
    let messages = [{ id: 'm1', text: 'Persistir se falhar' }];
    let unreadCount = 2;
    let calls = 0;
    let lastNotice = '';

    const runClear = async (scopeKey, clearFn) => {
      if (lock.has(scopeKey)) return 'locked';
      lock.add(scopeKey);
      const hadMessages = messages.length > 0;
      try {
        calls += 1;
        const ok = await clearFn();
        if (hadMessages && !ok) {
          lastNotice = 'Não foi possível limpar o histórico local. Tente novamente.';
          return 'unconfirmed';
        }
        messages = [];
        unreadCount = 0;
        return 'cleared';
      } catch {
        lastNotice = 'Não foi possível limpar o histórico local. Tente novamente.';
        return 'error';
      } finally {
        lock.delete(scopeKey);
      }
    };

    return {
      runClear,
      getState: () => ({ messages, unreadCount, calls, lastNotice })
    };
  };

  // Returns false while messages existed -> preserve UI messages & unread count
  const h1 = makeClearHarness();
  const rFalse = await h1.runClear('acct-a::dm:bob', async () => false);
  assert.equal(rFalse, 'unconfirmed');
  assert.equal(h1.getState().messages.length, 1);
  assert.equal(h1.getState().unreadCount, 2);
  assert.match(h1.getState().lastNotice, /Não foi possível limpar/);

  // Rejects -> preserve UI messages & unread count
  const rThrow = await h1.runClear('acct-a::dm:bob', async () => { throw new Error('disk busy'); });
  assert.equal(rThrow, 'error');
  assert.equal(h1.getState().messages.length, 1);
  assert.equal(h1.getState().unreadCount, 2);

  // Duplicate concurrent clicks -> only executes once
  let releaseClear;
  const gate = new Promise(res => { releaseClear = res; });
  const p1 = h1.runClear('acct-a::dm:bob', async () => { await gate; return true; });
  const p2 = h1.runClear('acct-a::dm:bob', async () => true);
  assert.equal(await p2, 'locked');
  releaseClear();
  assert.equal(await p1, 'cleared');
  assert.equal(h1.getState().calls, 3);
  assert.equal(h1.getState().messages.length, 0);
  assert.equal(h1.getState().unreadCount, 0);
}

// 4. evaluateScreenDeliveryState matrix
{
  const idle = evaluateScreenDeliveryState({
    capturing: false,
    hasSourceAudio: true,
    connectedPeerIds: ['p1'],
    failedVideoPeerIds: ['p1'],
    failedAudioPeerIds: ['p1']
  });
  assert.equal(idle.status, 'idle');
  assert.equal(idle.sourceAudioActive, false);
  assert.equal(idle.summaryLabel, '');

  const localOnlyWithAudio = evaluateScreenDeliveryState({
    capturing: true,
    hasSourceAudio: true,
    connectedPeerIds: [],
    failedVideoPeerIds: [],
    failedAudioPeerIds: []
  });
  assert.equal(localOnlyWithAudio.status, 'local-only');
  assert.equal(localOnlyWithAudio.sourceAudioActive, true);
  assert.equal(localOnlyWithAudio.summaryLabel, 'Captura local ativa · aguardando participantes');

  const localOnlyNoAudio = evaluateScreenDeliveryState({
    capturing: true,
    hasSourceAudio: false,
    connectedPeerIds: [],
    failedVideoPeerIds: [],
    failedAudioPeerIds: []
  });
  assert.equal(localOnlyNoAudio.status, 'local-only');
  assert.equal(localOnlyNoAudio.sourceAudioActive, false);
  assert.equal(localOnlyNoAudio.summaryLabel, 'Captura local ativa · sem áudio da fonte');

  const deliveringBoth = evaluateScreenDeliveryState({
    capturing: true,
    hasSourceAudio: true,
    connectedPeerIds: ['p1', 'p2'],
    failedVideoPeerIds: [],
    failedAudioPeerIds: []
  });
  assert.equal(deliveringBoth.status, 'delivering');
  assert.equal(deliveringBoth.sourceAudioActive, true);
  assert.equal(deliveringBoth.summaryLabel, 'Transmitindo tela e áudio');

  const audioEndedMidShare = evaluateScreenDeliveryState({
    capturing: true,
    hasSourceAudio: false,
    connectedPeerIds: ['p1', 'p2'],
    failedVideoPeerIds: [],
    failedAudioPeerIds: []
  });
  assert.equal(audioEndedMidShare.status, 'delivering');
  assert.equal(audioEndedMidShare.sourceAudioActive, false);
  assert.equal(audioEndedMidShare.summaryLabel, 'Transmitindo tela · sem áudio da fonte');

  const partialVideoFailure = evaluateScreenDeliveryState({
    capturing: true,
    hasSourceAudio: true,
    connectedPeerIds: ['p1', 'p2'],
    failedVideoPeerIds: ['p2'],
    failedAudioPeerIds: []
  });
  assert.equal(partialVideoFailure.status, 'partial');
  assert.equal(partialVideoFailure.failedVideoCount, 1);
  assert.equal(partialVideoFailure.summaryLabel, 'Envio parcial · reconectando');

  // Disconnected failed peer does not poison active healthy peers
  const disconnectedIgnored = evaluateScreenDeliveryState({
    capturing: true,
    hasSourceAudio: true,
    connectedPeerIds: ['p1'],
    failedVideoPeerIds: ['p-gone'],
    failedAudioPeerIds: ['p-gone']
  });
  assert.equal(disconnectedIgnored.status, 'delivering');
  assert.equal(disconnectedIgnored.failedVideoCount, 0);
  assert.equal(disconnectedIgnored.failedAudioCount, 0);

  // Audio sender failure falls back to honest no-source-audio label
  const audioSenderFailed = evaluateScreenDeliveryState({
    capturing: true,
    hasSourceAudio: true,
    connectedPeerIds: ['p1', 'p2'],
    failedVideoPeerIds: [],
    failedAudioPeerIds: ['p2']
  });
  assert.equal(audioSenderFailed.status, 'delivering');
  assert.equal(audioSenderFailed.failedAudioCount, 1);
  assert.equal(audioSenderFailed.summaryLabel, 'Transmitindo tela · sem áudio da fonte');
}

// 5. Offline -> Online E2EE + SQLite deduplication (strictly 1 row per message.id, chronological order)
{
  const tempDir = mkdtempSync(path.join(os.tmpdir(), 'screenlink-lote1-test-'));
  const dbPath = path.join(tempDir, 'lote1.sqlite');
  let db = null;
  try {
    db = createMessagesDb(dbPath);
    const bobKeys = await generateE2eeKeyPair();
    const bobDevice = await getOrCreateLocalE2eeDevice({
      deviceId: 'dev_bob_lote1_001',
      keyPair: bobKeys
    });

    const msg1 = {
      id: 'msg-dedup-001',
      senderId: 'alice',
      senderName: 'Alice',
      senderHandle: 'alice',
      senderAvatar: 'orbit',
      recipientId: 'bob',
      text: 'Primeira (via broadcast)',
      sentAt: 1000
    };
    const msg2 = {
      id: 'msg-dedup-002',
      senderId: 'alice',
      senderName: 'Alice',
      senderHandle: 'alice',
      senderAvatar: 'orbit',
      recipientId: 'bob',
      text: 'Segunda (via relay E2EE)',
      sentAt: 2000
    };

    const enc1 = await encryptRelayEnvelope({
      senderId: 'alice',
      recipientId: 'bob',
      recipientDeviceId: bobDevice.deviceId,
      recipientPublicKeySpki: bobDevice.publicKeySpki,
      messageId: msg1.id,
      envelope: { kind: 'dm', payload: msg1 }
    });
    const enc2 = await encryptRelayEnvelope({
      senderId: 'alice',
      recipientId: 'bob',
      recipientDeviceId: bobDevice.deviceId,
      recipientPublicKeySpki: bobDevice.publicKeySpki,
      messageId: msg2.id,
      envelope: { kind: 'dm', payload: msg2 }
    });

    const saveIncoming = payload => db.saveMessage(
      {
        id: payload.id,
        conversationId: `dm:${payload.senderId}`,
        senderId: payload.senderId,
        senderName: payload.senderName,
        text: payload.text,
        sentAt: payload.sentAt,
        system: false,
        delivery: null
      },
      {
        incrementUnread: true,
        conversationMeta: {
          kind: 'dm',
          peerUserId: payload.senderId,
          title: payload.senderName,
          handle: payload.senderHandle,
          avatar: payload.senderAvatar
        }
      }
    );

    // Live broadcast arrives for msg1 first
    const live1 = saveIncoming(msg1);
    assert.equal(live1.inserted, true);

    // Later, offline relay drains msg2 AND duplicate msg1 out of order
    const dec2 = await decryptRelayEnvelope({
      senderId: 'alice',
      recipientId: 'bob',
      recipientDeviceId: bobDevice.deviceId,
      messageId: msg2.id,
      epkSpki: enc2.epkSpki,
      ivB64: enc2.ivB64,
      ciphertextB64: enc2.ciphertextB64,
      privateKey: bobDevice.privateKey
    });
    const dec1 = await decryptRelayEnvelope({
      senderId: 'alice',
      recipientId: 'bob',
      recipientDeviceId: bobDevice.deviceId,
      messageId: msg1.id,
      epkSpki: enc1.epkSpki,
      ivB64: enc1.ivB64,
      ciphertextB64: enc1.ciphertextB64,
      privateKey: bobDevice.privateKey
    });
    assert.equal(dec1.kind, 'dm');
    assert.equal(dec2.kind, 'dm');

    const relay2 = saveIncoming(dec2.payload);
    const relay1Dup = saveIncoming(dec1.payload);
    assert.equal(relay2.inserted, true);
    assert.equal(relay1Dup.inserted, false, 'duplicate relay delivery must be deduplicated');

    const rows = db.getMessages('dm:alice', 100);
    assert.equal(rows.length, 2, 'must persist strictly 1 row per message.id');
    assert.deepEqual(rows.map(r => r.id), ['msg-dedup-001', 'msg-dedup-002'], 'chronological order preserved');
    assert.equal(db.listConversations()[0].unreadCount, 2, 'unread count must not double-increment on duplicate');
  } finally {
    db?.close();
    rmSync(tempDir, { recursive: true, force: true });
  }
}

console.log('Lote 1 reliability tests passed (5/5).');
