import assert from 'node:assert/strict';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { createMessagesDb } from '../electron/messages-db.mjs';
import {
  compareMessagesAsc,
  paginateMessagesPage,
  queryMediaAndLinks,
  queryMessagesAround,
  querySearchMessages
} from '../src/messageQueryHelpers.ts';
import { acquireVoiceRecordingStream } from '../src/voiceMicPreference.ts';
import {
  DESKTOP_SHORTCUTS,
  resolveDesktopShortcutAction,
  shouldIgnoreGlobalShortcut
} from '../src/desktopShortcuts.ts';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const read = rel => readFileSync(path.join(ROOT, rel), 'utf8');

function buildSyntheticMessages(conversationId = 'dm:history-peer', total = 501) {
  const baseTs = Date.UTC(2026, 0, 1, 12, 0, 0);
  const messages = [];
  let clusterStart = 0;
  let ts = baseTs;
  let clusterIdx = 0;

  // Deterministic clusters of 5..10 messages sharing the EXACT same sentAt millisecond.
  for (let i = 1; i <= total; i += 1) {
    if (i - 1 >= clusterStart) {
      const clusterSize = 5 + (clusterIdx % 6); // 5, 6, 7, 8, 9, 10
      clusterStart += clusterSize;
      ts += 60_000; // 1 minute between clusters
      clusterIdx += 1;
    }

    const id = `msg-${String(i).padStart(4, '0')}`;
    let text = `Mensagem de teste #${i}`;
    let media = undefined;

    if (i === 1) {
      text = 'Agulha antiga café especial no início do histórico';
    } else if (i === 2) {
      text = '';
      media = {
        id: 'med_oldest_img',
        kind: 'image',
        mime: 'image/jpeg',
        name: 'foto-antiga-002.jpg',
        size: 12345,
        status: 'missing'
      };
    } else if (i === 3) {
      text = 'Confira o documento antigo em https://screenlink.example/antigo';
    } else if (i === 4) {
      text = '';
      media = {
        id: 'med_oldest_audio',
        kind: 'audio',
        mime: 'audio/webm',
        name: 'audio-antigo-004.webm',
        size: 9999,
        durationMs: 4200,
        status: 'missing'
      };
    } else if (i === 5) {
      text = 'Vídeo antigo aqui';
      media = {
        id: 'med_oldest_video',
        kind: 'video',
        mime: 'video/mp4',
        name: 'clip-especial-005.mp4',
        size: 54321,
        durationMs: 8000,
        status: 'missing'
      };
    } else if (i % 50 === 0) {
      text = `Marco café #${i} https://screenlink.example/item-${i}`;
    } else if (i % 73 === 0) {
      text = '';
      media = {
        id: `med_img_${i}`,
        kind: 'image',
        mime: 'image/png',
        name: `captura-${i}.png`,
        size: 2048,
        status: 'missing'
      };
    }

    messages.push({
      id,
      conversationId,
      senderId: i % 2 === 0 ? 'alice' : 'history-peer',
      senderName: i % 2 === 0 ? 'Alice' : 'History Peer',
      text,
      sentAt: ts,
      system: false,
      delivery: i % 2 === 0 ? 'delivered' : null,
      ...(media ? { media } : {})
    });
  }

  return messages;
}

function assertStrictlySortedAsc(list, label) {
  for (let i = 1; i < list.length; i += 1) {
    assert.ok(
      compareMessagesAsc(list[i - 1], list[i]) < 0,
      `${label}: expected strictly ascending at index ${i} (${list[i - 1].sentAt}:${list[i - 1].id} vs ${list[i].sentAt}:${list[i].id})`
    );
  }
}

function assertStrictlySortedDesc(list, label) {
  for (let i = 1; i < list.length; i += 1) {
    assert.ok(
      compareMessagesAsc(list[i - 1], list[i]) > 0,
      `${label}: expected strictly descending at index ${i}`
    );
  }
}

// 1. SQLite real DB test with 501 messages and tied-timestamp clusters
{
  const tempDir = mkdtempSync(path.join(os.tmpdir(), 'screenlink-lote3-test-'));
  const dbPath = path.join(tempDir, 'lote3.sqlite');
  let db = null;
  try {
    db = createMessagesDb(dbPath);
    const convId = 'dm:history-peer';
    const synthetic = buildSyntheticMessages(convId, 501);

    // Save in shuffled-like deterministic order to prove sorting doesn't depend on insertion/rowid order.
    for (let i = synthetic.length - 1; i >= 0; i -= 1) {
      db.saveMessage(synthetic[i], {
        incrementUnread: false,
        conversationMeta: { kind: 'dm', peerUserId: 'history-peer', title: 'History Peer' }
      });
    }
    // Also insert a message in another conversation to verify conversation scoping.
    db.saveMessage({
      id: 'msg-other-conv',
      conversationId: 'dm:other',
      senderId: 'other',
      senderName: 'Other',
      text: 'Agulha antiga café em outra conversa',
      sentAt: synthetic[0].sentAt,
      system: false,
      delivery: null
    });

    // Backward compatibility: getMessages(convId, 200)
    const legacy = db.getMessages(convId, 200);
    assert.equal(legacy.length, 200, 'legacy getMessages must still return 200 rows');

    // 1a. Full cursor pagination newest -> oldest (limit = 50)
    const seenIds = new Set();
    const pages = [];
    let cursor = null;
    let guard = 0;
    while (true) {
      guard += 1;
      assert.ok(guard <= 20, 'pagination loop must terminate');
      const page = db.getMessagesPage(convId, {
        limit: 50,
        ...(cursor ? { beforeSentAt: cursor.sentAt, beforeId: cursor.id } : {})
      });
      assert.ok(page.messages.length > 0 && page.messages.length <= 50);
      assertStrictlySortedAsc(page.messages, `SQLite page ${guard}`);
      for (const msg of page.messages) {
        assert.equal(seenIds.has(msg.id), false, `duplicate message across pages: ${msg.id}`);
        seenIds.add(msg.id);
      }
      pages.push(page.messages);
      if (!page.hasMore) {
        assert.equal(page.nextCursor, null);
        break;
      }
      assert.ok(page.nextCursor, 'nextCursor must exist when hasMore is true');
      assert.equal(page.nextCursor.id, page.messages[0].id);
      assert.equal(page.nextCursor.sentAt, page.messages[0].sentAt);
      cursor = page.nextCursor;
    }
    assert.equal(seenIds.size, 501, 'cursor pagination must yield exactly 501 unique messages');
    assert.equal(pages.length, 11, '501 / 50 = 11 pages (10x50 + 1x1)');
    const reconstructedAsc = pages.reverse().flat();
    assertStrictlySortedAsc(reconstructedAsc, 'SQLite reconstructed full history');
    assert.equal(reconstructedAsc[0].id, 'msg-0001');
    assert.equal(reconstructedAsc[500].id, 'msg-0501');

    // 1b. Full-DB searchMessages (oldest msg #1, Unicode accents, media_name, tied timestamps)
    const emptySearch = db.searchMessages(convId, '   ');
    assert.deepEqual(emptySearch, { messages: [], totalMatches: 0, hasMore: false, nextCursor: null });

    const needleSearch = db.searchMessages(convId, 'AGULHA ANTIGA');
    assert.equal(needleSearch.totalMatches, 1, 'must ignore other conversation');
    assert.equal(needleSearch.messages[0].id, 'msg-0001');

    const cafeSearchPage1 = db.searchMessages(convId, 'CAFÉ', { limit: 4 });
    assert.equal(cafeSearchPage1.totalMatches, 11, '10 milestones + msg-0001 match Unicode CAFÉ');
    assert.equal(cafeSearchPage1.messages.length, 4);
    assert.equal(cafeSearchPage1.hasMore, true);
    assertStrictlySortedDesc(cafeSearchPage1.messages, 'SQLite search page 1');

    const cafeSearchAll = [];
    let sCursor = null;
    while (true) {
      const sp = db.searchMessages(convId, 'café', {
        limit: 4,
        ...(sCursor ? { beforeSentAt: sCursor.sentAt, beforeId: sCursor.id } : {})
      });
      cafeSearchAll.push(...sp.messages);
      if (!sp.hasMore) break;
      sCursor = sp.nextCursor;
    }
    assert.equal(cafeSearchAll.length, 11);
    assert.equal(cafeSearchAll[cafeSearchAll.length - 1].id, 'msg-0001');
    assert.equal(new Set(cafeSearchAll.map(m => m.id)).size, 11);

    const mediaNameSearch = db.searchMessages(convId, 'CLIP-ESPECIAL-005');
    assert.equal(mediaNameSearch.totalMatches, 1);
    assert.equal(mediaNameSearch.messages[0].id, 'msg-0005');

    // 1c. Full-DB listMediaAndLinks (media, links, all, dateFrom/dateTo, cursor)
    const mediaAll = db.listMediaAndLinks(convId, { kind: 'media', limit: 100 });
    assert.ok(mediaAll.items.some(m => m.id === 'msg-0002'), 'must find oldest photo');
    assert.ok(mediaAll.items.some(m => m.id === 'msg-0004'), 'must find oldest audio');
    assert.ok(mediaAll.items.some(m => m.id === 'msg-0005'), 'must find oldest video');
    assert.equal(mediaAll.hasMore, false);
    assertStrictlySortedDesc(mediaAll.items, 'SQLite media list');

    const linksAll = db.listMediaAndLinks(convId, { kind: 'links', limit: 100 });
    assert.ok(linksAll.items.some(m => m.id === 'msg-0003'), 'must find oldest link');
    assert.equal(linksAll.items.length, 11, '10 milestones + msg-0003');
    assertStrictlySortedDesc(linksAll.items, 'SQLite links list');

    const combinedPage1 = db.listMediaAndLinks(convId, { kind: 'all', limit: 5 });
    assert.equal(combinedPage1.items.length, 5);
    assert.equal(combinedPage1.hasMore, true);
    const combinedAll = [];
    let mCursor = null;
    while (true) {
      const mp = db.listMediaAndLinks(convId, {
        kind: 'all',
        limit: 5,
        ...(mCursor ? { beforeSentAt: mCursor.sentAt, beforeId: mCursor.id } : {})
      });
      combinedAll.push(...mp.items);
      if (!mp.hasMore) break;
      mCursor = mp.nextCursor;
    }
    assert.equal(combinedAll.length, mediaAll.items.length + linksAll.items.length);
    assert.equal(new Set(combinedAll.map(m => m.id)).size, combinedAll.length);

    // Date range filter: strictly capture oldest cluster (messages 1..5)
    const oldestTs = synthetic[0].sentAt;
    const oldOnlyLinks = db.listMediaAndLinks(convId, {
      kind: 'links',
      dateFrom: oldestTs,
      dateTo: oldestTs
    });
    assert.deepEqual(oldOnlyLinks.items.map(m => m.id), ['msg-0003']);

    // 1d. getMessagesAround
    const aroundOldest = db.getMessagesAround(convId, 'msg-0001', { beforeLimit: 20, afterLimit: 20 });
    assert.equal(aroundOldest.found, true);
    assert.equal(aroundOldest.hasOlder, false);
    assert.equal(aroundOldest.olderCursor, null);
    assert.equal(aroundOldest.hasNewer, true);
    assert.ok(aroundOldest.newerCursor);
    assert.equal(aroundOldest.messages.length, 21);
    assert.equal(aroundOldest.messages[0].id, 'msg-0001');
    assertStrictlySortedAsc(aroundOldest.messages, 'SQLite around oldest');

    const aroundMid = db.getMessagesAround(convId, 'msg-0250', { beforeLimit: 20, afterLimit: 20 });
    assert.equal(aroundMid.found, true);
    assert.equal(aroundMid.hasOlder, true);
    assert.equal(aroundMid.hasNewer, true);
    assert.equal(aroundMid.messages.length, 41);
    assert.equal(aroundMid.messages[20].id, 'msg-0250');
    assertStrictlySortedAsc(aroundMid.messages, 'SQLite around middle');

    const aroundNewest = db.getMessagesAround(convId, 'msg-0501', { beforeLimit: 20, afterLimit: 20 });
    assert.equal(aroundNewest.found, true);
    assert.equal(aroundNewest.hasOlder, true);
    assert.equal(aroundNewest.hasNewer, false);
    assert.equal(aroundNewest.newerCursor, null);
    assert.equal(aroundNewest.messages.length, 21);
    assert.equal(aroundNewest.messages[20].id, 'msg-0501');
    assertStrictlySortedAsc(aroundNewest.messages, 'SQLite around newest');

    const aroundWrongConv = db.getMessagesAround(convId, 'msg-other-conv', { beforeLimit: 10, afterLimit: 10 });
    assert.equal(aroundWrongConv.found, false);
    assert.equal(aroundWrongConv.messages.length, 0);

    // 2. Verify 100% parity with pure IndexedDB/store query helpers on the exact same 501 messages
    const idbIds = [];
    let pCursor = null;
    while (true) {
      const p = paginateMessagesPage(synthetic, {
        limit: 50,
        ...(pCursor ? { beforeSentAt: pCursor.sentAt, beforeId: pCursor.id } : {})
      });
      assertStrictlySortedAsc(p.messages, 'IDB helper page');
      idbIds.push(...[...p.messages].reverse().map(m => m.id));
      if (!p.hasMore) break;
      pCursor = p.nextCursor;
    }
    assert.deepEqual(
      [...idbIds].reverse(),
      reconstructedAsc.map(m => m.id),
      'IDB pure pagination helper must match SQLite ordering 1:1'
    );

    const idbCafe = querySearchMessages(synthetic, 'CAFÉ', { limit: 50 });
    assert.equal(idbCafe.totalMatches, 11);
    assert.deepEqual(idbCafe.messages.map(m => m.id), cafeSearchAll.map(m => m.id));

    const idbMedia = queryMediaAndLinks(synthetic, { kind: 'media', limit: 100 });
    assert.deepEqual(idbMedia.items.map(m => m.id), mediaAll.items.map(m => m.id));

    const idbLinksRange = queryMediaAndLinks(synthetic, { kind: 'links', dateFrom: oldestTs, dateTo: oldestTs });
    assert.deepEqual(idbLinksRange.items.map(m => m.id), ['msg-0003']);

    const idbAroundMid = queryMessagesAround(synthetic, convId, 'msg-0250', { beforeLimit: 20, afterLimit: 20 });
    assert.deepEqual(idbAroundMid.messages.map(m => m.id), aroundMid.messages.map(m => m.id));
    assert.equal(idbAroundMid.hasOlder, true);
    assert.equal(idbAroundMid.hasNewer, true);
  } finally {
    db?.close();
    rmSync(tempDir, { recursive: true, force: true });
  }
}

// 3. acquireVoiceRecordingStream tests
{
  const makeMockStream = label => ({
    getAudioTracks: () => [{ label, stop: () => undefined }],
    getTracks: () => [{ label, stop: () => undefined }]
  });

  // 3a. Non-default USB mic succeeds
  const calls1 = [];
  const res1 = await acquireVoiceRecordingStream({
    preferredDeviceId: 'usb-mic-123',
    availableDevices: [{ kind: 'audioinput', deviceId: 'usb-mic-123', label: 'Blue Yeti USB' }],
    getUserMedia: async constraints => {
      calls1.push(constraints);
      return makeMockStream('Blue Yeti USB');
    }
  });
  assert.equal(res1.ok, true);
  assert.equal(calls1.length, 1);
  assert.deepEqual(calls1[0], { audio: { deviceId: { exact: 'usb-mic-123' } } });
  assert.equal(res1.usedFallback, false);
  assert.equal(res1.deviceLabel, 'Blue Yeti USB');
  assert.equal(res1.notice, null);

  // 3b. USB mic unplugged (OverconstrainedError) -> single fallback to default + honest notice
  const calls2 = [];
  const res2 = await acquireVoiceRecordingStream({
    preferredDeviceId: 'usb-unplugged',
    availableDevices: [{ kind: 'audioinput', deviceId: 'usb-unplugged', label: 'Removed USB Mic' }],
    getUserMedia: async constraints => {
      calls2.push(constraints);
      if (calls2.length === 1) {
        const err = new Error('Constraint not satisfied');
        err.name = 'OverconstrainedError';
        throw err;
      }
      return makeMockStream('Realtek Default Mic');
    }
  });
  assert.equal(res2.ok, true);
  assert.equal(calls2.length, 2);
  assert.deepEqual(calls2[0], { audio: { deviceId: { exact: 'usb-unplugged' } } });
  assert.deepEqual(calls2[1], { audio: true });
  assert.equal(res2.usedFallback, true);
  assert.equal(res2.deviceLabel, 'Realtek Default Mic');
  assert.match(res2.notice || '', /indisponível; usando o padrão/i);

  // 3c. NotFoundError -> single fallback
  const calls3 = [];
  const res3 = await acquireVoiceRecordingStream({
    preferredDeviceId: 'missing-mic',
    getUserMedia: async constraints => {
      calls3.push(constraints);
      if (calls3.length === 1) {
        const err = new Error('Requested device not found');
        err.name = 'NotFoundError';
        throw err;
      }
      return makeMockStream('');
    }
  });
  assert.equal(res3.ok, true);
  assert.equal(calls3.length, 2);
  assert.equal(res3.usedFallback, true);
  assert.equal(res3.deviceLabel, 'Microfone padrão');

  // 3d. NotAllowedError -> NO fallback, structured denied error
  const calls4 = [];
  const res4 = await acquireVoiceRecordingStream({
    preferredDeviceId: 'usb-mic-123',
    getUserMedia: async constraints => {
      calls4.push(constraints);
      const err = new Error('Permission denied');
      err.name = 'NotAllowedError';
      throw err;
    }
  });
  assert.equal(res4.ok, false);
  assert.equal(calls4.length, 1, 'must NOT retry on NotAllowedError');
  assert.equal(res4.errorKind, 'denied');
  assert.match(res4.message, /Permita o acesso/i);

  // 3e. AbortError -> NO fallback, structured aborted error
  const calls5 = [];
  const res5 = await acquireVoiceRecordingStream({
    preferredDeviceId: 'usb-mic-123',
    getUserMedia: async constraints => {
      calls5.push(constraints);
      const err = new Error('Aborted');
      err.name = 'AbortError';
      throw err;
    }
  });
  assert.equal(res5.ok, false);
  assert.equal(calls5.length, 1, 'must NOT retry on AbortError');
  assert.equal(res5.errorKind, 'aborted');
}

// 4. shouldIgnoreGlobalShortcut & resolveDesktopShortcutAction tests
{
  const inputTarget = { tagName: 'INPUT' };
  const textareaTarget = { tagName: 'TEXTAREA' };
  const selectTarget = { tagName: 'SELECT' };
  const editableTarget = { tagName: 'DIV', isContentEditable: true };
  const attrEditableTarget = { tagName: 'DIV', getAttribute: name => (name === 'contenteditable' ? 'true' : null) };
  const bodyTarget = { tagName: 'BODY' };

  // Bare '?' never triggers inside editable targets
  for (const target of [inputTarget, textareaTarget, selectTarget, editableTarget, attrEditableTarget]) {
    assert.equal(shouldIgnoreGlobalShortcut(target, { key: '?' }), true);
    assert.equal(resolveDesktopShortcutAction(target, { key: '?' }, { inDmView: true }), null);
  }

  // Native text editing shortcuts never intercepted
  for (const k of ['a', 'c', 'v', 'x', 'z', 'y']) {
    assert.equal(shouldIgnoreGlobalShortcut(inputTarget, { key: k, ctrlKey: true }), true);
    assert.equal(shouldIgnoreGlobalShortcut(textareaTarget, { key: k, metaKey: true }), true);
  }
  assert.equal(shouldIgnoreGlobalShortcut(inputTarget, { key: 'ArrowLeft' }), true);
  assert.equal(shouldIgnoreGlobalShortcut(inputTarget, { key: 'ArrowRight' }), true);

  // Global shortcuts resolve cleanly on desktop
  assert.equal(resolveDesktopShortcutAction(bodyTarget, { key: '?' }, { inDmView: false }), 'toggle-help');
  assert.equal(resolveDesktopShortcutAction(bodyTarget, { key: '/', ctrlKey: true }, { inDmView: false }), 'toggle-help');
  assert.equal(resolveDesktopShortcutAction(inputTarget, { key: 'k', ctrlKey: true }, { inDmView: true }), 'focus-sidebar-search');
  assert.equal(resolveDesktopShortcutAction(inputTarget, { key: 'f', ctrlKey: true }, { inDmView: true }), 'open-dm-search');
  assert.equal(resolveDesktopShortcutAction(bodyTarget, { key: 'f', ctrlKey: true }, { inDmView: false }), null);
  assert.equal(resolveDesktopShortcutAction(bodyTarget, { key: 'ArrowUp', altKey: true }, { inDmView: true }), 'prev-conversation');
  assert.equal(resolveDesktopShortcutAction(bodyTarget, { key: 'ArrowDown', altKey: true }, { inDmView: true }), 'next-conversation');
  assert.equal(resolveDesktopShortcutAction(bodyTarget, { key: 'c', altKey: true }, { inDmView: true }), 'focus-composer');
  assert.equal(resolveDesktopShortcutAction(bodyTarget, { key: 'c', altKey: true }, { inDmView: false }), null);

  // Phone mode disables desktop shortcuts
  assert.equal(resolveDesktopShortcutAction(bodyTarget, { key: 'k', ctrlKey: true }, { phone: true, inDmView: true }), null);

  // Open modal blocks navigation shortcuts and bare '?'
  assert.equal(resolveDesktopShortcutAction(bodyTarget, { key: '?' }, { modalOpen: true }), null);
  assert.equal(resolveDesktopShortcutAction(bodyTarget, { key: 'ArrowDown', altKey: true }, { modalOpen: true }), null);
  assert.equal(resolveDesktopShortcutAction(bodyTarget, { key: '/', ctrlKey: true }, { modalOpen: true, shortcutsOpen: true }), 'toggle-help');
  assert.equal(resolveDesktopShortcutAction(bodyTarget, { key: '/', ctrlKey: true }, { modalOpen: true, shortcutsOpen: false }), null);

  assert.equal(DESKTOP_SHORTCUTS.length, 6, 'help dialog must list strictly the 6 implemented shortcuts');
}

// 5. Static wiring guards (IPC, preload, no duplicate mic selector, charcoal palette, dialog a11y)
{
  const preload = read('electron/preload.cjs');
  for (const method of ['getMessagesPage', 'searchMessages', 'listMediaAndLinks', 'getMessagesAround']) {
    assert.ok(preload.includes(`${method}:`), `preload.cjs must expose ${method}`);
  }

  const dmPane = read('src/components/DirectChatPane.tsx');
  assert.match(dmPane, /Carregar mensagens anteriores/, 'DirectChatPane must render pagination load-older button');
  assert.match(dmPane, /Voltar às mais recentes/, 'DirectChatPane must render jump-to-latest pill');
  assert.match(dmPane, /acquireVoiceRecordingStream/, 'DirectChatPane must reuse preferred mic via helper');
  assert.doesNotMatch(dmPane, /<select[^>]*device/i, 'DirectChatPane must NOT add duplicate microphone selector');
  assert.doesNotMatch(dmPane, /InlineDeviceSelector/, 'DirectChatPane must NOT render InlineDeviceSelector');

  const shortcutsDialog = read('src/components/KeyboardShortcutsDialog.tsx');
  assert.match(shortcutsDialog, /role="dialog"/);
  assert.match(shortcutsDialog, /aria-modal=\{open \|\| undefined\}/);
  assert.match(shortcutsDialog, /inert=\{!open\}/);
  assert.match(shortcutsDialog, /useOverlayKeyboard\(open, dialogRef, onClose\)/);
  const keyboard = read('src/components/useOverlayKeyboard.ts');
  assert.match(keyboard, /event\.key === 'Tab'/);
  assert.match(keyboard, /previous\.focus\(/);

  const settings = read('src/components/SettingsModal.tsx');
  assert.match(settings, /Atalhos de teclado/, 'SettingsModal Interface tab must expose Atalhos de teclado');
}

console.log('Lote 3 expansion tests passed (5/5).');
