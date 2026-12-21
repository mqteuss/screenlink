import assert from 'node:assert/strict';
import { existsSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import { createMessagesDb, registerMessagesDbIpc } from '../electron/messages-db.mjs';

const tempDir = mkdtempSync(path.join(os.tmpdir(), 'screenlink-messages-test-'));
const dbPath = path.join(tempDir, 'screenlink-messages.sqlite');
const v1DbPath = path.join(tempDir, 'legacy-v1.sqlite');
const secretPath = path.join(tempDir, 'secret.txt');
writeFileSync(secretPath, 'top-secret');

let db = null;
let v1Db = null;
let disposeIpc = null;

try {
  // 0. Schema migration from legacy v1 DB (without media/reply/reactions columns)
  {
    const legacy = new DatabaseSync(v1DbPath);
    legacy.exec(`
      CREATE TABLE conversations (
        id TEXT PRIMARY KEY,
        kind TEXT NOT NULL,
        peer_user_id TEXT,
        title TEXT NOT NULL,
        handle TEXT,
        avatar TEXT,
        last_message_text TEXT,
        last_message_at INTEGER NOT NULL DEFAULT 0,
        unread_count INTEGER NOT NULL DEFAULT 0,
        updated_at INTEGER NOT NULL DEFAULT 0
      );
      CREATE TABLE messages (
        id TEXT PRIMARY KEY,
        conversation_id TEXT NOT NULL,
        sender_id TEXT NOT NULL,
        sender_name TEXT NOT NULL,
        text TEXT NOT NULL,
        sent_at INTEGER NOT NULL,
        is_system INTEGER NOT NULL DEFAULT 0,
        delivery TEXT
      );
      INSERT INTO conversations (id, kind, peer_user_id, title, handle, avatar, last_message_text, last_message_at, unread_count, updated_at)
      VALUES ('dm:legacy', 'dm', 'legacy', 'Legacy Friend', 'legacy', 'orbit', 'Mensagem antiga', 1234, 1, 1234);
      INSERT INTO messages (id, conversation_id, sender_id, sender_name, text, sent_at, is_system, delivery)
      VALUES ('legacy-m1', 'dm:legacy', 'legacy', 'Legacy Friend', 'Mensagem antiga', 1234, 0, 'delivered');
    `);
    legacy.close();

    v1Db = createMessagesDb(v1DbPath);
    const migratedMsgs = v1Db.getMessages('dm:legacy');
    assert.equal(migratedMsgs.length, 1);
    assert.equal(migratedMsgs[0].id, 'legacy-m1');
    assert.equal(migratedMsgs[0].text, 'Mensagem antiga');
    assert.equal(migratedMsgs[0].media, undefined);
    assert.equal(migratedMsgs[0].replyTo, undefined);
    assert.equal(migratedMsgs[0].reactions, undefined);
    // New operations work cleanly on migrated DB
    const migratedReactions = v1Db.toggleReaction('legacy-m1', '🔥', 'me');
    assert.deepEqual(migratedReactions, { '🔥': ['me'] });
    v1Db.close();
    v1Db = null;

    // Re-running migration is idempotent
    v1Db = createMessagesDb(v1DbPath);
    assert.deepEqual(v1Db.getMessages('dm:legacy')[0].reactions, { '🔥': ['me'] });
    v1Db.close();
    v1Db = null;
  }

  db = createMessagesDb(dbPath);

  // 1. Initially empty
  assert.deepEqual(db.listConversations(), []);
  assert.deepEqual(db.getMessages('dm:alice'), []);

  // 2. Upsert conversation metadata
  const convAlice = db.upsertConversation({
    id: 'dm:alice',
    kind: 'dm',
    peerUserId: 'alice',
    title: 'Alice',
    handle: '@alice.silva',
    avatar: 'orbit'
  });
  assert.equal(convAlice.id, 'dm:alice');
  assert.equal(convAlice.kind, 'dm');
  assert.equal(convAlice.peerUserId, 'alice');
  assert.equal(convAlice.title, 'Alice');
  assert.equal(convAlice.handle, 'alice.silva');
  assert.equal(convAlice.avatar, 'orbit');
  assert.equal(convAlice.lastMessageText, '');
  assert.equal(convAlice.lastMessageAt, 0);
  assert.equal(convAlice.unreadCount, 0);

  // 3. Save message atomically updates conversation + unreadCount
  const saved1 = db.saveMessage(
    {
      id: 'm1',
      conversationId: 'dm:alice',
      senderId: 'alice',
      senderName: 'Alice',
      text: 'Oi!\r\nTudo bem?',
      sentAt: 1000,
      system: false,
      delivery: 'delivered'
    },
    { incrementUnread: true }
  );
  assert.equal(saved1.inserted, true);
  assert.equal(saved1.message.text, 'Oi!\nTudo bem?');
  assert.equal(saved1.conversation.lastMessageText, 'Oi! Tudo bem?');
  assert.equal(saved1.conversation.lastMessageAt, 1000);
  assert.equal(saved1.conversation.unreadCount, 1);

  // 4. Duplicate message ID is idempotent (no duplicate row, no extra unread bump)
  const dup = db.saveMessage(
    {
      id: 'm1',
      conversationId: 'dm:alice',
      senderId: 'alice',
      senderName: 'Alice',
      text: 'Mensagem alterada',
      sentAt: 5000,
      system: false,
      delivery: 'delivered'
    },
    { incrementUnread: true }
  );
  assert.equal(dup.inserted, false);
  assert.equal(dup.message.text, 'Oi!\nTudo bem?');
  assert.equal(dup.conversation.unreadCount, 1);
  assert.equal(dup.conversation.lastMessageAt, 1000);
  assert.equal(db.getMessages('dm:alice').length, 1);

  // 5. Upsert metadata does NOT clobber lastMessageText, lastMessageAt, or unreadCount
  const updatedAlice = db.upsertConversation({
    id: 'dm:alice',
    title: 'Alice Silva',
    avatar: 'nova'
  });
  assert.equal(updatedAlice.title, 'Alice Silva');
  assert.equal(updatedAlice.avatar, 'nova');
  assert.equal(updatedAlice.handle, 'alice.silva');
  assert.equal(updatedAlice.lastMessageText, 'Oi! Tudo bem?');
  assert.equal(updatedAlice.lastMessageAt, 1000);
  assert.equal(updatedAlice.unreadCount, 1);

  // 5b. Local data:image/ avatar is preserved on routine upsertConversation (e.g. cloud 'orbit')
  //     and overridden only when forceAvatar: true (or replaced by another data:image/ avatar).
  {
    const avatarDbPath = path.join(tempDir, 'avatar-preserve-test.sqlite');
    const avatarDb = createMessagesDb(avatarDbPath);
    try {
      const customPeerAvatar = 'data:image/webp;base64,UklGRh4AAABXRUJQVlA4TBEAAAAvAAAAAAfQ//73v/+BiOh/AAA=';
      const largePeerAvatar = `data:image/jpeg;base64,${'A'.repeat(64_000)}`;
      const withCustomAvatar = avatarDb.upsertConversation({
        id: 'dm:alice-photo',
        kind: 'dm',
        peerUserId: 'alice-photo',
        title: 'Alice Foto',
        avatar: customPeerAvatar
      });
      assert.equal(withCustomAvatar.avatar, customPeerAvatar);

      // Routine sync with cloud preset 'orbit' must preserve local custom photo
      const afterRoutineSync = avatarDb.upsertConversation({
        id: 'dm:alice-photo',
        title: 'Alice Atualizada',
        avatar: 'orbit'
      });
      assert.equal(afterRoutineSync.title, 'Alice Atualizada');
      assert.equal(afterRoutineSync.avatar, customPeerAvatar);

      // saveMessage conversationMeta with preset 'orbit' must also preserve local custom photo
      avatarDb.saveMessage({
        id: 'm-avatar-keep',
        conversationId: 'dm:alice-photo',
        senderId: 'alice-photo',
        senderName: 'Alice Foto',
        text: 'Foto mantida',
        sentAt: 100,
        system: false,
        delivery: 'delivered'
      }, { conversationMeta: { kind: 'dm', peerUserId: 'alice-photo', title: 'Alice Foto', avatar: 'orbit' } });
      assert.equal(avatarDb.listConversations().find(c => c.id === 'dm:alice-photo')?.avatar, customPeerAvatar);

      // New larger data:image/ avatar (> 32 KB, <= 120 KB) replaces previous custom photo without forceAvatar
      const withLargeAvatar = avatarDb.upsertConversation({
        id: 'dm:alice-photo',
        avatar: largePeerAvatar
      });
      assert.equal(withLargeAvatar.avatar, largePeerAvatar);

      // forceAvatar: true allows reverting to preset 'orbit' when peer removes custom photo
      const afterForcedRemoval = avatarDb.upsertConversation({
        id: 'dm:alice-photo',
        avatar: 'orbit',
        forceAvatar: true
      });
      assert.equal(afterForcedRemoval.avatar, 'orbit');
    } finally {
      avatarDb.close();
    }
  }

  // 6. Save second message in same conversation + out-of-order older message
  const saved2 = db.saveMessage(
    {
      id: 'm2',
      conversationId: 'dm:alice',
      senderId: 'me',
      senderName: 'Você',
      text: 'Tudo ótimo!',
      sentAt: 2000,
      system: false,
      delivery: 'pending'
    },
    { incrementUnread: false }
  );
  assert.equal(saved2.inserted, true);
  assert.equal(saved2.conversation.lastMessageText, 'Tudo ótimo!');
  assert.equal(saved2.conversation.lastMessageAt, 2000);
  assert.equal(saved2.conversation.unreadCount, 1);

  const older = db.saveMessage(
    {
      id: 'm0',
      conversationId: 'dm:alice',
      senderId: 'alice',
      senderName: 'Alice',
      text: 'Cheguei antes',
      sentAt: 500,
      system: false,
      delivery: 'delivered'
    },
    { incrementUnread: true }
  );
  assert.equal(older.inserted, true);
  assert.equal(older.conversation.lastMessageText, 'Tudo ótimo!');
  assert.equal(older.conversation.lastMessageAt, 2000);
  assert.equal(older.conversation.unreadCount, 2);

  const aliceMessages = db.getMessages('dm:alice');
  assert.deepEqual(
    aliceMessages.map(m => m.id),
    ['m0', 'm1', 'm2']
  );

  const latestTwo = db.getMessages('dm:alice', 2);
  assert.deepEqual(
    latestTwo.map(m => m.id),
    ['m1', 'm2']
  );

  // 7. updateDelivery updates existing message and returns false for missing
  assert.equal(db.updateDelivery('m2', 'sent'), true);
  assert.equal(db.updateDelivery('m2', 'delivered'), true);
  assert.equal(db.getMessages('dm:alice').find(m => m.id === 'm2')?.delivery, 'delivered');
  assert.equal(db.updateDelivery('missing-id', 'failed'), false);
  db.readReceipt('dm:alice', 'me', ['m1']);
  db.readReceipt('dm:bob', 'me', ['m2']);
  assert.equal(db.getMessages('dm:alice').find(m => m.id === 'm2').delivery, 'delivered');
  assert.equal(db.getMessages('dm:alice').find(m => m.id === 'm1').delivery, 'delivered');
  db.readReceipt('dm:alice', 'me', ['m2']);
  db.updateDelivery('m2', 'delivered');
  assert.equal(db.getMessages('dm:alice').find(m => m.id === 'm2').delivery, 'read');

  // 8. Save message auto-creates conversation via conversationMeta & orders newest conversation first
  const roomSaved = db.saveMessage(
    {
      id: 'r1',
      conversationId: 'room:sala-1',
      senderId: 'bob',
      senderName: 'Bob',
      text: 'Entrei na sala',
      sentAt: 3000,
      system: true,
      delivery: null
    },
    {
      incrementUnread: true,
      conversationMeta: {
        kind: 'room',
        title: 'Sala 1',
        avatar: 'javascript:alert(1)'
      }
    }
  );
  assert.equal(roomSaved.conversation.kind, 'room');
  assert.equal(roomSaved.conversation.title, 'Sala 1');
  assert.equal(roomSaved.conversation.avatar, '');
  assert.equal(roomSaved.message.system, true);

  const orderedConvs = db.listConversations();
  assert.deepEqual(
    orderedConvs.map(c => c.id),
    ['room:sala-1', 'dm:alice']
  );

  // 9. markRead zeroes unread_count
  assert.equal(db.markRead('dm:alice', 'm1'), false);
  assert.ok(db.listConversations().find(c => c.id === 'dm:alice').unreadCount > 0);
  assert.equal(db.markRead('dm:alice', 'm2'), true);
  assert.equal(db.listConversations().find(c => c.id === 'dm:alice')?.unreadCount, 0);

  // 10. Binary media save/read + path traversal rejection + size validation
  const sampleImageBytes = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 1, 2, 3, 4, 5, 6]);
  const savedMedia = db.saveMedia('img_001-abc', sampleImageBytes, 'image/jpeg');
  assert.equal(savedMedia.size, sampleImageBytes.byteLength);
  assert.equal(path.dirname(savedMedia.mediaPath), db.mediaDir);
  assert.equal(path.basename(savedMedia.mediaPath), 'img_001-abc.jpg');
  assert.equal(existsSync(savedMedia.mediaPath), true);

  const readBack = db.readMedia(savedMedia.mediaPath);
  assert.ok(readBack instanceof Uint8Array);
  assert.deepEqual(Array.from(readBack), Array.from(sampleImageBytes));
  assert.equal(db.readMedia('missing_file_123.jpg'), null);

  // Path traversal & invalid ID rejections
  assert.throws(() => db.saveMedia('../escape', sampleImageBytes, 'image/jpeg'));
  assert.throws(() => db.saveMedia('bad.id/with/slash', sampleImageBytes, 'image/jpeg'));
  assert.throws(() => db.saveMedia('empty_bytes', new Uint8Array(0), 'image/jpeg'));
  assert.throws(() => db.readMedia('../secret.txt'));
  assert.throws(() => db.readMedia(secretPath));
  assert.throws(() => db.readMedia('..\\secret.txt'));
  assert.throws(() => db.updateMessageMedia('m1', { path: secretPath }));

  // 11. Media-only messages (image & video previews) + updateMessageMedia + replyTo + relay pointer
  const sampleRelayPath = 'recipient-user-1111/sender-user-2222/img_001-abc.bin';
  const sampleRelayKey = 'AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA='; // 32 bytes base64 (44 chars)
  const sampleRelayIv = 'BBBBBBBBBBBBBBBB'; // 12 bytes base64 (16 chars)
  const thumb = 'data:image/jpeg;base64,/9j/4AAQSkZJRg==';
  const imgMsg = db.saveMessage(
    {
      id: 'media-img-1',
      conversationId: 'dm:media-test',
      senderId: 'alice',
      senderName: 'Alice',
      text: '',
      sentAt: 10_000,
      system: false,
      delivery: 'delivered',
      replyTo: {
        id: 'm2',
        senderName: 'Você',
        text: 'Tudo ótimo!'
      },
      media: {
        id: 'img_001-abc',
        kind: 'image',
        mime: 'image/jpeg',
        name: 'foto.jpg',
        size: sampleImageBytes.byteLength,
        thumbBase64: thumb,
        relayPath: sampleRelayPath,
        relayKeyB64: sampleRelayKey,
        relayIvB64: sampleRelayIv,
        status: 'transferring'
      }
    },
    { incrementUnread: true }
  );
  assert.equal(imgMsg.inserted, true);
  assert.equal(imgMsg.conversation.lastMessageText, '📷 Foto');
  assert.equal(imgMsg.message.media?.status, 'transferring');
  assert.equal(imgMsg.message.media?.path, undefined);
  assert.equal(imgMsg.message.media?.relayPath, sampleRelayPath);
  assert.equal(imgMsg.message.media?.relayKeyB64, sampleRelayKey);
  assert.equal(imgMsg.message.media?.relayIvB64, sampleRelayIv);
  assert.deepEqual(imgMsg.message.replyTo, {
    id: 'm2',
    senderName: 'Você',
    text: 'Tudo ótimo!'
  });

  // Invalid relay path (traversal) is stripped cleanly on saveMessage
  const badRelayMsg = db.saveMessage({
    id: 'media-bad-relay',
    conversationId: 'dm:media-test',
    senderId: 'alice',
    senderName: 'Alice',
    text: '',
    sentAt: 10_100,
    system: false,
    delivery: 'delivered',
    media: {
      id: 'img_bad_relay',
      kind: 'image',
      mime: 'image/jpeg',
      name: 'bad.jpg',
      size: 10,
      relayPath: '../escape/file.bin',
      relayKeyB64: 'short',
      relayIvB64: 'bad',
      status: 'missing'
    }
  });
  assert.equal(badRelayMsg.message.media?.relayPath, undefined);
  assert.equal(badRelayMsg.message.media?.relayKeyB64, undefined);
  assert.equal(badRelayMsg.message.media?.relayIvB64, undefined);
  assert.deepEqual(db.deleteMessage('media-bad-relay'), { deleted: true, conversationId: 'dm:media-test' });

  // Update transferring -> ready and clear relay pointer columns to NULL
  assert.equal(
    db.updateMessageMedia('media-img-1', {
      path: savedMedia.mediaPath,
      status: 'ready',
      width: 1280,
      height: 720,
      size: sampleImageBytes.byteLength,
      relayPath: '',
      relayKeyB64: '',
      relayIvB64: ''
    }),
    true
  );
  const updatedImgMsg = db.getMessages('dm:media-test').find(m => m.id === 'media-img-1');
  assert.equal(updatedImgMsg?.media?.status, 'ready');
  assert.equal(updatedImgMsg?.media?.path, savedMedia.mediaPath);
  assert.equal(updatedImgMsg?.media?.width, 1280);
  assert.equal(updatedImgMsg?.media?.height, 720);
  assert.equal(updatedImgMsg?.media?.thumbBase64, thumb);
  assert.equal(updatedImgMsg?.media?.relayPath, undefined);
  assert.equal(updatedImgMsg?.media?.relayKeyB64, undefined);
  assert.equal(updatedImgMsg?.media?.relayIvB64, undefined);

  // Video-only message preview
  const sampleVideoBytes = new Uint8Array([0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70]);
  const savedVideo = db.saveMedia('vid_001', sampleVideoBytes, 'video/mp4');
  const vidMsg = db.saveMessage({
    id: 'media-vid-1',
    conversationId: 'dm:media-test',
    senderId: 'me',
    senderName: 'Você',
    text: '   ',
    sentAt: 11_000,
    system: false,
    delivery: 'sent',
    media: {
      id: 'vid_001',
      kind: 'video',
      mime: 'video/mp4',
      path: savedVideo.mediaPath,
      name: 'clip.mp4',
      size: savedVideo.size,
      durationMs: 4200,
      status: 'ready'
    }
  });
  assert.equal(vidMsg.conversation.lastMessageText, '🎬 Vídeo');
  assert.equal(vidMsg.message.media?.durationMs, 4200);

  // Audio-only messages (audio/mp4 & audio/webm;codecs=opus normalization)
  const sampleAudioMp4Bytes = new Uint8Array([0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x4d, 0x34, 0x41, 0x20]);
  const sampleAudioWebmBytes = new Uint8Array([0x1a, 0x45, 0xdf, 0xa3, 0x01, 0x02, 0x03, 0x04]);
  const savedAudioMp4 = db.saveMedia('aud_mp4_001', sampleAudioMp4Bytes, 'audio/mp4');
  const savedAudioWebm = db.saveMedia('aud_webm_001', sampleAudioWebmBytes, 'audio/webm;codecs=opus');
  assert.equal(path.basename(savedAudioMp4.mediaPath), 'aud_mp4_001.m4a');
  assert.equal(path.basename(savedAudioWebm.mediaPath), 'aud_webm_001.webm');
  assert.deepEqual(Array.from(db.readMedia(savedAudioMp4.mediaPath)), Array.from(sampleAudioMp4Bytes));
  assert.deepEqual(Array.from(db.readMedia(savedAudioWebm.mediaPath)), Array.from(sampleAudioWebmBytes));

  const audMsgMp4 = db.saveMessage({
    id: 'media-aud-mp4',
    conversationId: 'dm:media-test',
    senderId: 'alice',
    senderName: 'Alice',
    text: '',
    sentAt: 12_000,
    system: false,
    delivery: 'delivered',
    media: {
      id: 'aud_mp4_001',
      kind: 'audio',
      mime: 'audio/mp4',
      path: savedAudioMp4.mediaPath,
      name: 'voz.m4a',
      size: savedAudioMp4.size,
      durationMs: 12_300,
      status: 'ready'
    }
  });
  assert.equal(audMsgMp4.conversation.lastMessageText, '🎤 Áudio');
  assert.equal(audMsgMp4.message.media?.kind, 'audio');
  assert.equal(audMsgMp4.message.media?.mime, 'audio/mp4');
  assert.equal(audMsgMp4.message.media?.durationMs, 12_300);

  const audMsgWebm = db.saveMessage({
    id: 'media-aud-webm',
    conversationId: 'dm:media-test',
    senderId: 'me',
    senderName: 'Você',
    text: '   ',
    sentAt: 12_500,
    system: false,
    delivery: 'sent',
    media: {
      id: 'aud_webm_001',
      kind: 'audio',
      mime: 'audio/webm;codecs=opus',
      path: savedAudioWebm.mediaPath,
      name: 'nota.webm',
      size: savedAudioWebm.size,
      durationMs: 4_500,
      status: 'ready'
    }
  });
  assert.equal(audMsgWebm.conversation.lastMessageText, '🎤 Áudio');
  assert.equal(audMsgWebm.message.media?.kind, 'audio');
  assert.equal(audMsgWebm.message.media?.mime, 'audio/webm');

  // Verify audio stats before deleting audio messages
  const mediaTestStats = db.getStorageStats();
  assert.equal(mediaTestStats.audioCount, 2);
  assert.equal(mediaTestStats.audioBytes, savedAudioMp4.size + savedAudioWebm.size);

  // Clean up audio messages so subsequent assertions on dm:media-test remain exact
  assert.deepEqual(db.deleteMessage('media-aud-webm'), { deleted: true, conversationId: 'dm:media-test' });
  assert.equal(existsSync(savedAudioWebm.mediaPath), false);
  assert.deepEqual(db.deleteMessage('media-aud-mp4'), { deleted: true, conversationId: 'dm:media-test' });
  assert.equal(existsSync(savedAudioMp4.mediaPath), false);
  assert.equal(db.listConversations().find(c => c.id === 'dm:media-test')?.lastMessageText, '🎬 Vídeo');

  // 12. toggleReaction add/remove
  assert.deepEqual(db.toggleReaction('media-img-1', '❤️', 'me'), { '❤️': ['me'] });
  assert.deepEqual(db.toggleReaction('media-img-1', '❤️', 'alice'), { '❤️': ['me', 'alice'] });
  assert.deepEqual(db.toggleReaction('media-img-1', '😂', 'alice'), { '❤️': ['me', 'alice'], '😂': ['alice'] });
  assert.deepEqual(db.toggleReaction('media-img-1', '❤️', 'me'), { '❤️': ['alice'], '😂': ['alice'] });
  assert.deepEqual(db.toggleReaction('media-img-1', '😂', 'alice'), { '❤️': ['alice'] });
  assert.deepEqual(db.getMessages('dm:media-test').find(m => m.id === 'media-img-1')?.reactions, { '❤️': ['alice'] });
  assert.deepEqual(db.toggleReaction('media-img-1', '❤️', 'alice'), {});
  assert.equal(db.getMessages('dm:media-test').find(m => m.id === 'media-img-1')?.reactions, undefined);

  // 13. deleteMessage deletes row, removes local media file, and recalculates conversation preview
  assert.equal(existsSync(savedVideo.mediaPath), true);
  assert.deepEqual(db.deleteMessage('media-vid-1'), { deleted: true, conversationId: 'dm:media-test' });
  assert.equal(existsSync(savedVideo.mediaPath), false);
  const afterDeleteConv = db.listConversations().find(c => c.id === 'dm:media-test');
  assert.equal(afterDeleteConv?.lastMessageText, '📷 Foto');
  assert.equal(afterDeleteConv?.lastMessageAt, 10_000);
  assert.deepEqual(db.deleteMessage('non-existent'), { deleted: false });

  // 14. clearConversation removes messages, clears summary, and deletes media files
  assert.equal(existsSync(savedMedia.mediaPath), true);
  assert.equal(db.clearConversation('dm:media-test'), true);
  assert.equal(existsSync(savedMedia.mediaPath), false);
  assert.deepEqual(db.getMessages('dm:media-test'), []);
  const clearedMediaConv = db.listConversations().find(c => c.id === 'dm:media-test');
  assert.equal(clearedMediaConv?.lastMessageText, '');
  assert.equal(clearedMediaConv?.lastMessageAt, 0);

  // Clear alice conversation as well
  assert.equal(db.clearConversation('dm:alice'), true);
  assert.deepEqual(db.getMessages('dm:alice'), []);
  const clearedAlice = db.listConversations().find(c => c.id === 'dm:alice');
  assert.equal(clearedAlice?.lastMessageText, '');
  assert.equal(clearedAlice?.lastMessageAt, 0);
  assert.equal(clearedAlice?.unreadCount, 0);
  assert.equal(clearedAlice?.title, 'Alice Silva');

  // 15. Validation rejects invalid delivery & empty message text without media
  assert.throws(() => db.updateDelivery('r1', 'unknown-status'));
  assert.throws(() => db.saveMessage({
    id: 'bad-empty',
    conversationId: 'dm:alice',
    senderId: 'alice',
    senderName: 'Alice',
    text: '   \n  ',
    sentAt: 4000,
    system: false,
    delivery: null
  }));

  // 16. Reopen persistence check (including replyTo + reactions + media)
  db.saveMessage({
    id: 'persist-1',
    conversationId: 'dm:persist',
    senderId: 'bob',
    senderName: 'Bob',
    text: 'Com reply',
    sentAt: 20_000,
    system: false,
    delivery: 'delivered',
    replyTo: { id: 'r1', senderName: 'Bob', text: 'Entrei na sala' }
  });
  db.toggleReaction('persist-1', '👍', 'me');
  db.close();
  db = null;

  const reopened = createMessagesDb(dbPath);
  assert.equal(reopened.getMessages('room:sala-1').length, 1);
  assert.equal(reopened.getMessages('room:sala-1')[0].text, 'Entrei na sala');
  const persistedMsg = reopened.getMessages('dm:persist')[0];
  assert.deepEqual(persistedMsg.replyTo, { id: 'r1', senderName: 'Bob', text: 'Entrei na sala' });
  assert.deepEqual(persistedMsg.reactions, { '👍': ['me'] });
  reopened.close();

  // 16b. Storage stats, clearConversationMedia, clearAllMedia, clearAllLocalData
  {
    const statsDbPath = path.join(tempDir, 'stats-test.sqlite');
    db = createMessagesDb(statsDbPath);
    const imgA = new Uint8Array(128).fill(0xaa);
    const vidA = new Uint8Array(256).fill(0xbb);
    const audA = new Uint8Array(96).fill(0xdd);
    const audB = new Uint8Array(32).fill(0xee);
    const imgB = new Uint8Array(64).fill(0xcc);
    const savedImgA = db.saveMedia('stats_img_a', imgA, 'image/jpeg');
    const savedVidA = db.saveMedia('stats_vid_a', vidA, 'video/mp4');
    const savedAudA = db.saveMedia('stats_aud_a', audA, 'audio/mp4');
    const savedAudB = db.saveMedia('stats_aud_b', audB, 'audio/webm;codecs=opus');
    const savedImgB = db.saveMedia('stats_img_b', imgB, 'image/png');

    db.saveMessage({
      id: 'st-a-txt',
      conversationId: 'dm:stats-a',
      senderId: 'a',
      senderName: 'Ana',
      text: 'Texto preservado',
      sentAt: 30_000,
      system: false,
      delivery: 'delivered'
    }, { conversationMeta: { kind: 'dm', title: 'Ana', handle: 'ana', avatar: 'orbit' } });
    db.saveMessage({
      id: 'st-a-img',
      conversationId: 'dm:stats-a',
      senderId: 'a',
      senderName: 'Ana',
      text: '',
      sentAt: 30_100,
      system: false,
      delivery: 'delivered',
      media: { id: 'stats_img_a', kind: 'image', mime: 'image/jpeg', path: savedImgA.mediaPath, size: savedImgA.size, status: 'ready' }
    });
    db.saveMessage({
      id: 'st-a-vid',
      conversationId: 'dm:stats-a',
      senderId: 'me',
      senderName: 'Você',
      text: '',
      sentAt: 30_200,
      system: false,
      delivery: 'sent',
      media: { id: 'stats_vid_a', kind: 'video', mime: 'video/mp4', path: savedVidA.mediaPath, size: savedVidA.size, status: 'ready' }
    });
    db.saveMessage({
      id: 'st-a-aud',
      conversationId: 'dm:stats-a',
      senderId: 'a',
      senderName: 'Ana',
      text: '',
      sentAt: 30_250,
      system: false,
      delivery: 'delivered',
      media: { id: 'stats_aud_a', kind: 'audio', mime: 'audio/mp4', path: savedAudA.mediaPath, size: savedAudA.size, durationMs: 6000, status: 'ready' }
    });
    db.saveMessage({
      id: 'st-b-aud',
      conversationId: 'dm:stats-b',
      senderId: 'b',
      senderName: 'Bruno',
      text: '',
      sentAt: 30_280,
      system: false,
      delivery: 'delivered',
      media: { id: 'stats_aud_b', kind: 'audio', mime: 'audio/webm;codecs=opus', path: savedAudB.mediaPath, size: savedAudB.size, durationMs: 3000, status: 'ready' }
    }, { conversationMeta: { kind: 'dm', title: 'Bruno', handle: 'bruno', avatar: 'nova' } });
    db.saveMessage({
      id: 'st-b-img',
      conversationId: 'dm:stats-b',
      senderId: 'b',
      senderName: 'Bruno',
      text: 'Foto B',
      sentAt: 30_300,
      system: false,
      delivery: 'delivered',
      media: { id: 'stats_img_b', kind: 'image', mime: 'image/png', path: savedImgB.mediaPath, size: savedImgB.size, status: 'ready' }
    }, { conversationMeta: { kind: 'dm', title: 'Bruno', handle: 'bruno', avatar: 'nova' } });

    const statsBefore = db.getStorageStats();
    assert.ok(statsBefore.dbBytes > 0);
    assert.equal(statsBefore.photoCount, 2);
    assert.equal(statsBefore.photoBytes, 192);
    assert.equal(statsBefore.videoCount, 1);
    assert.equal(statsBefore.videoBytes, 256);
    assert.equal(statsBefore.audioCount, 2);
    assert.equal(statsBefore.audioBytes, 128);
    assert.equal(statsBefore.totalMediaCount, 5);
    assert.equal(statsBefore.totalMediaBytes, 576);
    assert.equal(statsBefore.totalBytes, statsBefore.dbBytes + statsBefore.totalMediaBytes);
    assert.equal(statsBefore.dbPath, statsDbPath);
    assert.equal(statsBefore.mediaDir, db.mediaDir);
    assert.equal(statsBefore.conversations[0].id, 'dm:stats-a');
    assert.equal(statsBefore.conversations[0].mediaBytes, 480);
    assert.equal(statsBefore.conversations[0].mediaCount, 3);
    assert.equal(statsBefore.conversations[0].messageCount, 4);
    assert.equal(statsBefore.conversations[1].id, 'dm:stats-b');
    assert.equal(statsBefore.conversations[1].mediaBytes, 96);

    // clearConversationMedia keeps text messages intact and marks media missing
    const clearedA = db.clearConversationMedia('dm:stats-a');
    assert.deepEqual(clearedA, { removedFiles: 3, freedBytes: 480 });
    assert.equal(existsSync(savedImgA.mediaPath), false);
    assert.equal(existsSync(savedVidA.mediaPath), false);
    assert.equal(existsSync(savedAudA.mediaPath), false);
    assert.equal(existsSync(savedImgB.mediaPath), true);
    assert.equal(existsSync(savedAudB.mediaPath), true);
    const msgsA = db.getMessages('dm:stats-a');
    assert.equal(msgsA.length, 4);
    assert.equal(msgsA.find(m => m.id === 'st-a-txt')?.text, 'Texto preservado');
    assert.equal(msgsA.find(m => m.id === 'st-a-img')?.media?.status, 'missing');
    assert.equal(msgsA.find(m => m.id === 'st-a-img')?.media?.path, undefined);
    assert.equal(msgsA.find(m => m.id === 'st-a-img')?.media?.size, 0);
    assert.equal(msgsA.find(m => m.id === 'st-a-aud')?.media?.status, 'missing');

    // clearAllMedia deletes remaining files & compacts DB while preserving text
    const clearedAll = db.clearAllMedia();
    assert.deepEqual(clearedAll, { removedFiles: 2, freedBytes: 96 });
    assert.equal(existsSync(savedImgB.mediaPath), false);
    assert.equal(existsSync(savedAudB.mediaPath), false);
    const statsAfterMedia = db.getStorageStats();
    assert.equal(statsAfterMedia.totalMediaCount, 0);
    assert.equal(statsAfterMedia.totalMediaBytes, 0);
    assert.equal(statsAfterMedia.audioCount, 0);
    assert.equal(statsAfterMedia.audioBytes, 0);
    const msgsB = db.getMessages('dm:stats-b');
    assert.equal(msgsB.find(m => m.id === 'st-b-img')?.text, 'Foto B');
    assert.equal(msgsB.find(m => m.id === 'st-b-img')?.media?.status, 'missing');
    assert.equal(msgsB.find(m => m.id === 'st-b-aud')?.media?.status, 'missing');

    // clearAllLocalData wipes all messages, conversations, and files
    assert.deepEqual(db.clearAllLocalData(), { ok: true });
    const statsEmpty = db.getStorageStats();
    assert.equal(statsEmpty.messageCount, 0);
    assert.equal(statsEmpty.conversationCount, 0);
    assert.equal(statsEmpty.totalMediaCount, 0);
    assert.deepEqual(statsEmpty.conversations, []);
    db.close();
    db = null;
  }

  // 17. IPC registration + trusted sender guard + cleanup
  const handlers = new Map();
  const fakeIpcMain = {
    handle(channel, fn) {
      handlers.set(channel, fn);
    },
    removeHandler(channel) {
      handlers.delete(channel);
    }
  };
  let allow = false;
  const openedPaths = [];
  const shownItems = [];
  disposeIpc = registerMessagesDbIpc({
    ipcMain: fakeIpcMain,
    getDbPath: () => path.join(tempDir, 'ipc-test.sqlite'),
    isTrustedSender: () => allow,
    openPath: async p => {
      openedPaths.push(p);
      return '';
    },
    showItemInFolder: p => {
      shownItems.push(p);
    }
  });
  assert.equal(handlers.size, 22);
  assert.ok(handlers.has('screenlink:messages:read-receipt'));
  assert.throws(() => handlers.get('screenlink:messages:list-conversations')({}));
  assert.throws(() => handlers.get('screenlink:messages:get-messages-page')({}, 'dm:carol', { limit: 10 }));
  assert.throws(() => handlers.get('screenlink:messages:search-messages')({}, 'dm:carol', 'Via'));
  assert.throws(() => handlers.get('screenlink:messages:list-media-and-links')({}, 'dm:carol', { kind: 'all' }));
  assert.throws(() => handlers.get('screenlink:messages:get-messages-around')({}, 'dm:carol', 'ipc-m1'));
  assert.throws(() => handlers.get('screenlink:messages:save-media')({}, 'ipc_img', sampleImageBytes, 'image/jpeg'));
  assert.throws(() => handlers.get('screenlink:messages:read-media')({}, 'ipc_img.jpg'));
  assert.throws(() => handlers.get('screenlink:messages:update-message-media')({}, 'ipc-m1', { status: 'ready' }));
  assert.throws(() => handlers.get('screenlink:messages:toggle-reaction')({}, 'ipc-m1', '👍', 'me'));
  assert.throws(() => handlers.get('screenlink:messages:delete-message')({}, 'ipc-m1'));
  assert.throws(() => handlers.get('screenlink:messages:get-storage-stats')({}));
  assert.throws(() => handlers.get('screenlink:messages:clear-conversation-media')({}, 'dm:carol'));
  assert.throws(() => handlers.get('screenlink:messages:clear-all-media')({}));
  assert.throws(() => handlers.get('screenlink:messages:clear-all-data')({}));
  assert.throws(() => handlers.get('screenlink:messages:open-storage-folder')({}, 'media'));

  allow = true;
  assert.deepEqual(handlers.get('screenlink:messages:list-conversations')({}), []);
  handlers.get('screenlink:messages:save-message')({}, {
    id: 'ipc-m1',
    conversationId: 'dm:carol',
    senderId: 'carol',
    senderName: 'Carol',
    text: 'Via IPC',
    sentAt: 9000,
    system: false,
    delivery: 'delivered'
  }, { incrementUnread: true });
  assert.equal(handlers.get('screenlink:messages:get-messages')({}, 'dm:carol').length, 1);
  const ipcMedia = handlers.get('screenlink:messages:save-media')({}, 'ipc_img', sampleImageBytes, 'image/jpeg');
  assert.equal(handlers.get('screenlink:messages:read-media')({}, ipcMedia.mediaPath).byteLength, sampleImageBytes.byteLength);
  assert.deepEqual(handlers.get('screenlink:messages:toggle-reaction')({}, 'ipc-m1', '🎉', 'carol'), { '🎉': ['carol'] });

  const ipcStats = handlers.get('screenlink:messages:get-storage-stats')({});
  assert.equal(ipcStats.messageCount, 1);
  assert.equal(ipcStats.totalMediaCount, 1);
  const openMediaRes = await handlers.get('screenlink:messages:open-storage-folder')({}, 'media');
  assert.equal(openMediaRes.ok, true);
  assert.equal(openedPaths.length, 1);
  assert.equal(existsSync(openedPaths[0]), true);
  const openDbRes = await handlers.get('screenlink:messages:open-storage-folder')({}, 'db');
  assert.equal(openDbRes.ok, true);
  assert.equal(shownItems.length, 1);
  assert.equal(shownItems[0], path.join(tempDir, 'ipc-test.sqlite'));

  assert.deepEqual(handlers.get('screenlink:messages:clear-conversation-media')({}, 'dm:carol'), { removedFiles: 0, freedBytes: 0 });
  assert.deepEqual(handlers.get('screenlink:messages:clear-all-media')({}), { removedFiles: 1, freedBytes: sampleImageBytes.byteLength });
  assert.deepEqual(handlers.get('screenlink:messages:delete-message')({}, 'ipc-m1'), { deleted: true, conversationId: 'dm:carol' });
  assert.deepEqual(handlers.get('screenlink:messages:clear-all-data')({}), { ok: true });

  disposeIpc();
  disposeIpc = null;
  assert.equal(handlers.size, 0);

  console.log('OK: todos os testes do banco SQLite local de mensagens e mídia passaram.');
} finally {
  disposeIpc?.();
  v1Db?.close();
  db?.close();
  rmSync(tempDir, { recursive: true, force: true });
}
