import { existsSync, mkdirSync, readdirSync, readFileSync, statSync, unlinkSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';

const ALLOWED_KINDS = new Set(['dm', 'room']);
const ALLOWED_DELIVERIES = new Set(['pending', 'sent', 'delivered', 'read', 'failed']);
const ALLOWED_MEDIA_KINDS = new Set(['image', 'video', 'audio']);
const QUERY_MEDIA_KINDS = new Set(['image', 'photo', 'video', 'audio']);
const URL_TEXT_PATTERN = /https?:\/\/[^\s<>"')]+/i;
const ALLOWED_MEDIA_STATUSES = new Set(['ready', 'transferring', 'missing']);
const CUSTOM_AVATAR = /^data:image\/(?:jpeg|png|webp);base64,[a-z0-9+/=]+$/i;
const MEDIA_THUMB_DATA_URL = /^data:image\/(?:jpeg|png|webp);base64,[a-z0-9+/=]+$/i;
const SAFE_MEDIA_ID = /^[a-zA-Z0-9_-]{1,128}$/;
const SAFE_MEDIA_RELAY_PATH = /^[A-Za-z0-9_-]{8,64}\/[A-Za-z0-9_-]{8,64}\/[A-Za-z0-9_-]{1,128}\.bin$/;
const SAFE_RELAY_B64 = /^[A-Za-z0-9+/=]+$/;

const MAX_ID_LENGTH = 128;
const MAX_TITLE_LENGTH = 80;
const MAX_SENDER_NAME_LENGTH = 64;
const MAX_HANDLE_LENGTH = 40;
const MAX_MESSAGE_LENGTH = 4_000;
const MAX_PREVIEW_LENGTH = 240;
const MAX_AVATAR_LENGTH = 128_000;
const MAX_THUMB_LENGTH = 64_000;
const MAX_MEDIA_NAME_LENGTH = 160;
const MAX_MEDIA_MIME_LENGTH = 64;
const MAX_MEDIA_BYTES = 20 * 1024 * 1024;
const MAX_REACTION_EMOJI_LENGTH = 16;
const MAX_REACTIONS_PER_MESSAGE = 24;
const MAX_USERS_PER_REACTION = 100;
const DEFAULT_MESSAGE_LIMIT = 200;
const MAX_MESSAGE_LIMIT = 1_000;

const MEDIA_DIR_NAME = 'screenlink-media';
const VIDEO_EXTENSIONS = new Set(['.mp4', '.webm', '.mov', '.3gp', '.mkv']);
const AUDIO_EXTENSIONS = new Set(['.m4a', '.mp3', '.ogg', '.wav', '.aac', '.opus']);

const MIME_TO_EXT = Object.freeze({
  'image/jpeg': 'jpg',
  'image/jpg': 'jpg',
  'image/png': 'png',
  'image/webp': 'webp',
  'image/gif': 'gif',
  'image/heic': 'heic',
  'image/heif': 'heif',
  'video/mp4': 'mp4',
  'video/webm': 'webm',
  'video/quicktime': 'mov',
  'video/3gpp': '3gp',
  'video/x-matroska': 'mkv',
  'audio/mp4': 'm4a',
  'audio/m4a': 'm4a',
  'audio/x-m4a': 'm4a',
  'audio/webm': 'webm',
  'audio/ogg': 'ogg',
  'audio/mpeg': 'mp3',
  'audio/mp3': 'mp3',
  'audio/wav': 'wav',
  'audio/x-wav': 'wav'
});

const MIGRATION_COLUMNS = Object.freeze([
  ['media_id', 'TEXT'],
  ['media_kind', 'TEXT'],
  ['media_mime', 'TEXT'],
  ['media_path', 'TEXT'],
  ['media_name', 'TEXT'],
  ['media_size', 'INTEGER'],
  ['media_width', 'INTEGER'],
  ['media_height', 'INTEGER'],
  ['media_duration_ms', 'INTEGER'],
  ['media_thumb', 'TEXT'],
  ['media_status', 'TEXT'],
  ['media_relay_path', 'TEXT'],
  ['media_relay_key', 'TEXT'],
  ['media_relay_iv', 'TEXT'],
  ['reply_to_id', 'TEXT'],
  ['reply_to_sender', 'TEXT'],
  ['reply_to_text', 'TEXT'],
  ['reactions_json', 'TEXT']
]);

function stripControlChars(value) {
  return String(value ?? '').replace(/[\u0000-\u001f\u007f]/g, '');
}

function sanitizeId(value) {
  const cleaned = stripControlChars(value).trim().slice(0, MAX_ID_LENGTH);
  return cleaned;
}

function sanitizeNullableId(value) {
  if (value === null || value === undefined || value === '') return null;
  const cleaned = sanitizeId(value);
  return cleaned || null;
}

function sanitizeKind(value, fallbackId = '') {
  if (typeof value === 'string' && ALLOWED_KINDS.has(value)) return value;
  return String(fallbackId).startsWith('room:') ? 'room' : 'dm';
}

function sanitizeTitle(value, fallback = 'Conversa') {
  return stripControlChars(value).trim().slice(0, MAX_TITLE_LENGTH) || fallback;
}

function sanitizeSenderName(value) {
  return stripControlChars(value).trim().slice(0, MAX_SENDER_NAME_LENGTH) || 'Participante';
}

function sanitizeHandle(value) {
  return stripControlChars(value).trim().replace(/^@+/, '').slice(0, MAX_HANDLE_LENGTH);
}

function sanitizeAvatar(value) {
  const avatar = String(value ?? '').trim();
  if (!avatar) return '';
  if (/^[a-z0-9-]{1,24}$/i.test(avatar)) return avatar;
  if (CUSTOM_AVATAR.test(avatar) && avatar.length <= MAX_AVATAR_LENGTH) return avatar;
  return '';
}

function sanitizeMessageText(value) {
  return String(value ?? '')
    .replace(/\r\n?/g, '\n')
    .replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/g, '')
    .slice(0, MAX_MESSAGE_LENGTH);
}

function sanitizePreviewText(value) {
  return sanitizeMessageText(value).replace(/\s+/g, ' ').trim().slice(0, MAX_PREVIEW_LENGTH);
}

function sanitizeTimestamp(value, fallback = 0) {
  const num = Number(value);
  if (!Number.isFinite(num) || num < 0) return fallback;
  return Math.trunc(num);
}

function sanitizeOptionalInt(value) {
  if (value === null || value === undefined || value === '') return null;
  const num = Number(value);
  if (!Number.isFinite(num) || num < 0) return null;
  return Math.trunc(num);
}

function sanitizeUnreadCount(value, fallback = 0) {
  const num = Number(value);
  if (!Number.isFinite(num) || num < 0) return fallback;
  return Math.trunc(num);
}

function sanitizeDelivery(value) {
  if (value === null || value === undefined || value === '') return null;
  if (typeof value === 'string' && ALLOWED_DELIVERIES.has(value)) return value;
  throw new Error(`Status de entrega inválido: ${String(value)}`);
}

function sanitizeLimit(value) {
  const num = Number(value);
  if (!Number.isFinite(num)) return DEFAULT_MESSAGE_LIMIT;
  return Math.min(MAX_MESSAGE_LIMIT, Math.max(1, Math.trunc(num)));
}

function sanitizeWindowLimit(value, fallback = 40, min = 0) {
  const num = Number(value);
  if (!Number.isFinite(num)) return fallback;
  return Math.min(MAX_MESSAGE_LIMIT, Math.max(min, Math.trunc(num)));
}

function sanitizeCursor(beforeSentAt, beforeId) {
  if (beforeSentAt === undefined || beforeSentAt === null || beforeSentAt === '') return null;
  const sentAt = Number(beforeSentAt);
  if (!Number.isFinite(sentAt) || sentAt < 0) return null;
  const id = typeof beforeId === 'string' ? sanitizeId(beforeId) : '';
  if (!id) return null;
  return { sentAt: Math.trunc(sentAt), id };
}

function isRowStrictlyOlderThanCursor(row, cursor) {
  const rowSentAt = Number(row.sent_at || 0);
  const rowId = String(row.id);
  if (rowSentAt !== cursor.sentAt) return rowSentAt < cursor.sentAt;
  return rowId < cursor.id;
}

function rowHasMedia(row) {
  if (!row.media_kind || typeof row.media_kind !== 'string') return false;
  const kind = row.media_kind.trim().toLowerCase();
  return kind.length > 0 && (QUERY_MEDIA_KINDS.has(kind) || kind !== '');
}

function rowHasUrl(row) {
  return Boolean(row.text && URL_TEXT_PATTERN.test(String(row.text)));
}

function sanitizeMediaId(value) {
  const cleaned = String(value ?? '').trim();
  if (!SAFE_MEDIA_ID.test(cleaned)) {
    throw new Error('ID de mídia inválido.');
  }
  return cleaned;
}

function sanitizeMediaMime(value) {
  return stripControlChars(value).trim().toLowerCase().split(';')[0].trim().slice(0, MAX_MEDIA_MIME_LENGTH);
}

function extensionForMime(mime) {
  const normalized = sanitizeMediaMime(mime);
  if (MIME_TO_EXT[normalized]) return MIME_TO_EXT[normalized];
  if (normalized.startsWith('image/')) return 'img';
  if (normalized.startsWith('video/')) return 'mp4';
  if (normalized.startsWith('audio/')) return 'm4a';
  return 'bin';
}

function sanitizeMediaName(value) {
  const cleaned = stripControlChars(value).replace(/[\\/]/g, '_').trim().slice(0, MAX_MEDIA_NAME_LENGTH);
  return cleaned || null;
}

function sanitizeMediaThumb(value) {
  if (typeof value !== 'string') return null;
  const trimmed = value.trim();
  if (!trimmed) return null;
  if (MEDIA_THUMB_DATA_URL.test(trimmed) && trimmed.length <= MAX_THUMB_LENGTH) return trimmed;
  return null;
}

function sanitizeMediaStatus(value, fallback = 'missing') {
  if (typeof value === 'string' && ALLOWED_MEDIA_STATUSES.has(value)) return value;
  return fallback;
}

function sanitizeMediaRelayPath(value) {
  if (typeof value !== 'string') return null;
  const trimmed = value.trim();
  if (!trimmed || !SAFE_MEDIA_RELAY_PATH.test(trimmed)) return null;
  return trimmed;
}

function sanitizeMediaRelayKey(value) {
  if (typeof value !== 'string') return null;
  const trimmed = value.trim();
  if (trimmed.length < 40 || trimmed.length > 64 || !SAFE_RELAY_B64.test(trimmed)) return null;
  return trimmed;
}

function sanitizeMediaRelayIv(value) {
  if (typeof value !== 'string') return null;
  const trimmed = value.trim();
  if (trimmed.length < 12 || trimmed.length > 32 || !SAFE_RELAY_B64.test(trimmed)) return null;
  return trimmed;
}

function sanitizeReactionEmoji(value) {
  const cleaned = stripControlChars(value).trim().slice(0, MAX_REACTION_EMOJI_LENGTH);
  return cleaned;
}

function parseReactions(raw) {
  if (!raw || typeof raw !== 'string') return {};
  try {
    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return {};
    const out = {};
    let emojiCount = 0;
    for (const [emojiKey, users] of Object.entries(parsed)) {
      if (emojiCount >= MAX_REACTIONS_PER_MESSAGE) break;
      const emoji = sanitizeReactionEmoji(emojiKey);
      if (!emoji || !Array.isArray(users)) continue;
      const cleanUsers = [];
      const seen = new Set();
      for (const u of users) {
        if (cleanUsers.length >= MAX_USERS_PER_REACTION) break;
        const uid = sanitizeId(u);
        if (!uid || seen.has(uid)) continue;
        seen.add(uid);
        cleanUsers.push(uid);
      }
      if (cleanUsers.length > 0) {
        out[emoji] = cleanUsers;
        emojiCount += 1;
      }
    }
    return out;
  } catch {
    return {};
  }
}

function resolveSafeMediaPath(mediaDir, targetPath) {
  if (typeof targetPath !== 'string' || !targetPath.trim() || targetPath.includes('\0')) {
    return null;
  }
  const resolvedDir = path.resolve(mediaDir);
  const resolvedTarget = path.resolve(resolvedDir, targetPath);
  const relative = path.relative(resolvedDir, resolvedTarget);
  if (!relative || relative.startsWith('..') || path.isAbsolute(relative)) {
    return null;
  }
  return resolvedTarget;
}

function toBuffer(bytes) {
  if (Buffer.isBuffer(bytes)) return bytes;
  if (bytes instanceof Uint8Array) return Buffer.from(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  if (ArrayBuffer.isView(bytes)) return Buffer.from(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  if (bytes instanceof ArrayBuffer) return Buffer.from(bytes);
  throw new Error('Conteúdo de mídia inválido.');
}

function previewTextForMessage(text, mediaKind, mediaName) {
  const cleaned = sanitizePreviewText(text);
  if (cleaned) return cleaned;
  if (mediaKind === 'video') return '🎬 Vídeo';
  if (mediaKind === 'audio') return '🎤 Áudio';
  if (mediaKind === 'image') return mediaName === 'screenlink-sticker.webp' ? 'Figurinha' : '📷 Foto';
  return '';
}

function sanitizeMediaInput(media, mediaDir) {
  if (!media || typeof media !== 'object') return null;
  const rawId = String(media.id ?? '').trim();
  const id = SAFE_MEDIA_ID.test(rawId) ? rawId : null;
  const kind = typeof media.kind === 'string' && ALLOWED_MEDIA_KINDS.has(media.kind) ? media.kind : null;
  if (!id || !kind) return null;

  const mime = sanitizeMediaMime(media.mime) || (kind === 'video' ? 'video/mp4' : kind === 'audio' ? 'audio/mp4' : 'image/jpeg');
  let safePath = null;
  if (typeof media.path === 'string' && media.path.trim()) {
    safePath = resolveSafeMediaPath(mediaDir, media.path);
  }
  const name = sanitizeMediaName(media.name);
  const size = sanitizeOptionalInt(media.size);
  const width = sanitizeOptionalInt(media.width);
  const height = sanitizeOptionalInt(media.height);
  const durationMs = sanitizeOptionalInt(media.durationMs);
  const thumb = sanitizeMediaThumb(media.thumbBase64);
  const status = sanitizeMediaStatus(media.status, safePath ? 'ready' : 'transferring');
  const relayPath = sanitizeMediaRelayPath(media.relayPath);
  const relayKeyB64 = sanitizeMediaRelayKey(media.relayKeyB64);
  const relayIvB64 = sanitizeMediaRelayIv(media.relayIvB64);

  return {
    id,
    kind,
    mime,
    path: safePath,
    name,
    size,
    width,
    height,
    durationMs,
    thumb,
    status,
    relayPath,
    relayKeyB64,
    relayIvB64
  };
}

function sanitizeReplyInput(replyTo) {
  if (!replyTo || typeof replyTo !== 'object') return null;
  const id = sanitizeNullableId(replyTo.id);
  if (!id) return null;
  return {
    id,
    senderName: sanitizeSenderName(replyTo.senderName),
    text: sanitizePreviewText(replyTo.text)
  };
}

function mapConversationRow(row) {
  if (!row) return null;
  return {
    id: String(row.id),
    kind: ALLOWED_KINDS.has(row.kind) ? row.kind : 'dm',
    peerUserId: row.peer_user_id ? String(row.peer_user_id) : null,
    title: String(row.title || 'Conversa'),
    handle: String(row.handle || ''),
    avatar: String(row.avatar || ''),
    lastMessageText: String(row.last_message_text || ''),
    lastMessageAt: Number(row.last_message_at || 0),
    unreadCount: Number(row.unread_count || 0),
    updatedAt: Number(row.updated_at || 0)
  };
}

function mapMessageRow(row) {
  if (!row) return null;
  const msg = {
    id: String(row.id),
    conversationId: String(row.conversation_id),
    senderId: String(row.sender_id),
    senderName: String(row.sender_name || 'Participante'),
    text: String(row.text || ''),
    sentAt: Number(row.sent_at || 0),
    system: Boolean(row.is_system),
    delivery: row.delivery && ALLOWED_DELIVERIES.has(row.delivery) ? row.delivery : null
  };

  if (row.media_id && row.media_kind && ALLOWED_MEDIA_KINDS.has(row.media_kind)) {
    const media = {
      id: String(row.media_id),
      kind: row.media_kind,
      mime: String(row.media_mime || (row.media_kind === 'video' ? 'video/mp4' : row.media_kind === 'audio' ? 'audio/mp4' : 'image/jpeg')),
      status: sanitizeMediaStatus(row.media_status, row.media_path ? 'ready' : 'missing')
    };
    if (row.media_path) media.path = String(row.media_path);
    if (row.media_name) media.name = String(row.media_name);
    if (row.media_size !== null && row.media_size !== undefined) media.size = Number(row.media_size);
    if (row.media_width !== null && row.media_width !== undefined) media.width = Number(row.media_width);
    if (row.media_height !== null && row.media_height !== undefined) media.height = Number(row.media_height);
    if (row.media_duration_ms !== null && row.media_duration_ms !== undefined) media.durationMs = Number(row.media_duration_ms);
    if (row.media_thumb) media.thumbBase64 = String(row.media_thumb);
    if (row.media_relay_path) media.relayPath = String(row.media_relay_path);
    if (row.media_relay_key) media.relayKeyB64 = String(row.media_relay_key);
    if (row.media_relay_iv) media.relayIvB64 = String(row.media_relay_iv);
    msg.media = media;
  }

  if (row.reply_to_id) {
    msg.replyTo = {
      id: String(row.reply_to_id),
      senderName: String(row.reply_to_sender || 'Participante'),
      text: String(row.reply_to_text || '')
    };
  }

  const reactions = parseReactions(row.reactions_json);
  if (Object.keys(reactions).length > 0) {
    msg.reactions = reactions;
  }

  return msg;
}

const MESSAGE_SELECT_COLUMNS = `
  id, conversation_id, sender_id, sender_name, text, sent_at, is_system, delivery,
  media_id, media_kind, media_mime, media_path, media_name, media_size,
  media_width, media_height, media_duration_ms, media_thumb, media_status,
  media_relay_path, media_relay_key, media_relay_iv,
  reply_to_id, reply_to_sender, reply_to_text, reactions_json
`;

export function createMessagesDb(dbPath) {
  if (!dbPath || typeof dbPath !== 'string') {
    throw new Error('Caminho inválido para o banco local de mensagens.');
  }
  const dbDir = path.dirname(dbPath);
  const mediaDir = path.resolve(dbDir, MEDIA_DIR_NAME);
  mkdirSync(dbDir, { recursive: true });
  const database = new DatabaseSync(dbPath);
  database.exec(`
    PRAGMA journal_mode = WAL;
    PRAGMA synchronous = NORMAL;
    CREATE TABLE IF NOT EXISTS conversations (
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
    CREATE TABLE IF NOT EXISTS messages (
      id TEXT PRIMARY KEY,
      conversation_id TEXT NOT NULL,
      sender_id TEXT NOT NULL,
      sender_name TEXT NOT NULL,
      text TEXT NOT NULL,
      sent_at INTEGER NOT NULL,
      is_system INTEGER NOT NULL DEFAULT 0,
      delivery TEXT
    );
    CREATE INDEX IF NOT EXISTS idx_messages_conv_time ON messages(conversation_id, sent_at ASC);
    CREATE INDEX IF NOT EXISTS idx_messages_conv_sent_id ON messages(conversation_id, sent_at DESC, id DESC);
  `);

  // Idempotent schema migration for existing v1 databases
  const existingColumns = new Set(
    database.prepare('PRAGMA table_info(messages)').all().map(col => String(col.name))
  );
  for (const [columnName, columnDef] of MIGRATION_COLUMNS) {
    if (!existingColumns.has(columnName)) {
      database.exec(`ALTER TABLE messages ADD COLUMN ${columnName} ${columnDef}`);
    }
  }

  function ensureMediaDir() {
    mkdirSync(mediaDir, { recursive: true });
    return mediaDir;
  }

  function safeFileSize(filePath) {
    try {
      if (existsSync(filePath)) {
        const stats = statSync(filePath);
        if (stats.isFile()) return Number(stats.size || 0);
      }
    } catch {
      // Ignora falhas de leitura de metadados de arquivo.
    }
    return 0;
  }

  function getDbDiskBytes() {
    return (
      safeFileSize(dbPath) +
      safeFileSize(`${dbPath}-wal`) +
      safeFileSize(`${dbPath}-shm`)
    );
  }

  function removeMediaFileSafely(targetPath) {
    const safePath = resolveSafeMediaPath(mediaDir, targetPath);
    if (!safePath) return { removed: 0, freedBytes: 0 };
    try {
      if (existsSync(safePath)) {
        const stats = statSync(safePath);
        if (stats.isFile()) {
          const size = Number(stats.size || 0);
          unlinkSync(safePath);
          return { removed: 1, freedBytes: size };
        }
      }
    } catch {
      // Ignora falhas de remoção de arquivo local ausente ou bloqueado.
    }
    return { removed: 0, freedBytes: 0 };
  }

  function clearAllFilesInMediaDir() {
    if (!existsSync(mediaDir)) return { removedFiles: 0, freedBytes: 0 };
    let removedFiles = 0;
    let freedBytes = 0;
    let entries = [];
    try {
      entries = readdirSync(mediaDir, { withFileTypes: true });
    } catch {
      return { removedFiles: 0, freedBytes: 0 };
    }
    for (const entry of entries) {
      if (!entry.isFile()) continue;
      const result = removeMediaFileSafely(entry.name);
      removedFiles += result.removed;
      freedBytes += result.freedBytes;
    }
    return { removedFiles, freedBytes };
  }

  function compactDatabase() {
    try {
      database.exec('VACUUM');
    } catch {
      // Ignora falha de compactação caso haja lock temporário.
    }
    try {
      database.exec('PRAGMA wal_checkpoint(TRUNCATE)');
    } catch {
      // Ignora se o checkpoint não estiver disponível.
    }
  }

  const stmtListConversations = database.prepare(`
    SELECT id, kind, peer_user_id, title, handle, avatar, last_message_text, last_message_at, unread_count, updated_at
    FROM conversations
    ORDER BY last_message_at DESC, updated_at DESC
  `);

  const stmtGetConversation = database.prepare(`
    SELECT id, kind, peer_user_id, title, handle, avatar, last_message_text, last_message_at, unread_count, updated_at
    FROM conversations
    WHERE id = ?
  `);

  const stmtInsertConversation = database.prepare(`
    INSERT INTO conversations (
      id, kind, peer_user_id, title, handle, avatar, last_message_text, last_message_at, unread_count, updated_at
    )
    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  `);

  const stmtUpdateConversation = database.prepare(`
    UPDATE conversations
    SET
      kind = ?,
      peer_user_id = ?,
      title = ?,
      handle = ?,
      avatar = ?,
      last_message_text = ?,
      last_message_at = ?,
      unread_count = ?,
      updated_at = ?
    WHERE id = ?
  `);

  const stmtGetMessages = database.prepare(`
    SELECT ${MESSAGE_SELECT_COLUMNS}
    FROM (
      SELECT rowid AS _rid, ${MESSAGE_SELECT_COLUMNS}
      FROM messages
      WHERE conversation_id = ?
      ORDER BY sent_at DESC, rowid DESC
      LIMIT ?
    )
    ORDER BY sent_at ASC, _rid ASC
  `);

  const stmtGetMessagesPageFirst = database.prepare(`
    SELECT ${MESSAGE_SELECT_COLUMNS}
    FROM messages
    WHERE conversation_id = ?
    ORDER BY sent_at DESC, id DESC
    LIMIT ?
  `);

  const stmtGetMessagesPageBefore = database.prepare(`
    SELECT ${MESSAGE_SELECT_COLUMNS}
    FROM messages
    WHERE conversation_id = ? AND (sent_at < ? OR (sent_at = ? AND id < ?))
    ORDER BY sent_at DESC, id DESC
    LIMIT ?
  `);

  const stmtGetMessagesAroundNewer = database.prepare(`
    SELECT ${MESSAGE_SELECT_COLUMNS}
    FROM messages
    WHERE conversation_id = ? AND (sent_at > ? OR (sent_at = ? AND id > ?))
    ORDER BY sent_at ASC, id ASC
    LIMIT ?
  `);

  const stmtGetAllConvNonSystemDesc = database.prepare(`
    SELECT ${MESSAGE_SELECT_COLUMNS}
    FROM messages
    WHERE conversation_id = ? AND is_system = 0
    ORDER BY sent_at DESC, id DESC
  `);

  const stmtGetConvMediaAndLinksDesc = database.prepare(`
    SELECT ${MESSAGE_SELECT_COLUMNS}
    FROM messages
    WHERE conversation_id = ? AND is_system = 0 AND (
      (media_kind IS NOT NULL AND media_kind != '')
      OR LOWER(text) LIKE '%http://%'
      OR LOWER(text) LIKE '%https://%'
    )
    ORDER BY sent_at DESC, id DESC
  `);

  const stmtGetLatestMessage = database.prepare(`
    SELECT text, sent_at, media_kind, media_name
    FROM messages
    WHERE conversation_id = ?
    ORDER BY sent_at DESC, rowid DESC
    LIMIT 1
  `);

  const stmtGetMessage = database.prepare(`
    SELECT ${MESSAGE_SELECT_COLUMNS}
    FROM messages
    WHERE id = ?
  `);

  const stmtGetConversationMediaPaths = database.prepare(`
    SELECT media_path
    FROM messages
    WHERE conversation_id = ? AND media_path IS NOT NULL AND media_path != ''
  `);

  const stmtInsertMessageIgnore = database.prepare(`
    INSERT OR IGNORE INTO messages (
      id, conversation_id, sender_id, sender_name, text, sent_at, is_system, delivery,
      media_id, media_kind, media_mime, media_path, media_name, media_size,
      media_width, media_height, media_duration_ms, media_thumb, media_status,
      media_relay_path, media_relay_key, media_relay_iv,
      reply_to_id, reply_to_sender, reply_to_text, reactions_json
    )
    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  `);

  const stmtUpdateDelivery = database.prepare(`
    UPDATE messages
    SET delivery = ?
    WHERE id = ? AND (delivery IS NULL OR delivery != 'read')
  `);

  const stmtUpdateReactions = database.prepare(`
    UPDATE messages
    SET reactions_json = ?
    WHERE id = ?
  `);

  const stmtDeleteMessage = database.prepare(`
    DELETE FROM messages
    WHERE id = ?
  `);

  const stmtMarkRead = database.prepare(`
    UPDATE conversations
    SET unread_count = 0
    WHERE id = ? AND (? IS NULL OR ? = (
      SELECT id FROM messages WHERE conversation_id = conversations.id
      ORDER BY sent_at DESC, id DESC LIMIT 1
    ))
  `);
  const stmtReadReceipt = database.prepare(`
    UPDATE messages SET delivery = 'read'
    WHERE conversation_id = ? AND sender_id = ? AND id = ?
  `);

  const stmtDeleteConversationMessages = database.prepare(`
    DELETE FROM messages
    WHERE conversation_id = ?
  `);

  const stmtClearConversationSummary = database.prepare(`
    UPDATE conversations
    SET last_message_text = '', last_message_at = 0, unread_count = 0, updated_at = ?
    WHERE id = ?
  `);

  const stmtClearConversationMediaRows = database.prepare(`
    UPDATE messages
    SET media_path = NULL, media_status = 'missing', media_size = 0
    WHERE conversation_id = ? AND media_path IS NOT NULL AND media_path != ''
  `);

  const stmtClearAllMediaRows = database.prepare(`
    UPDATE messages
    SET media_path = NULL, media_status = 'missing', media_size = 0
    WHERE media_path IS NOT NULL AND media_path != ''
  `);

  const stmtDeleteAllMessages = database.prepare('DELETE FROM messages');
  const stmtDeleteAllConversations = database.prepare('DELETE FROM conversations');

  const stmtStorageConversationRows = database.prepare(`
    SELECT
      c.id,
      c.title,
      c.handle,
      c.avatar,
      c.kind,
      COUNT(m.id) AS message_count
    FROM conversations c
    LEFT JOIN messages m ON m.conversation_id = c.id
    GROUP BY c.id
  `);

  const stmtStorageMediaRows = database.prepare(`
    SELECT conversation_id, media_kind, media_path
    FROM messages
    WHERE media_path IS NOT NULL AND media_path != ''
  `);

  const stmtTotalMessageCount = database.prepare('SELECT COUNT(*) AS count FROM messages');
  const stmtTotalConversationCount = database.prepare('SELECT COUNT(*) AS count FROM conversations');

  let closed = false;

  function withTransaction(fn) {
    database.exec('BEGIN IMMEDIATE');
    try {
      const result = fn();
      database.exec('COMMIT');
      return result;
    } catch (error) {
      try {
        database.exec('ROLLBACK');
      } catch {
        // Ignora erro de rollback se a transação já tiver sido abortada.
      }
      throw error;
    }
  }

  function upsertConversationInternal(input) {
    if (!input || typeof input !== 'object') {
      throw new Error('Dados de conversa inválidos.');
    }
    const id = sanitizeId(input.id);
    if (!id) throw new Error('ID de conversa obrigatório.');

    const now = Date.now();
    const existing = stmtGetConversation.get(id);

    if (!existing) {
      const kind = sanitizeKind(input.kind, id);
      const peerUserId = sanitizeNullableId(input.peerUserId);
      const title = sanitizeTitle(input.title, kind === 'room' ? 'Sala' : 'Conversa');
      const handle = sanitizeHandle(input.handle);
      const avatar = sanitizeAvatar(input.avatar);
      const lastMessageText = input.lastMessageText !== undefined ? sanitizePreviewText(input.lastMessageText) : '';
      const lastMessageAt = input.lastMessageAt !== undefined ? sanitizeTimestamp(input.lastMessageAt, 0) : 0;
      const unreadCount = input.unreadCount !== undefined ? sanitizeUnreadCount(input.unreadCount, 0) : 0;
      const updatedAt = input.updatedAt !== undefined ? sanitizeTimestamp(input.updatedAt, now) : now;
      stmtInsertConversation.run(
        id, kind, peerUserId, title, handle, avatar, lastMessageText, lastMessageAt, unreadCount, updatedAt
      );
      return mapConversationRow(stmtGetConversation.get(id));
    }

    const kind = input.kind !== undefined ? sanitizeKind(input.kind, id) : existing.kind;
    const peerUserId = input.peerUserId !== undefined ? sanitizeNullableId(input.peerUserId) : existing.peer_user_id;
    const title = input.title !== undefined ? sanitizeTitle(input.title, existing.title || 'Conversa') : existing.title;
    const handle = input.handle !== undefined ? sanitizeHandle(input.handle) : (existing.handle || '');
    const existingAvatar = String(existing.avatar || '');
    let avatar = existingAvatar;
    if (input.avatar !== undefined) {
      const incomingAvatar = sanitizeAvatar(input.avatar);
      const keepExistingLocal =
        existingAvatar.startsWith('data:image/') &&
        !incomingAvatar.startsWith('data:image/') &&
        input.forceAvatar !== true;
      avatar = keepExistingLocal ? existingAvatar : incomingAvatar;
    }
    const lastMessageText = input.lastMessageText !== undefined
      ? sanitizePreviewText(input.lastMessageText)
      : (existing.last_message_text || '');
    const lastMessageAt = input.lastMessageAt !== undefined
      ? sanitizeTimestamp(input.lastMessageAt, Number(existing.last_message_at || 0))
      : Number(existing.last_message_at || 0);
    const unreadCount = input.unreadCount !== undefined
      ? sanitizeUnreadCount(input.unreadCount, Number(existing.unread_count || 0))
      : Number(existing.unread_count || 0);
    const updatedAt = input.updatedAt !== undefined
      ? sanitizeTimestamp(input.updatedAt, now)
      : Math.max(Number(existing.updated_at || 0), now);

    stmtUpdateConversation.run(
      kind, peerUserId, title, handle, avatar, lastMessageText, lastMessageAt, unreadCount, updatedAt, id
    );
    return mapConversationRow(stmtGetConversation.get(id));
  }

  return {
    dbPath,
    mediaDir,
    listConversations() {
      return stmtListConversations.all().map(mapConversationRow);
    },
    upsertConversation(input) {
      return withTransaction(() => upsertConversationInternal(input));
    },
    getMessages(conversationId, limit = DEFAULT_MESSAGE_LIMIT) {
      const id = sanitizeId(conversationId);
      if (!id) return [];
      const safeLimit = sanitizeLimit(limit);
      return stmtGetMessages.all(id, safeLimit).map(mapMessageRow);
    },
    getMessagesPage(conversationId, options = {}) {
      const id = sanitizeId(conversationId);
      if (!id) return { messages: [], hasMore: false, nextCursor: null };
      const limit = sanitizeWindowLimit(options?.limit, 100, 1);
      const cursor = sanitizeCursor(options?.beforeSentAt, options?.beforeId);
      const rows = cursor
        ? stmtGetMessagesPageBefore.all(id, cursor.sentAt, cursor.sentAt, cursor.id, limit + 1)
        : stmtGetMessagesPageFirst.all(id, limit + 1);
      const hasMore = rows.length > limit;
      const pageDesc = hasMore ? rows.slice(0, limit) : rows;
      const messages = pageDesc.reverse().map(mapMessageRow);
      const oldest = messages[0];
      return {
        messages,
        hasMore,
        nextCursor: hasMore && oldest ? { sentAt: oldest.sentAt, id: oldest.id } : null
      };
    },
    searchMessages(conversationId, query, options = {}) {
      const id = sanitizeId(conversationId);
      const trimmed = String(query ?? '').trim();
      if (!id || !trimmed) {
        return { messages: [], totalMatches: 0, hasMore: false, nextCursor: null };
      }
      const qLower = trimmed.toLowerCase();
      const limit = sanitizeWindowLimit(options?.limit, 100, 1);
      const cursor = sanitizeCursor(options?.beforeSentAt, options?.beforeId);

      const candidates = stmtGetAllConvNonSystemDesc.all(id);
      const allMatches = [];
      for (const row of candidates) {
        const text = row.text ? String(row.text).toLowerCase() : '';
        const mediaName = row.media_name ? String(row.media_name).toLowerCase() : '';
        if ((text && text.includes(qLower)) || (mediaName && mediaName.includes(qLower))) {
          allMatches.push(row);
        }
      }

      const totalMatches = allMatches.length;
      const eligible = cursor
        ? allMatches.filter(row => isRowStrictlyOlderThanCursor(row, cursor))
        : allMatches;
      const hasMore = eligible.length > limit;
      const pageRows = hasMore ? eligible.slice(0, limit) : eligible;
      const messages = pageRows.map(mapMessageRow);
      const oldest = messages[messages.length - 1];
      return {
        messages,
        totalMatches,
        hasMore,
        nextCursor: hasMore && oldest ? { sentAt: oldest.sentAt, id: oldest.id } : null
      };
    },
    listMediaAndLinks(conversationId, options = {}) {
      const id = sanitizeId(conversationId);
      if (!id) return { items: [], hasMore: false, nextCursor: null };
      const kind = options?.kind === 'media' || options?.kind === 'links' ? options.kind : 'all';
      const limit = sanitizeWindowLimit(options?.limit, 50, 1);
      const cursor = sanitizeCursor(options?.beforeSentAt, options?.beforeId);
      const dateFrom = options?.dateFrom !== undefined && options?.dateFrom !== null && Number.isFinite(Number(options.dateFrom))
        ? Math.trunc(Number(options.dateFrom))
        : null;
      const dateTo = options?.dateTo !== undefined && options?.dateTo !== null && Number.isFinite(Number(options.dateTo))
        ? Math.trunc(Number(options.dateTo))
        : null;

      const candidates = stmtGetConvMediaAndLinksDesc.all(id);
      const filtered = [];
      for (const row of candidates) {
        const sentAt = Number(row.sent_at || 0);
        if (dateFrom !== null && sentAt < dateFrom) continue;
        if (dateTo !== null && sentAt > dateTo) continue;
        const hasMedia = rowHasMedia(row);
        const hasUrl = rowHasUrl(row);
        if (kind === 'media' && !hasMedia) continue;
        if (kind === 'links' && !hasUrl) continue;
        if (kind === 'all' && !hasMedia && !hasUrl) continue;
        if (cursor && !isRowStrictlyOlderThanCursor(row, cursor)) continue;
        filtered.push(row);
        if (filtered.length > limit) break;
      }

      const hasMore = filtered.length > limit;
      const pageRows = hasMore ? filtered.slice(0, limit) : filtered;
      const items = pageRows.map(mapMessageRow);
      const oldest = items[items.length - 1];
      return {
        items,
        hasMore,
        nextCursor: hasMore && oldest ? { sentAt: oldest.sentAt, id: oldest.id } : null
      };
    },
    getMessagesAround(conversationId, messageId, options = {}) {
      const id = sanitizeId(conversationId);
      const targetId = sanitizeId(messageId);
      if (!id || !targetId) {
        return {
          found: false,
          messages: [],
          hasOlder: false,
          olderCursor: null,
          hasNewer: false,
          newerCursor: null
        };
      }
      const targetRow = stmtGetMessage.get(targetId);
      if (!targetRow || String(targetRow.conversation_id) !== id) {
        return {
          found: false,
          messages: [],
          hasOlder: false,
          olderCursor: null,
          hasNewer: false,
          newerCursor: null
        };
      }

      const beforeLimit = sanitizeWindowLimit(options?.beforeLimit, 40, 0);
      const afterLimit = sanitizeWindowLimit(options?.afterLimit, 40, 0);
      const targetSentAt = Number(targetRow.sent_at || 0);
      const targetRowId = String(targetRow.id);

      const olderRaw = stmtGetMessagesPageBefore.all(id, targetSentAt, targetSentAt, targetRowId, beforeLimit + 1);
      const hasOlder = olderRaw.length > beforeLimit;
      const olderAsc = (hasOlder ? olderRaw.slice(0, beforeLimit) : olderRaw).reverse().map(mapMessageRow);
      const olderCursor = hasOlder && olderAsc.length > 0
        ? { sentAt: olderAsc[0].sentAt, id: olderAsc[0].id }
        : null;

      const newerRaw = stmtGetMessagesAroundNewer.all(id, targetSentAt, targetSentAt, targetRowId, afterLimit + 1);
      const hasNewer = newerRaw.length > afterLimit;
      const newerAsc = (hasNewer ? newerRaw.slice(0, afterLimit) : newerRaw).map(mapMessageRow);
      const newerCursor = hasNewer && newerAsc.length > 0
        ? { sentAt: newerAsc[newerAsc.length - 1].sentAt, id: newerAsc[newerAsc.length - 1].id }
        : null;

      return {
        found: true,
        messages: [...olderAsc, mapMessageRow(targetRow), ...newerAsc],
        hasOlder,
        olderCursor,
        hasNewer,
        newerCursor
      };
    },
    saveMessage(message, options = {}) {
      if (!message || typeof message !== 'object') {
        throw new Error('Mensagem inválida.');
      }
      const id = sanitizeId(message.id);
      const conversationId = sanitizeId(message.conversationId);
      const senderId = sanitizeId(message.senderId);
      const senderName = sanitizeSenderName(message.senderName);
      const text = sanitizeMessageText(message.text);
      const sentAt = sanitizeTimestamp(message.sentAt, Date.now());
      const isSystem = message.system ? 1 : 0;
      const delivery = sanitizeDelivery(message.delivery);
      const media = sanitizeMediaInput(message.media, mediaDir);
      const replyTo = sanitizeReplyInput(message.replyTo);
      const reactions = parseReactions(
        message.reactions ? JSON.stringify(message.reactions) : null
      );
      const reactionsJson = Object.keys(reactions).length > 0 ? JSON.stringify(reactions) : null;

      if (!id || !conversationId || !senderId) {
        throw new Error('Mensagem precisa de id, conversationId e senderId.');
      }
      if (!text.trim() && !media) {
        throw new Error('Mensagem vazia não pode ser salva.');
      }

      const preview = previewTextForMessage(text, media?.kind ?? null, media?.name);
      const incrementUnread = Boolean(options?.incrementUnread);
      const conversationMeta = options?.conversationMeta && typeof options.conversationMeta === 'object'
        ? options.conversationMeta
        : null;

      return withTransaction(() => {
        const now = Date.now();
        const insertResult = stmtInsertMessageIgnore.run(
          id,
          conversationId,
          senderId,
          senderName,
          text,
          sentAt,
          isSystem,
          delivery,
          media?.id ?? null,
          media?.kind ?? null,
          media?.mime ?? null,
          media?.path ?? null,
          media?.name ?? null,
          media?.size ?? null,
          media?.width ?? null,
          media?.height ?? null,
          media?.durationMs ?? null,
          media?.thumb ?? null,
          media?.status ?? null,
          media?.relayPath ?? null,
          media?.relayKeyB64 ?? null,
          media?.relayIvB64 ?? null,
          replyTo?.id ?? null,
          replyTo?.senderName ?? null,
          replyTo?.text ?? null,
          reactionsJson
        );
        const inserted = Number(insertResult.changes) > 0;

        let conversation = stmtGetConversation.get(conversationId);
        if (!conversation || conversationMeta) {
          upsertConversationInternal({
            id: conversationId,
            kind: conversationMeta?.kind,
            peerUserId: conversationMeta?.peerUserId,
            title: conversationMeta?.title ?? (conversation ? undefined : senderName),
            handle: conversationMeta?.handle,
            avatar: conversationMeta?.avatar,
            forceAvatar: conversationMeta?.forceAvatar
          });
          conversation = stmtGetConversation.get(conversationId);
        }

        if (inserted) {
          const prevLastAt = Number(conversation.last_message_at || 0);
          const nextLastText = sentAt >= prevLastAt ? preview : (conversation.last_message_text || '');
          const nextLastAt = Math.max(prevLastAt, sentAt);
          const nextUnread = Number(conversation.unread_count || 0) + (incrementUnread ? 1 : 0);
          const nextUpdatedAt = Math.max(Number(conversation.updated_at || 0), now, sentAt);

          stmtUpdateConversation.run(
            conversation.kind,
            conversation.peer_user_id,
            conversation.title,
            conversation.handle || '',
            conversation.avatar || '',
            nextLastText,
            nextLastAt,
            nextUnread,
            nextUpdatedAt,
            conversationId
          );
          conversation = stmtGetConversation.get(conversationId);
        }

        return {
          inserted,
          message: mapMessageRow(stmtGetMessage.get(id)),
          conversation: mapConversationRow(conversation)
        };
      });
    },
    saveMedia(mediaId, bytes, mime) {
      const safeId = sanitizeMediaId(mediaId);
      const buffer = toBuffer(bytes);
      if (buffer.byteLength === 0) {
        throw new Error('Arquivo de mídia vazio.');
      }
      if (buffer.byteLength > MAX_MEDIA_BYTES) {
        throw new Error(`Arquivo de mídia excede o limite de ${Math.round(MAX_MEDIA_BYTES / (1024 * 1024))} MB.`);
      }
      const ext = extensionForMime(mime);
      const dir = ensureMediaDir();
      const targetPath = resolveSafeMediaPath(dir, `${safeId}.${ext}`);
      if (!targetPath) {
        throw new Error('Caminho de mídia inválido.');
      }
      writeFileSync(targetPath, buffer);
      return { mediaPath: targetPath, size: buffer.byteLength };
    },
    readMedia(mediaPath) {
      const safePath = resolveSafeMediaPath(mediaDir, mediaPath);
      if (!safePath) {
        throw new Error('Caminho de mídia inválido.');
      }
      if (!existsSync(safePath)) return null;
      const stats = statSync(safePath);
      if (!stats.isFile() || stats.size > MAX_MEDIA_BYTES) return null;
      const buf = readFileSync(safePath);
      return new Uint8Array(buf);
    },
    updateMessageMedia(messageId, patch) {
      const id = sanitizeId(messageId);
      if (!id) throw new Error('ID de mensagem obrigatório.');
      if (!patch || typeof patch !== 'object') return false;

      const sets = [];
      const values = [];

      if ('path' in patch || 'mediaPath' in patch) {
        const rawPath = 'path' in patch ? patch.path : patch.mediaPath;
        if (rawPath === null || rawPath === undefined || rawPath === '') {
          sets.push('media_path = ?');
          values.push(null);
        } else {
          const safePath = resolveSafeMediaPath(mediaDir, rawPath);
          if (!safePath) {
            throw new Error('Caminho de mídia inválido.');
          }
          sets.push('media_path = ?');
          values.push(safePath);
        }
      }
      if ('status' in patch && patch.status !== undefined) {
        if (!ALLOWED_MEDIA_STATUSES.has(patch.status)) {
          throw new Error(`Status de mídia inválido: ${String(patch.status)}`);
        }
        sets.push('media_status = ?');
        values.push(patch.status);
      }
      if ('size' in patch) {
        sets.push('media_size = ?');
        values.push(sanitizeOptionalInt(patch.size));
      }
      if ('width' in patch) {
        sets.push('media_width = ?');
        values.push(sanitizeOptionalInt(patch.width));
      }
      if ('height' in patch) {
        sets.push('media_height = ?');
        values.push(sanitizeOptionalInt(patch.height));
      }
      if ('durationMs' in patch) {
        sets.push('media_duration_ms = ?');
        values.push(sanitizeOptionalInt(patch.durationMs));
      }
      if ('thumbBase64' in patch) {
        sets.push('media_thumb = ?');
        values.push(sanitizeMediaThumb(patch.thumbBase64));
      }
      if ('relayPath' in patch) {
        sets.push('media_relay_path = ?');
        values.push(sanitizeMediaRelayPath(patch.relayPath));
      }
      if ('relayKeyB64' in patch) {
        sets.push('media_relay_key = ?');
        values.push(sanitizeMediaRelayKey(patch.relayKeyB64));
      }
      if ('relayIvB64' in patch) {
        sets.push('media_relay_iv = ?');
        values.push(sanitizeMediaRelayIv(patch.relayIvB64));
      }

      if (sets.length === 0) return false;
      values.push(id);
      const stmt = database.prepare(`UPDATE messages SET ${sets.join(', ')} WHERE id = ?`);
      const result = stmt.run(...values);
      return Number(result.changes) > 0;
    },
    toggleReaction(messageId, emoji, userId) {
      const id = sanitizeId(messageId);
      const safeEmoji = sanitizeReactionEmoji(emoji);
      const safeUserId = sanitizeId(userId);
      if (!id || !safeEmoji || !safeUserId) {
        throw new Error('Reação precisa de messageId, emoji e userId.');
      }

      return withTransaction(() => {
        const row = stmtGetMessage.get(id);
        if (!row) return {};
        const reactions = parseReactions(row.reactions_json);
        const current = Array.isArray(reactions[safeEmoji]) ? [...reactions[safeEmoji]] : [];
        const existingIndex = current.indexOf(safeUserId);
        if (existingIndex >= 0) {
          current.splice(existingIndex, 1);
          if (current.length === 0) {
            delete reactions[safeEmoji];
          } else {
            reactions[safeEmoji] = current;
          }
        } else {
          if (Object.keys(reactions).length >= MAX_REACTIONS_PER_MESSAGE && !reactions[safeEmoji]) {
            return reactions;
          }
          if (current.length < MAX_USERS_PER_REACTION) {
            current.push(safeUserId);
            reactions[safeEmoji] = current;
          }
        }
        const json = Object.keys(reactions).length > 0 ? JSON.stringify(reactions) : null;
        stmtUpdateReactions.run(json, id);
        return reactions;
      });
    },
    deleteMessage(messageId) {
      const id = sanitizeId(messageId);
      if (!id) return { deleted: false };

      const outcome = withTransaction(() => {
        const row = stmtGetMessage.get(id);
        if (!row) return { deleted: false };
        const conversationId = String(row.conversation_id);
        const mediaPath = row.media_path ? String(row.media_path) : null;
        stmtDeleteMessage.run(id);

        const conversation = stmtGetConversation.get(conversationId);
        if (conversation) {
          const latest = stmtGetLatestMessage.get(conversationId);
          const nextLastText = latest
            ? previewTextForMessage(latest.text, latest.media_kind, latest.media_name)
            : '';
          const nextLastAt = latest ? Number(latest.sent_at || 0) : 0;
          const nextUpdatedAt = Math.max(Number(conversation.updated_at || 0), Date.now());
          stmtUpdateConversation.run(
            conversation.kind,
            conversation.peer_user_id,
            conversation.title,
            conversation.handle || '',
            conversation.avatar || '',
            nextLastText,
            nextLastAt,
            Number(conversation.unread_count || 0),
            nextUpdatedAt,
            conversationId
          );
        }

        return { deleted: true, conversationId, mediaPath };
      });

      if (outcome.mediaPath) {
        removeMediaFileSafely(outcome.mediaPath);
      }

      if (!outcome.deleted) return { deleted: false };
      return { deleted: true, conversationId: outcome.conversationId };
    },
    updateDelivery(messageId, delivery) {
      const id = sanitizeId(messageId);
      if (!id) throw new Error('ID de mensagem obrigatório.');
      const nextDelivery = sanitizeDelivery(delivery);
      const result = stmtUpdateDelivery.run(nextDelivery, id);
      return Number(result.changes) > 0;
    },
    readReceipt(conversationId, ownerId, ids) {
      if (!sanitizeId(ownerId) || !sanitizeId(conversationId) || !Array.isArray(ids) || ids.length > 64) return false;
      return withTransaction(() => {
        for (const id of ids) stmtReadReceipt.run(conversationId, ownerId, sanitizeId(id));
        return true;
      });
    },
    markRead(conversationId, latestId = null) {
      const id = sanitizeId(conversationId);
      if (!id) return false;
      const result = stmtMarkRead.run(id, latestId, latestId);
      return Number(result.changes) > 0;
    },
    clearConversation(conversationId) {
      const id = sanitizeId(conversationId);
      if (!id) return false;
      let mediaPaths = [];
      const result = withTransaction(() => {
        mediaPaths = stmtGetConversationMediaPaths.all(id)
          .map(row => row.media_path ? String(row.media_path) : '')
          .filter(Boolean);
        const deleted = stmtDeleteConversationMessages.run(id);
        const cleared = stmtClearConversationSummary.run(Date.now(), id);
        return Number(deleted.changes) > 0 || Number(cleared.changes) > 0;
      });
      for (const mediaPath of new Set(mediaPaths)) {
        removeMediaFileSafely(mediaPath);
      }
      return result;
    },
    getPaths() {
      return { dbPath, mediaDir };
    },
    getStorageStats() {
      const dbBytes = getDbDiskBytes();
      const messageCount = Number(stmtTotalMessageCount.get()?.count || 0);
      const conversationCount = Number(stmtTotalConversationCount.get()?.count || 0);

      const convMap = new Map();
      for (const row of stmtStorageConversationRows.all()) {
        const id = String(row.id);
        convMap.set(id, {
          id,
          title: String(row.title || 'Conversa'),
          handle: String(row.handle || ''),
          avatar: String(row.avatar || ''),
          kind: ALLOWED_KINDS.has(row.kind) ? row.kind : 'dm',
          messageCount: Number(row.message_count || 0),
          mediaCount: 0,
          mediaBytes: 0,
          _seenPaths: new Set()
        });
      }

      let photoCount = 0;
      let photoBytes = 0;
      let videoCount = 0;
      let videoBytes = 0;
      let audioCount = 0;
      let audioBytes = 0;
      const seenDiskPaths = new Set();

      for (const row of stmtStorageMediaRows.all()) {
        const safePath = resolveSafeMediaPath(mediaDir, row.media_path);
        if (!safePath) continue;
        const size = safeFileSize(safePath);
        if (size <= 0 && !existsSync(safePath)) continue;

        const convId = String(row.conversation_id);
        const conv = convMap.get(convId);
        if (conv) {
          conv.mediaCount += 1;
          if (!conv._seenPaths.has(safePath)) {
            conv._seenPaths.add(safePath);
            conv.mediaBytes += size;
          }
        }

        if (!seenDiskPaths.has(safePath)) {
          seenDiskPaths.add(safePath);
          if (row.media_kind === 'video') {
            videoCount += 1;
            videoBytes += size;
          } else if (row.media_kind === 'audio') {
            audioCount += 1;
            audioBytes += size;
          } else {
            photoCount += 1;
            photoBytes += size;
          }
        }
      }

      if (existsSync(mediaDir)) {
        try {
          for (const entry of readdirSync(mediaDir, { withFileTypes: true })) {
            if (!entry.isFile()) continue;
            const fullPath = resolveSafeMediaPath(mediaDir, entry.name);
            if (!fullPath || seenDiskPaths.has(fullPath)) continue;
            const size = safeFileSize(fullPath);
            seenDiskPaths.add(fullPath);
            const ext = path.extname(entry.name).toLowerCase();
            if (VIDEO_EXTENSIONS.has(ext)) {
              videoCount += 1;
              videoBytes += size;
            } else if (AUDIO_EXTENSIONS.has(ext)) {
              audioCount += 1;
              audioBytes += size;
            } else {
              photoCount += 1;
              photoBytes += size;
            }
          }
        } catch {
          // Ignora falha ao ler diretório de mídia.
        }
      }

      const conversations = Array.from(convMap.values())
        .map(({ _seenPaths, ...item }) => item)
        .sort((a, b) => (b.mediaBytes - a.mediaBytes) || (b.messageCount - a.messageCount) || a.title.localeCompare(b.title));

      const totalMediaCount = photoCount + videoCount + audioCount;
      const totalMediaBytes = photoBytes + videoBytes + audioBytes;
      const totalBytes = dbBytes + totalMediaBytes;

      return {
        dbBytes,
        photoCount,
        photoBytes,
        videoCount,
        videoBytes,
        audioCount,
        audioBytes,
        totalMediaCount,
        totalMediaBytes,
        messageCount,
        conversationCount,
        totalBytes,
        dbPath,
        mediaDir,
        conversations
      };
    },
    clearConversationMedia(conversationId) {
      const id = sanitizeId(conversationId);
      if (!id) return { removedFiles: 0, freedBytes: 0 };
      let mediaPaths = [];
      withTransaction(() => {
        mediaPaths = stmtGetConversationMediaPaths.all(id)
          .map(row => row.media_path ? String(row.media_path) : '')
          .filter(Boolean);
        stmtClearConversationMediaRows.run(id);
      });
      let removedFiles = 0;
      let freedBytes = 0;
      for (const mediaPath of new Set(mediaPaths)) {
        const result = removeMediaFileSafely(mediaPath);
        removedFiles += result.removed;
        freedBytes += result.freedBytes;
      }
      return { removedFiles, freedBytes };
    },
    clearAllMedia() {
      withTransaction(() => {
        stmtClearAllMediaRows.run();
      });
      const result = clearAllFilesInMediaDir();
      compactDatabase();
      return result;
    },
    clearAllLocalData() {
      withTransaction(() => {
        stmtDeleteAllMessages.run();
        stmtDeleteAllConversations.run();
      });
      clearAllFilesInMediaDir();
      compactDatabase();
      return { ok: true };
    },
    close() {
      if (closed) return;
      closed = true;
      database.close();
    }
  };
}

const IPC_CHANNELS = Object.freeze({
  listConversations: 'screenlink:messages:list-conversations',
  upsertConversation: 'screenlink:messages:upsert-conversation',
  getMessages: 'screenlink:messages:get-messages',
  getMessagesPage: 'screenlink:messages:get-messages-page',
  searchMessages: 'screenlink:messages:search-messages',
  listMediaAndLinks: 'screenlink:messages:list-media-and-links',
  getMessagesAround: 'screenlink:messages:get-messages-around',
  saveMessage: 'screenlink:messages:save-message',
  saveMedia: 'screenlink:messages:save-media',
  readMedia: 'screenlink:messages:read-media',
  updateMessageMedia: 'screenlink:messages:update-message-media',
  toggleReaction: 'screenlink:messages:toggle-reaction',
  deleteMessage: 'screenlink:messages:delete-message',
  updateDelivery: 'screenlink:messages:update-delivery',
  markRead: 'screenlink:messages:mark-read',
  readReceipt: 'screenlink:messages:read-receipt',
  clearConversation: 'screenlink:messages:clear-conversation',
  getStorageStats: 'screenlink:messages:get-storage-stats',
  clearConversationMedia: 'screenlink:messages:clear-conversation-media',
  clearAllMedia: 'screenlink:messages:clear-all-media',
  clearAllLocalData: 'screenlink:messages:clear-all-data',
  openStorageFolder: 'screenlink:messages:open-storage-folder'
});

export function registerMessagesDbIpc({
  ipcMain,
  getDbPath,
  isTrustedSender = () => true,
  openPath,
  showItemInFolder
}) {
  let db = null;

  function ensureDb() {
    if (!db) {
      const dbPath = typeof getDbPath === 'function' ? getDbPath() : getDbPath;
      db = createMessagesDb(dbPath);
    }
    return db;
  }

  function assertTrusted(event) {
    if (!isTrustedSender(event)) {
      throw new Error('Origem não autorizada para acessar o banco local de mensagens.');
    }
  }

  ipcMain.handle(IPC_CHANNELS.listConversations, event => {
    assertTrusted(event);
    return ensureDb().listConversations();
  });

  ipcMain.handle(IPC_CHANNELS.upsertConversation, (event, input) => {
    assertTrusted(event);
    return ensureDb().upsertConversation(input);
  });

  ipcMain.handle(IPC_CHANNELS.getMessages, (event, conversationId, limit) => {
    assertTrusted(event);
    return ensureDb().getMessages(conversationId, limit);
  });

  ipcMain.handle(IPC_CHANNELS.getMessagesPage, (event, conversationId, options) => {
    assertTrusted(event);
    return ensureDb().getMessagesPage(conversationId, options);
  });

  ipcMain.handle(IPC_CHANNELS.searchMessages, (event, conversationId, query, options) => {
    assertTrusted(event);
    return ensureDb().searchMessages(conversationId, query, options);
  });

  ipcMain.handle(IPC_CHANNELS.listMediaAndLinks, (event, conversationId, options) => {
    assertTrusted(event);
    return ensureDb().listMediaAndLinks(conversationId, options);
  });

  ipcMain.handle(IPC_CHANNELS.getMessagesAround, (event, conversationId, messageId, options) => {
    assertTrusted(event);
    return ensureDb().getMessagesAround(conversationId, messageId, options);
  });

  ipcMain.handle(IPC_CHANNELS.saveMessage, (event, message, options) => {
    assertTrusted(event);
    return ensureDb().saveMessage(message, options);
  });

  ipcMain.handle(IPC_CHANNELS.saveMedia, (event, mediaId, bytes, mime) => {
    assertTrusted(event);
    return ensureDb().saveMedia(mediaId, bytes, mime);
  });

  ipcMain.handle(IPC_CHANNELS.readMedia, (event, mediaPath) => {
    assertTrusted(event);
    return ensureDb().readMedia(mediaPath);
  });

  ipcMain.handle(IPC_CHANNELS.updateMessageMedia, (event, messageId, patch) => {
    assertTrusted(event);
    return ensureDb().updateMessageMedia(messageId, patch);
  });

  ipcMain.handle(IPC_CHANNELS.toggleReaction, (event, messageId, emoji, userId) => {
    assertTrusted(event);
    return ensureDb().toggleReaction(messageId, emoji, userId);
  });

  ipcMain.handle(IPC_CHANNELS.deleteMessage, (event, messageId) => {
    assertTrusted(event);
    return ensureDb().deleteMessage(messageId);
  });

  ipcMain.handle(IPC_CHANNELS.updateDelivery, (event, messageId, delivery) => {
    assertTrusted(event);
    return ensureDb().updateDelivery(messageId, delivery);
  });

  ipcMain.handle(IPC_CHANNELS.readReceipt, (event, conversationId, ownerId, ids) => {
    if (!isTrustedSender(event)) return false;
    return ensureDb().readReceipt(conversationId, ownerId, ids);
  });
  ipcMain.handle(IPC_CHANNELS.markRead, (event, conversationId, latestId) => {
    assertTrusted(event);
    return ensureDb().markRead(conversationId, latestId);
  });

  ipcMain.handle(IPC_CHANNELS.clearConversation, (event, conversationId) => {
    assertTrusted(event);
    return ensureDb().clearConversation(conversationId);
  });

  ipcMain.handle(IPC_CHANNELS.getStorageStats, event => {
    assertTrusted(event);
    return ensureDb().getStorageStats();
  });

  ipcMain.handle(IPC_CHANNELS.clearConversationMedia, (event, conversationId) => {
    assertTrusted(event);
    return ensureDb().clearConversationMedia(conversationId);
  });

  ipcMain.handle(IPC_CHANNELS.clearAllMedia, event => {
    assertTrusted(event);
    return ensureDb().clearAllMedia();
  });

  ipcMain.handle(IPC_CHANNELS.clearAllLocalData, event => {
    assertTrusted(event);
    return ensureDb().clearAllLocalData();
  });

  async function handleOpenStorageFolder(target) {
    const mode = target === 'db' ? 'db' : 'media';
    const { dbPath: resolvedDbPath, mediaDir: resolvedMediaDir } = ensureDb().getPaths();
    try {
      if (mode === 'db') {
        if (typeof showItemInFolder !== 'function') {
          return { ok: false, error: 'Abertura de pasta indisponível.' };
        }
        await showItemInFolder(resolvedDbPath);
        return { ok: true, path: resolvedDbPath };
      }
      mkdirSync(resolvedMediaDir, { recursive: true });
      if (typeof openPath !== 'function') {
        return { ok: false, error: 'Abertura de pasta indisponível.' };
      }
      const err = await openPath(resolvedMediaDir);
      if (typeof err === 'string' && err.trim()) {
        return { ok: false, error: err.trim(), path: resolvedMediaDir };
      }
      return { ok: true, path: resolvedMediaDir };
    } catch (error) {
      return {
        ok: false,
        error: error instanceof Error ? error.message : String(error)
      };
    }
  }

  ipcMain.handle(IPC_CHANNELS.openStorageFolder, (event, target = 'media') => {
    assertTrusted(event);
    return handleOpenStorageFolder(target);
  });

  return () => {
    for (const channel of Object.values(IPC_CHANNELS)) {
      ipcMain.removeHandler(channel);
    }
    db?.close();
    db = null;
  };
}
