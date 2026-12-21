import {
  paginateMessagesPage,
  queryMediaAndLinks,
  queryMessagesAround,
  querySearchMessages,
  type MediaAndLinksKind,
  type MediaAndLinksResult,
  type MessageCursor,
  type MessagesAroundResult,
  type MessagesPageResult,
  type SearchMessagesResult
} from './messageQueryHelpers';

export type {
  MediaAndLinksKind,
  MediaAndLinksResult,
  MessageCursor,
  MessagesAroundResult,
  MessagesPageResult,
  SearchMessagesResult
};

export type MessagesPageOptions = {
  limit?: number;
  beforeSentAt?: number;
  beforeId?: string;
};

export type SearchMessagesOptions = {
  limit?: number;
  beforeSentAt?: number;
  beforeId?: string;
};

export type ListMediaAndLinksOptions = {
  kind?: MediaAndLinksKind;
  limit?: number;
  beforeSentAt?: number;
  beforeId?: string;
  dateFrom?: number;
  dateTo?: number;
};

export type MessagesAroundOptions = {
  beforeLimit?: number;
  afterLimit?: number;
};

export type LocalConversationKind = 'dm' | 'room';

export type LocalMessageDelivery = 'pending' | 'sent' | 'delivered' | 'read' | 'failed';

export type LocalMediaKind = 'image' | 'video' | 'audio';

export type LocalMediaStatus = 'ready' | 'transferring' | 'missing';

export type LocalMediaAttachment = {
  id: string;
  kind: LocalMediaKind;
  mime: string;
  path?: string;
  name?: string;
  size?: number;
  width?: number;
  height?: number;
  durationMs?: number;
  thumbBase64?: string;
  status: LocalMediaStatus;
  totalChunks?: number;
  relayPath?: string;
  relayKeyB64?: string;
  relayIvB64?: string;
};

export type LocalReplyPreview = {
  id: string;
  senderName: string;
  text: string;
};

export type LocalReactionsMap = Record<string, string[]>;

export type LocalConversation = {
  id: string;
  kind: LocalConversationKind;
  peerUserId: string | null;
  title: string;
  handle: string;
  avatar: string;
  lastMessageText: string;
  lastMessageAt: number;
  unreadCount: number;
  updatedAt: number;
};

export type LocalMessage = {
  id: string;
  conversationId: string;
  senderId: string;
  senderName: string;
  text: string;
  sentAt: number;
  system: boolean;
  delivery: LocalMessageDelivery | null;
  media?: LocalMediaAttachment;
  replyTo?: LocalReplyPreview;
  reactions?: LocalReactionsMap;
};

export type UpsertConversationInput = {
  id: string;
  kind?: LocalConversationKind;
  peerUserId?: string | null;
  title?: string;
  handle?: string;
  avatar?: string;
  forceAvatar?: boolean;
  lastMessageText?: string;
  lastMessageAt?: number;
  unreadCount?: number;
  updatedAt?: number;
};

export type SaveMessageOptions = {
  incrementUnread?: boolean;
  conversationMeta?: {
    kind?: LocalConversationKind;
    peerUserId?: string | null;
    title?: string;
    handle?: string;
    avatar?: string;
    forceAvatar?: boolean;
  };
};

export type SaveMessageResult = {
  inserted: boolean;
  message: LocalMessage;
  conversation: LocalConversation;
};

export type ConversationStorageItem = {
  id: string;
  title: string;
  handle: string;
  avatar: string;
  kind: LocalConversationKind;
  messageCount: number;
  mediaCount: number;
  mediaBytes: number;
};

export type LocalStorageStats = {
  dbBytes: number;
  photoCount: number;
  photoBytes: number;
  videoCount: number;
  videoBytes: number;
  audioCount: number;
  audioBytes: number;
  totalMediaCount: number;
  totalMediaBytes: number;
  messageCount: number;
  conversationCount: number;
  totalBytes: number;
  dbPath: string;
  mediaDir: string;
  conversations: ConversationStorageItem[];
};

type ScreenLinkMessagesDbBridge = {
  listConversations: () => Promise<LocalConversation[]>;
  upsertConversation: (input: UpsertConversationInput) => Promise<LocalConversation>;
  getMessages: (conversationId: string, limit?: number) => Promise<LocalMessage[]>;
  getMessagesPage?: (conversationId: string, options?: MessagesPageOptions) => Promise<MessagesPageResult<LocalMessage>>;
  searchMessages?: (conversationId: string, query: string, options?: SearchMessagesOptions) => Promise<SearchMessagesResult<LocalMessage>>;
  listMediaAndLinks?: (conversationId: string, options?: ListMediaAndLinksOptions) => Promise<MediaAndLinksResult<LocalMessage>>;
  getMessagesAround?: (conversationId: string, messageId: string, options?: MessagesAroundOptions) => Promise<MessagesAroundResult<LocalMessage>>;
  saveMessage: (message: LocalMessage, options?: SaveMessageOptions) => Promise<SaveMessageResult>;
  saveMedia: (mediaId: string, bytes: Uint8Array, mime: string) => Promise<{ mediaPath: string; size: number }>;
  readMedia: (mediaPath: string) => Promise<Uint8Array | null>;
  updateMessageMedia: (messageId: string, patch: Partial<LocalMediaAttachment>) => Promise<boolean>;
  toggleReaction: (messageId: string, emoji: string, userId: string) => Promise<LocalReactionsMap>;
  deleteMessage: (messageId: string) => Promise<{ deleted: boolean; conversationId?: string }>;
  updateDelivery: (messageId: string, delivery: LocalMessageDelivery | null) => Promise<boolean>;
  markRead: (conversationId: string, latestId?: string) => Promise<boolean>;
  readReceipt: (conversationId: string, ownerId: string, ids: string[]) => Promise<boolean>;
  clearConversation: (conversationId: string) => Promise<boolean>;
  getStorageStats: () => Promise<LocalStorageStats>;
  clearConversationMedia: (conversationId: string) => Promise<{ removedFiles: number; freedBytes: number }>;
  clearAllMedia: () => Promise<{ removedFiles: number; freedBytes: number }>;
  clearAllLocalData: () => Promise<{ ok: boolean }>;
  openStorageFolder: (target: 'media' | 'db') => Promise<{ ok: boolean; path?: string; error?: string }>;
};

declare global {
  interface Window {
    screenLinkMessagesDb?: ScreenLinkMessagesDbBridge;
  }
}

export function dmConversationId(peerUserId: string): string {
  return `dm:${peerUserId.trim()}`;
}

export function roomConversationId(roomId: string): string {
  return `room:${roomId.trim()}`;
}

export function localStorageBackendKind(): 'sqlite' | 'indexeddb' {
  return typeof window !== 'undefined' && window.screenLinkMessagesDb ? 'sqlite' : 'indexeddb';
}

const IDB_NAME = 'screenlink-local-messages-v1';
const IDB_VERSION = 2;
const STORE_CONVERSATIONS = 'conversations';
const STORE_MESSAGES = 'messages';
const STORE_MEDIA_BLOBS = 'mediaBlobs';
const INDEX_MESSAGES_CONV_TIME = 'by_conversation_time';

const ALLOWED_KINDS = new Set<LocalConversationKind>(['dm', 'room']);
const ALLOWED_DELIVERIES = new Set<LocalMessageDelivery>(['pending', 'sent', 'delivered', 'read', 'failed']);
const ALLOWED_MEDIA_KINDS = new Set<LocalMediaKind>(['image', 'video', 'audio']);
const ALLOWED_MEDIA_STATUSES = new Set<LocalMediaStatus>(['ready', 'transferring', 'missing']);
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

const MIME_TO_EXT: Record<string, string> = {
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
};

type MediaBlobRecord = {
  path: string;
  mime: string;
  bytes: Uint8Array;
  size: number;
  createdAt: number;
};

const mediaObjectUrlCache = new Map<string, string>();

function evictMediaObjectUrl(mediaPath: string | undefined): void {
  if (!mediaPath) return;
  const cached = mediaObjectUrlCache.get(mediaPath);
  if (cached) {
    mediaObjectUrlCache.delete(mediaPath);
    try {
      URL.revokeObjectURL(cached);
    } catch {
      // Ignora erro caso a URL já tenha sido revogada.
    }
  }
}

function evictAllMediaObjectUrls(): void {
  for (const url of mediaObjectUrlCache.values()) {
    try {
      URL.revokeObjectURL(url);
    } catch {
      // Ignora erro caso a URL já tenha sido revogada.
    }
  }
  mediaObjectUrlCache.clear();
}

const VIDEO_PATH_EXT = /\.(mp4|webm|mov|3gp|mkv)$/i;
const AUDIO_PATH_EXT = /\.(m4a|mp3|ogg|wav|aac|opus)$/i;

function stripControlChars(value: unknown): string {
  return String(value ?? '').replace(/[\u0000-\u001f\u007f]/g, '');
}

function sanitizeId(value: unknown): string {
  return stripControlChars(value).trim().slice(0, MAX_ID_LENGTH);
}

function sanitizeKind(value: unknown, fallbackId = ''): LocalConversationKind {
  if (typeof value === 'string' && ALLOWED_KINDS.has(value as LocalConversationKind)) {
    return value as LocalConversationKind;
  }
  return fallbackId.startsWith('room:') ? 'room' : 'dm';
}

function sanitizeTitle(value: unknown, fallback = 'Conversa'): string {
  return stripControlChars(value).trim().slice(0, MAX_TITLE_LENGTH) || fallback;
}

function sanitizeSenderName(value: unknown): string {
  return stripControlChars(value).trim().slice(0, MAX_SENDER_NAME_LENGTH) || 'Participante';
}

function sanitizeHandle(value: unknown): string {
  return stripControlChars(value).trim().replace(/^@+/, '').slice(0, MAX_HANDLE_LENGTH);
}

function sanitizeAvatar(value: unknown): string {
  const avatar = String(value ?? '').trim();
  if (!avatar) return '';
  if (/^[a-z0-9-]{1,24}$/i.test(avatar)) return avatar;
  if (CUSTOM_AVATAR.test(avatar) && avatar.length <= MAX_AVATAR_LENGTH) return avatar;
  return '';
}

function sanitizeMessageText(value: unknown): string {
  return String(value ?? '')
    .replace(/\r\n?/g, '\n')
    .replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/g, '')
    .slice(0, MAX_MESSAGE_LENGTH);
}

function sanitizePreviewText(value: unknown): string {
  return sanitizeMessageText(value).replace(/\s+/g, ' ').trim().slice(0, MAX_PREVIEW_LENGTH);
}

function previewTextForMessage(text: string, mediaKind?: LocalMediaKind, mediaName?: string): string {
  const cleaned = sanitizePreviewText(text);
  if (cleaned) return cleaned;
  if (mediaKind === 'video') return '🎬 Vídeo';
  if (mediaKind === 'audio') return '🎤 Áudio';
  if (mediaKind === 'image') return mediaName === 'screenlink-sticker.webp' ? 'Figurinha' : '📷 Foto';
  return '';
}

function sanitizeTimestamp(value: unknown, fallback = 0): number {
  const num = Number(value);
  if (!Number.isFinite(num) || num < 0) return fallback;
  return Math.trunc(num);
}

function sanitizeOptionalInt(value: unknown): number | undefined {
  if (value === null || value === undefined) return undefined;
  const num = Number(value);
  if (!Number.isFinite(num) || num < 0) return undefined;
  return Math.trunc(num);
}

function sanitizeUnreadCount(value: unknown, fallback = 0): number {
  const num = Number(value);
  if (!Number.isFinite(num) || num < 0) return fallback;
  return Math.trunc(num);
}

function sanitizeDelivery(value: unknown): LocalMessageDelivery | null {
  if (value === null || value === undefined || value === '') return null;
  if (typeof value === 'string' && ALLOWED_DELIVERIES.has(value as LocalMessageDelivery)) {
    return value as LocalMessageDelivery;
  }
  throw new Error(`Status de entrega inválido: ${String(value)}`);
}

function sanitizeLimit(value: unknown): number {
  const num = Number(value);
  if (!Number.isFinite(num)) return DEFAULT_MESSAGE_LIMIT;
  return Math.min(MAX_MESSAGE_LIMIT, Math.max(1, Math.trunc(num)));
}

function sanitizeMediaMime(value: unknown): string {
  return stripControlChars(value).trim().toLowerCase().split(';')[0]!.trim().slice(0, MAX_MEDIA_MIME_LENGTH);
}

function extensionForMime(mime: string): string {
  const normalized = sanitizeMediaMime(mime);
  if (MIME_TO_EXT[normalized]) return MIME_TO_EXT[normalized];
  if (normalized.startsWith('image/')) return 'img';
  if (normalized.startsWith('video/')) return 'mp4';
  if (normalized.startsWith('audio/')) return 'm4a';
  return 'bin';
}

function sanitizeMediaThumb(value: unknown): string | undefined {
  if (typeof value !== 'string') return undefined;
  const trimmed = value.trim();
  if (!trimmed) return undefined;
  if (MEDIA_THUMB_DATA_URL.test(trimmed) && trimmed.length <= MAX_THUMB_LENGTH) return trimmed;
  return undefined;
}

function sanitizeMediaRelayPath(value: unknown): string | undefined {
  if (typeof value !== 'string') return undefined;
  const trimmed = value.trim();
  if (!trimmed || !SAFE_MEDIA_RELAY_PATH.test(trimmed)) return undefined;
  return trimmed;
}

function sanitizeMediaRelayKey(value: unknown): string | undefined {
  if (typeof value !== 'string') return undefined;
  const trimmed = value.trim();
  if (trimmed.length < 40 || trimmed.length > 64 || !SAFE_RELAY_B64.test(trimmed)) return undefined;
  return trimmed;
}

function sanitizeMediaRelayIv(value: unknown): string | undefined {
  if (typeof value !== 'string') return undefined;
  const trimmed = value.trim();
  if (trimmed.length < 12 || trimmed.length > 32 || !SAFE_RELAY_B64.test(trimmed)) return undefined;
  return trimmed;
}

function sanitizeMediaAttachment(raw: LocalMediaAttachment | undefined): LocalMediaAttachment | undefined {
  if (!raw || typeof raw !== 'object') return undefined;
  const id = String(raw.id ?? '').trim();
  if (!SAFE_MEDIA_ID.test(id) || !ALLOWED_MEDIA_KINDS.has(raw.kind)) return undefined;
  const status: LocalMediaStatus = ALLOWED_MEDIA_STATUSES.has(raw.status)
    ? raw.status
    : (raw.path ? 'ready' : 'transferring');
  const out: LocalMediaAttachment = {
    id,
    kind: raw.kind,
    mime: sanitizeMediaMime(raw.mime) || (raw.kind === 'video' ? 'video/mp4' : raw.kind === 'audio' ? 'audio/mp4' : 'image/jpeg'),
    status
  };
  if (typeof raw.path === 'string' && raw.path.trim()) out.path = raw.path.trim();
  if (typeof raw.name === 'string' && raw.name.trim()) {
    out.name = stripControlChars(raw.name).replace(/[\\/]/g, '_').trim().slice(0, MAX_MEDIA_NAME_LENGTH);
  }
  const size = sanitizeOptionalInt(raw.size);
  if (size !== undefined) out.size = size;
  const width = sanitizeOptionalInt(raw.width);
  if (width !== undefined) out.width = width;
  const height = sanitizeOptionalInt(raw.height);
  if (height !== undefined) out.height = height;
  const durationMs = sanitizeOptionalInt(raw.durationMs);
  if (durationMs !== undefined) out.durationMs = durationMs;
  const thumb = sanitizeMediaThumb(raw.thumbBase64);
  if (thumb) out.thumbBase64 = thumb;
  const totalChunks = sanitizeOptionalInt(raw.totalChunks);
  if (totalChunks !== undefined) out.totalChunks = totalChunks;
  const relayPath = sanitizeMediaRelayPath(raw.relayPath);
  if (relayPath) out.relayPath = relayPath;
  const relayKeyB64 = sanitizeMediaRelayKey(raw.relayKeyB64);
  if (relayKeyB64) out.relayKeyB64 = relayKeyB64;
  const relayIvB64 = sanitizeMediaRelayIv(raw.relayIvB64);
  if (relayIvB64) out.relayIvB64 = relayIvB64;
  return out;
}

function sanitizeReplyPreview(raw: LocalReplyPreview | undefined): LocalReplyPreview | undefined {
  if (!raw || typeof raw !== 'object') return undefined;
  const id = sanitizeId(raw.id);
  if (!id) return undefined;
  return {
    id,
    senderName: sanitizeSenderName(raw.senderName),
    text: sanitizePreviewText(raw.text)
  };
}

function sanitizeReactionEmoji(value: unknown): string {
  return stripControlChars(value).trim().slice(0, MAX_REACTION_EMOJI_LENGTH);
}

function sanitizeReactionsMap(raw: LocalReactionsMap | undefined): LocalReactionsMap | undefined {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return undefined;
  const out: LocalReactionsMap = {};
  let emojiCount = 0;
  for (const [emojiKey, users] of Object.entries(raw)) {
    if (emojiCount >= MAX_REACTIONS_PER_MESSAGE) break;
    const emoji = sanitizeReactionEmoji(emojiKey);
    if (!emoji || !Array.isArray(users)) continue;
    const cleanUsers: string[] = [];
    const seen = new Set<string>();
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
  return Object.keys(out).length > 0 ? out : undefined;
}

function openMessagesIndexedDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(IDB_NAME, IDB_VERSION);
    request.onupgradeneeded = () => {
      const db = request.result;
      if (!db.objectStoreNames.contains(STORE_CONVERSATIONS)) {
        db.createObjectStore(STORE_CONVERSATIONS, { keyPath: 'id' });
      }
      if (!db.objectStoreNames.contains(STORE_MESSAGES)) {
        const msgStore = db.createObjectStore(STORE_MESSAGES, { keyPath: 'id' });
        msgStore.createIndex(INDEX_MESSAGES_CONV_TIME, ['conversationId', 'sentAt'], { unique: false });
      }
      if (!db.objectStoreNames.contains(STORE_MEDIA_BLOBS)) {
        db.createObjectStore(STORE_MEDIA_BLOBS, { keyPath: 'path' });
      }
    };
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error ?? new Error('Não foi possível abrir o banco local de mensagens.'));
  });
}

function mergeConversation(existing: LocalConversation | undefined, input: UpsertConversationInput, now: number): LocalConversation {
  const id = sanitizeId(input.id);
  if (!id) throw new Error('ID de conversa obrigatório.');

  if (!existing) {
    const kind = sanitizeKind(input.kind, id);
    return {
      id,
      kind,
      peerUserId: input.peerUserId ? sanitizeId(input.peerUserId) || null : null,
      title: sanitizeTitle(input.title, kind === 'room' ? 'Sala' : 'Conversa'),
      handle: sanitizeHandle(input.handle),
      avatar: sanitizeAvatar(input.avatar),
      lastMessageText: input.lastMessageText !== undefined ? sanitizePreviewText(input.lastMessageText) : '',
      lastMessageAt: input.lastMessageAt !== undefined ? sanitizeTimestamp(input.lastMessageAt, 0) : 0,
      unreadCount: input.unreadCount !== undefined ? sanitizeUnreadCount(input.unreadCount, 0) : 0,
      updatedAt: input.updatedAt !== undefined ? sanitizeTimestamp(input.updatedAt, now) : now
    };
  }

  const existingAvatar = existing.avatar || '';
  let nextAvatar = existingAvatar;
  if (input.avatar !== undefined) {
    const incomingAvatar = sanitizeAvatar(input.avatar);
    const keepExistingLocal =
      existingAvatar.startsWith('data:image/') &&
      !incomingAvatar.startsWith('data:image/') &&
      input.forceAvatar !== true;
    nextAvatar = keepExistingLocal ? existingAvatar : incomingAvatar;
  }

  return {
    id,
    kind: input.kind !== undefined ? sanitizeKind(input.kind, id) : existing.kind,
    peerUserId: input.peerUserId !== undefined ? (input.peerUserId ? sanitizeId(input.peerUserId) || null : null) : existing.peerUserId,
    title: input.title !== undefined ? sanitizeTitle(input.title, existing.title || 'Conversa') : existing.title,
    handle: input.handle !== undefined ? sanitizeHandle(input.handle) : existing.handle,
    avatar: nextAvatar,
    lastMessageText: input.lastMessageText !== undefined ? sanitizePreviewText(input.lastMessageText) : existing.lastMessageText,
    lastMessageAt: input.lastMessageAt !== undefined ? sanitizeTimestamp(input.lastMessageAt, existing.lastMessageAt) : existing.lastMessageAt,
    unreadCount: input.unreadCount !== undefined ? sanitizeUnreadCount(input.unreadCount, existing.unreadCount) : existing.unreadCount,
    updatedAt: input.updatedAt !== undefined ? sanitizeTimestamp(input.updatedAt, now) : Math.max(existing.updatedAt, now)
  };
}

function idbReq<T>(request: IDBRequest<T>): Promise<T> {
  return new Promise((resolve, reject) => {
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error ?? new Error('Erro na operação IndexedDB.'));
  });
}

function awaitTx(tx: IDBTransaction): Promise<void> {
  return new Promise((resolve, reject) => {
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error ?? new Error('Transação IndexedDB falhou.'));
    tx.onabort = () => reject(tx.error ?? new Error('Transação IndexedDB cancelada.'));
  });
}

async function idbListConversations(): Promise<LocalConversation[]> {
  const db = await openMessagesIndexedDb();
  try {
    const tx = db.transaction(STORE_CONVERSATIONS, 'readonly');
    const rows = (await idbReq(tx.objectStore(STORE_CONVERSATIONS).getAll())) as LocalConversation[];
    rows.sort((a, b) => (b.lastMessageAt - a.lastMessageAt) || (b.updatedAt - a.updatedAt));
    return rows;
  } finally {
    db.close();
  }
}

async function idbUpsertConversation(input: UpsertConversationInput): Promise<LocalConversation> {
  const db = await openMessagesIndexedDb();
  try {
    const id = sanitizeId(input.id);
    if (!id) throw new Error('ID de conversa obrigatório.');
    const tx = db.transaction(STORE_CONVERSATIONS, 'readwrite');
    const store = tx.objectStore(STORE_CONVERSATIONS);
    const existing = (await idbReq(store.get(id))) as LocalConversation | undefined;
    const next = mergeConversation(existing, { ...input, id }, Date.now());
    store.put(next);
    await awaitTx(tx);
    return next;
  } finally {
    db.close();
  }
}

async function idbReadAllConversationMessages(conversationId: string): Promise<LocalMessage[]> {
  const id = sanitizeId(conversationId);
  if (!id) return [];
  const db = await openMessagesIndexedDb();
  try {
    const tx = db.transaction(STORE_MESSAGES, 'readonly');
    const index = tx.objectStore(STORE_MESSAGES).index(INDEX_MESSAGES_CONV_TIME);
    const range = IDBKeyRange.bound([id, 0], [id, Number.MAX_SAFE_INTEGER]);
    const rows: LocalMessage[] = [];
    await new Promise<void>((resolve, reject) => {
      const request = index.openCursor(range, 'prev');
      request.onsuccess = () => {
        const cursor = request.result;
        if (!cursor) {
          resolve();
          return;
        }
        rows.push(cursor.value as LocalMessage);
        cursor.continue();
      };
      request.onerror = () => reject(request.error ?? new Error('Erro ao percorrer mensagens locais.'));
    });
    return rows;
  } finally {
    db.close();
  }
}

async function idbGetMessages(conversationId: string, limit = DEFAULT_MESSAGE_LIMIT): Promise<LocalMessage[]> {
  const id = sanitizeId(conversationId);
  if (!id) return [];
  const safeLimit = sanitizeLimit(limit);
  const db = await openMessagesIndexedDb();
  try {
    const tx = db.transaction(STORE_MESSAGES, 'readonly');
    const index = tx.objectStore(STORE_MESSAGES).index(INDEX_MESSAGES_CONV_TIME);
    const range = IDBKeyRange.bound([id, 0], [id, Number.MAX_SAFE_INTEGER]);
    const rows = (await idbReq(index.getAll(range))) as LocalMessage[];
    rows.sort((a, b) => a.sentAt - b.sentAt);
    return rows.length > safeLimit ? rows.slice(rows.length - safeLimit) : rows;
  } finally {
    db.close();
  }
}

async function idbGetMessagesPage(
  conversationId: string,
  options: MessagesPageOptions = {}
): Promise<MessagesPageResult<LocalMessage>> {
  const id = sanitizeId(conversationId);
  if (!id) return { messages: [], hasMore: false, nextCursor: null };
  const rows = await idbReadAllConversationMessages(id);
  return paginateMessagesPage(rows, options);
}

async function idbSearchMessages(
  conversationId: string,
  query: string,
  options: SearchMessagesOptions = {}
): Promise<SearchMessagesResult<LocalMessage>> {
  const id = sanitizeId(conversationId);
  if (!id || !String(query ?? '').trim()) {
    return { messages: [], totalMatches: 0, hasMore: false, nextCursor: null };
  }
  const rows = await idbReadAllConversationMessages(id);
  return querySearchMessages(rows, query, options);
}

async function idbListMediaAndLinks(
  conversationId: string,
  options: ListMediaAndLinksOptions = {}
): Promise<MediaAndLinksResult<LocalMessage>> {
  const id = sanitizeId(conversationId);
  if (!id) return { items: [], hasMore: false, nextCursor: null };
  const rows = await idbReadAllConversationMessages(id);
  return queryMediaAndLinks(rows, options);
}

async function idbGetMessagesAround(
  conversationId: string,
  messageId: string,
  options: MessagesAroundOptions = {}
): Promise<MessagesAroundResult<LocalMessage>> {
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
  const rows = await idbReadAllConversationMessages(id);
  return queryMessagesAround(rows, id, targetId, options);
}

async function idbSaveMessage(message: LocalMessage, options: SaveMessageOptions = {}): Promise<SaveMessageResult> {
  const id = sanitizeId(message.id);
  const conversationId = sanitizeId(message.conversationId);
  const senderId = sanitizeId(message.senderId);
  const senderName = sanitizeSenderName(message.senderName);
  const text = sanitizeMessageText(message.text);
  const sentAt = sanitizeTimestamp(message.sentAt, Date.now());
  const system = Boolean(message.system);
  const delivery = sanitizeDelivery(message.delivery);
  const media = sanitizeMediaAttachment(message.media);
  const replyTo = sanitizeReplyPreview(message.replyTo);
  const reactions = sanitizeReactionsMap(message.reactions);

  if (!id || !conversationId || !senderId) {
    throw new Error('Mensagem precisa de id, conversationId e senderId.');
  }
  if (!text.trim() && !media) {
    throw new Error('Mensagem vazia não pode ser salva.');
  }

  const preview = previewTextForMessage(text, media?.kind, media?.name);
  const db = await openMessagesIndexedDb();
  try {
    const tx = db.transaction([STORE_CONVERSATIONS, STORE_MESSAGES], 'readwrite');
    const convStore = tx.objectStore(STORE_CONVERSATIONS);
    const msgStore = tx.objectStore(STORE_MESSAGES);

    const existingMsg = (await idbReq(msgStore.get(id))) as LocalMessage | undefined;
    const inserted = !existingMsg;
    const storedMsg: LocalMessage = existingMsg ?? {
      id,
      conversationId,
      senderId,
      senderName,
      text,
      sentAt,
      system,
      delivery,
      ...(media ? { media } : {}),
      ...(replyTo ? { replyTo } : {}),
      ...(reactions ? { reactions } : {})
    };
    if (inserted) {
      msgStore.put(storedMsg);
    }

    const now = Date.now();
    const existingConv = (await idbReq(convStore.get(conversationId))) as LocalConversation | undefined;
    let conv = existingConv;

    if (!conv || options.conversationMeta) {
      const meta = options.conversationMeta;
      conv = mergeConversation(
        conv,
        {
          id: conversationId,
          kind: meta?.kind,
          peerUserId: meta?.peerUserId,
          title: meta?.title ?? (conv ? undefined : senderName),
          handle: meta?.handle,
          avatar: meta?.avatar,
          forceAvatar: meta?.forceAvatar
        },
        now
      );
    }

    if (inserted) {
      const prevLastAt = conv.lastMessageAt || 0;
      conv = {
        ...conv,
        lastMessageText: sentAt >= prevLastAt ? preview : conv.lastMessageText,
        lastMessageAt: Math.max(prevLastAt, sentAt),
        unreadCount: (conv.unreadCount || 0) + (options.incrementUnread ? 1 : 0),
        updatedAt: Math.max(conv.updatedAt || 0, now, sentAt)
      };
    }

    convStore.put(conv);
    await awaitTx(tx);
    return { inserted, message: storedMsg, conversation: conv };
  } finally {
    db.close();
  }
}

async function idbSaveMedia(mediaId: string, bytes: Uint8Array, mime: string): Promise<{ mediaPath: string; size: number }> {
  const safeId = String(mediaId ?? '').trim();
  if (!SAFE_MEDIA_ID.test(safeId)) {
    throw new Error('ID de mídia inválido.');
  }
  if (!(bytes instanceof Uint8Array) || bytes.byteLength === 0) {
    throw new Error('Arquivo de mídia vazio.');
  }
  if (bytes.byteLength > MAX_MEDIA_BYTES) {
    throw new Error(`Arquivo de mídia excede o limite de ${Math.round(MAX_MEDIA_BYTES / (1024 * 1024))} MB.`);
  }
  const safeMime = sanitizeMediaMime(mime) || 'application/octet-stream';
  const ext = extensionForMime(safeMime);
  const mediaPath = `idb-media:${safeId}.${ext}`;
  const storedBytes = new Uint8Array(bytes.byteLength);
  storedBytes.set(bytes);

  const db = await openMessagesIndexedDb();
  try {
    const tx = db.transaction(STORE_MEDIA_BLOBS, 'readwrite');
    const store = tx.objectStore(STORE_MEDIA_BLOBS);
    const record: MediaBlobRecord = {
      path: mediaPath,
      mime: safeMime,
      bytes: storedBytes,
      size: storedBytes.byteLength,
      createdAt: Date.now()
    };
    store.put(record);
    await awaitTx(tx);
    return { mediaPath, size: storedBytes.byteLength };
  } finally {
    db.close();
  }
}

async function idbReadMedia(mediaPath: string): Promise<Uint8Array | null> {
  if (!mediaPath || typeof mediaPath !== 'string') return null;
  const db = await openMessagesIndexedDb();
  try {
    const tx = db.transaction(STORE_MEDIA_BLOBS, 'readonly');
    const record = (await idbReq(tx.objectStore(STORE_MEDIA_BLOBS).get(mediaPath))) as MediaBlobRecord | undefined;
    if (!record || !record.bytes) return null;
    if (record.bytes instanceof Uint8Array) return record.bytes;
    return new Uint8Array(record.bytes as ArrayBuffer);
  } finally {
    db.close();
  }
}

async function idbUpdateMessageMedia(messageId: string, patch: Partial<LocalMediaAttachment>): Promise<boolean> {
  const id = sanitizeId(messageId);
  if (!id) throw new Error('ID de mensagem obrigatório.');
  const db = await openMessagesIndexedDb();
  try {
    const tx = db.transaction(STORE_MESSAGES, 'readwrite');
    const store = tx.objectStore(STORE_MESSAGES);
    const existing = (await idbReq(store.get(id))) as LocalMessage | undefined;
    if (!existing || !existing.media) {
      await awaitTx(tx);
      return false;
    }
    const nextMedia: LocalMediaAttachment = { ...existing.media };
    if ('path' in patch) {
      if (patch.path) nextMedia.path = patch.path;
      else delete nextMedia.path;
    }
    if ('status' in patch && patch.status && ALLOWED_MEDIA_STATUSES.has(patch.status)) {
      nextMedia.status = patch.status;
    }
    if ('size' in patch) {
      const size = sanitizeOptionalInt(patch.size);
      if (size !== undefined) nextMedia.size = size;
      else delete nextMedia.size;
    }
    if ('width' in patch) {
      const width = sanitizeOptionalInt(patch.width);
      if (width !== undefined) nextMedia.width = width;
      else delete nextMedia.width;
    }
    if ('height' in patch) {
      const height = sanitizeOptionalInt(patch.height);
      if (height !== undefined) nextMedia.height = height;
      else delete nextMedia.height;
    }
    if ('durationMs' in patch) {
      const durationMs = sanitizeOptionalInt(patch.durationMs);
      if (durationMs !== undefined) nextMedia.durationMs = durationMs;
      else delete nextMedia.durationMs;
    }
    if ('thumbBase64' in patch) {
      const thumb = sanitizeMediaThumb(patch.thumbBase64);
      if (thumb) nextMedia.thumbBase64 = thumb;
      else delete nextMedia.thumbBase64;
    }
    if ('totalChunks' in patch) {
      const totalChunks = sanitizeOptionalInt(patch.totalChunks);
      if (totalChunks !== undefined) nextMedia.totalChunks = totalChunks;
      else delete nextMedia.totalChunks;
    }
    if ('relayPath' in patch) {
      const relayPath = sanitizeMediaRelayPath(patch.relayPath);
      if (relayPath) nextMedia.relayPath = relayPath;
      else delete nextMedia.relayPath;
    }
    if ('relayKeyB64' in patch) {
      const relayKeyB64 = sanitizeMediaRelayKey(patch.relayKeyB64);
      if (relayKeyB64) nextMedia.relayKeyB64 = relayKeyB64;
      else delete nextMedia.relayKeyB64;
    }
    if ('relayIvB64' in patch) {
      const relayIvB64 = sanitizeMediaRelayIv(patch.relayIvB64);
      if (relayIvB64) nextMedia.relayIvB64 = relayIvB64;
      else delete nextMedia.relayIvB64;
    }
    store.put({ ...existing, media: nextMedia });
    await awaitTx(tx);
    return true;
  } finally {
    db.close();
  }
}

async function idbToggleReaction(messageId: string, emoji: string, userId: string): Promise<LocalReactionsMap> {
  const id = sanitizeId(messageId);
  const safeEmoji = sanitizeReactionEmoji(emoji);
  const safeUserId = sanitizeId(userId);
  if (!id || !safeEmoji || !safeUserId) {
    throw new Error('Reação precisa de messageId, emoji e userId.');
  }
  const db = await openMessagesIndexedDb();
  try {
    const tx = db.transaction(STORE_MESSAGES, 'readwrite');
    const store = tx.objectStore(STORE_MESSAGES);
    const existing = (await idbReq(store.get(id))) as LocalMessage | undefined;
    if (!existing) {
      await awaitTx(tx);
      return {};
    }
    const reactions: LocalReactionsMap = { ...(sanitizeReactionsMap(existing.reactions) ?? {}) };
    const current = Array.isArray(reactions[safeEmoji]) ? [...reactions[safeEmoji]] : [];
    const idx = current.indexOf(safeUserId);
    if (idx >= 0) {
      current.splice(idx, 1);
      if (current.length === 0) delete reactions[safeEmoji];
      else reactions[safeEmoji] = current;
    } else if (Object.keys(reactions).length < MAX_REACTIONS_PER_MESSAGE || reactions[safeEmoji]) {
      if (current.length < MAX_USERS_PER_REACTION) {
        current.push(safeUserId);
        reactions[safeEmoji] = current;
      }
    }
    const nextMsg: LocalMessage = { ...existing };
    if (Object.keys(reactions).length > 0) nextMsg.reactions = reactions;
    else delete nextMsg.reactions;
    store.put(nextMsg);
    await awaitTx(tx);
    return reactions;
  } finally {
    db.close();
  }
}

async function idbDeleteMessage(messageId: string): Promise<{ deleted: boolean; conversationId?: string }> {
  const id = sanitizeId(messageId);
  if (!id) return { deleted: false };
  const db = await openMessagesIndexedDb();
  let removedMediaPath: string | undefined;
  try {
    const tx = db.transaction([STORE_CONVERSATIONS, STORE_MESSAGES, STORE_MEDIA_BLOBS], 'readwrite');
    const convStore = tx.objectStore(STORE_CONVERSATIONS);
    const msgStore = tx.objectStore(STORE_MESSAGES);
    const mediaStore = tx.objectStore(STORE_MEDIA_BLOBS);

    const existing = (await idbReq(msgStore.get(id))) as LocalMessage | undefined;
    if (!existing) {
      await awaitTx(tx);
      return { deleted: false };
    }
    const conversationId = existing.conversationId;
    removedMediaPath = existing.media?.path;
    msgStore.delete(id);
    if (removedMediaPath) {
      mediaStore.delete(removedMediaPath);
    }

    const index = msgStore.index(INDEX_MESSAGES_CONV_TIME);
    const range = IDBKeyRange.bound([conversationId, 0], [conversationId, Number.MAX_SAFE_INTEGER]);
    const remaining = (await idbReq(index.getAll(range))) as LocalMessage[];
    remaining.sort((a, b) => a.sentAt - b.sentAt);
    const latest = remaining.length > 0 ? remaining[remaining.length - 1] : undefined;

    const conv = (await idbReq(convStore.get(conversationId))) as LocalConversation | undefined;
    if (conv) {
      convStore.put({
        ...conv,
        lastMessageText: latest ? previewTextForMessage(latest.text, latest.media?.kind, latest.media?.name) : '',
        lastMessageAt: latest ? latest.sentAt : 0,
        updatedAt: Math.max(conv.updatedAt || 0, Date.now())
      });
    }

    await awaitTx(tx);
    evictMediaObjectUrl(removedMediaPath);
    return { deleted: true, conversationId };
  } finally {
    db.close();
  }
}

async function idbUpdateDelivery(messageId: string, delivery: LocalMessageDelivery | null): Promise<boolean> {
  const id = sanitizeId(messageId);
  if (!id) throw new Error('ID de mensagem obrigatório.');
  const nextDelivery = sanitizeDelivery(delivery);
  const db = await openMessagesIndexedDb();
  try {
    const tx = db.transaction(STORE_MESSAGES, 'readwrite');
    const store = tx.objectStore(STORE_MESSAGES);
    const existing = (await idbReq(store.get(id))) as LocalMessage | undefined;
    if (!existing) {
      await awaitTx(tx);
      return false;
    }
    if (existing.delivery !== 'read') store.put({ ...existing, delivery: nextDelivery });
    await awaitTx(tx);
    return true;
  } finally {
    db.close();
  }
}

async function idbMarkRead(conversationId: string, latestId?: string): Promise<boolean> {
  const id = sanitizeId(conversationId);
  if (!id) return false;
  const db = await openMessagesIndexedDb();
  try {
    const tx = db.transaction([STORE_CONVERSATIONS, STORE_MESSAGES], 'readwrite');
    const store = tx.objectStore(STORE_CONVERSATIONS);
    if (latestId) {
      const range = IDBKeyRange.bound([id, 0], [id, Number.MAX_SAFE_INTEGER]);
      const tail = await idbReq(tx.objectStore(STORE_MESSAGES).index(INDEX_MESSAGES_CONV_TIME).openKeyCursor(range, 'prev'));
      if (tail?.primaryKey !== latestId) return false;
    }
    const existing = (await idbReq(store.get(id))) as LocalConversation | undefined;
    if (!existing) {
      await awaitTx(tx);
      return false;
    }
    store.put({ ...existing, unreadCount: 0 });
    await awaitTx(tx);
    return true;
  } finally {
    db.close();
  }
}

async function idbClearConversation(conversationId: string): Promise<boolean> {
  const id = sanitizeId(conversationId);
  if (!id) return false;
  const db = await openMessagesIndexedDb();
  const removedMediaPaths: string[] = [];
  try {
    const tx = db.transaction([STORE_CONVERSATIONS, STORE_MESSAGES, STORE_MEDIA_BLOBS], 'readwrite');
    const convStore = tx.objectStore(STORE_CONVERSATIONS);
    const msgStore = tx.objectStore(STORE_MESSAGES);
    const mediaStore = tx.objectStore(STORE_MEDIA_BLOBS);
    const index = msgStore.index(INDEX_MESSAGES_CONV_TIME);
    const range = IDBKeyRange.bound([id, 0], [id, Number.MAX_SAFE_INTEGER]);

    const messages = (await idbReq(index.getAll(range))) as LocalMessage[];
    for (const msg of messages) {
      if (msg.media?.path) {
        removedMediaPaths.push(msg.media.path);
        mediaStore.delete(msg.media.path);
      }
      msgStore.delete(msg.id);
    }

    const existingConv = (await idbReq(convStore.get(id))) as LocalConversation | undefined;
    if (existingConv) {
      convStore.put({
        ...existingConv,
        lastMessageText: '',
        lastMessageAt: 0,
        unreadCount: 0,
        updatedAt: Date.now()
      });
    }

    await awaitTx(tx);
    for (const path of removedMediaPaths) {
      evictMediaObjectUrl(path);
    }
    return messages.length > 0 || Boolean(existingConv);
  } finally {
    db.close();
  }
}

async function idbGetStorageStats(): Promise<LocalStorageStats> {
  if (typeof indexedDB === 'undefined') {
    return {
      dbBytes: 0,
      photoCount: 0,
      photoBytes: 0,
      videoCount: 0,
      videoBytes: 0,
      audioCount: 0,
      audioBytes: 0,
      totalMediaCount: 0,
      totalMediaBytes: 0,
      messageCount: 0,
      conversationCount: 0,
      totalBytes: 0,
      dbPath: 'IndexedDB',
      mediaDir: '',
      conversations: []
    };
  }
  const db = await openMessagesIndexedDb();
  try {
    const tx = db.transaction([STORE_CONVERSATIONS, STORE_MESSAGES, STORE_MEDIA_BLOBS], 'readonly');
    const [conversationsRaw, messagesRaw, blobsRaw] = await Promise.all([
      idbReq(tx.objectStore(STORE_CONVERSATIONS).getAll()) as Promise<LocalConversation[]>,
      idbReq(tx.objectStore(STORE_MESSAGES).getAll()) as Promise<LocalMessage[]>,
      idbReq(tx.objectStore(STORE_MEDIA_BLOBS).getAll()) as Promise<MediaBlobRecord[]>
    ]);

    const encoder = new TextEncoder();
    const dbBytes =
      encoder.encode(JSON.stringify(conversationsRaw)).byteLength +
      encoder.encode(JSON.stringify(messagesRaw)).byteLength;

    const blobMap = new Map<string, MediaBlobRecord>();
    for (const blob of blobsRaw) {
      blobMap.set(blob.path, blob);
    }

    const convMap = new Map<string, ConversationStorageItem & { _seenPaths: Set<string> }>();
    for (const conv of conversationsRaw) {
      convMap.set(conv.id, {
        id: conv.id,
        title: conv.title || 'Conversa',
        handle: conv.handle || '',
        avatar: conv.avatar || '',
        kind: conv.kind || 'dm',
        messageCount: 0,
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
    const seenPaths = new Set<string>();

    for (const msg of messagesRaw) {
      let conv = convMap.get(msg.conversationId);
      if (!conv) {
        conv = {
          id: msg.conversationId,
          title: msg.senderName || 'Conversa',
          handle: '',
          avatar: '',
          kind: msg.conversationId.startsWith('room:') ? 'room' : 'dm',
          messageCount: 0,
          mediaCount: 0,
          mediaBytes: 0,
          _seenPaths: new Set()
        };
        convMap.set(msg.conversationId, conv);
      }
      conv.messageCount += 1;

      const mediaPath = msg.media?.path;
      if (!mediaPath) continue;
      const blob = blobMap.get(mediaPath);
      if (!blob) continue;
      const size = Number(blob.size || blob.bytes?.byteLength || 0);
      conv.mediaCount += 1;
      if (!conv._seenPaths.has(mediaPath)) {
        conv._seenPaths.add(mediaPath);
        conv.mediaBytes += size;
      }

      if (!seenPaths.has(mediaPath)) {
        seenPaths.add(mediaPath);
        if (msg.media?.kind === 'video' || blob.mime.startsWith('video/')) {
          videoCount += 1;
          videoBytes += size;
        } else if (msg.media?.kind === 'audio' || blob.mime.startsWith('audio/')) {
          audioCount += 1;
          audioBytes += size;
        } else {
          photoCount += 1;
          photoBytes += size;
        }
      }
    }

    for (const blob of blobsRaw) {
      if (seenPaths.has(blob.path)) continue;
      seenPaths.add(blob.path);
      const size = Number(blob.size || blob.bytes?.byteLength || 0);
      if (blob.mime.startsWith('video/') || VIDEO_PATH_EXT.test(blob.path)) {
        videoCount += 1;
        videoBytes += size;
      } else if (blob.mime.startsWith('audio/') || AUDIO_PATH_EXT.test(blob.path)) {
        audioCount += 1;
        audioBytes += size;
      } else {
        photoCount += 1;
        photoBytes += size;
      }
    }

    const conversations = Array.from(convMap.values())
      .map(({ _seenPaths, ...item }) => item)
      .sort((a, b) => (b.mediaBytes - a.mediaBytes) || (b.messageCount - a.messageCount) || a.title.localeCompare(b.title));

    const totalMediaCount = photoCount + videoCount + audioCount;
    const totalMediaBytes = photoBytes + videoBytes + audioBytes;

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
      messageCount: messagesRaw.length,
      conversationCount: conversationsRaw.length,
      totalBytes: dbBytes + totalMediaBytes,
      dbPath: 'IndexedDB',
      mediaDir: '',
      conversations
    };
  } finally {
    db.close();
  }
}

async function idbClearConversationMedia(conversationId: string): Promise<{ removedFiles: number; freedBytes: number }> {
  const id = sanitizeId(conversationId);
  if (!id || typeof indexedDB === 'undefined') return { removedFiles: 0, freedBytes: 0 };
  const db = await openMessagesIndexedDb();
  const removedPaths = new Set<string>();
  let freedBytes = 0;
  try {
    const tx = db.transaction([STORE_MESSAGES, STORE_MEDIA_BLOBS], 'readwrite');
    const msgStore = tx.objectStore(STORE_MESSAGES);
    const mediaStore = tx.objectStore(STORE_MEDIA_BLOBS);
    const index = msgStore.index(INDEX_MESSAGES_CONV_TIME);
    const range = IDBKeyRange.bound([id, 0], [id, Number.MAX_SAFE_INTEGER]);

    const messages = (await idbReq(index.getAll(range))) as LocalMessage[];
    for (const msg of messages) {
      if (!msg.media?.path) continue;
      const mediaPath = msg.media.path;
      if (!removedPaths.has(mediaPath)) {
        const blob = (await idbReq(mediaStore.get(mediaPath))) as MediaBlobRecord | undefined;
        if (blob) {
          freedBytes += Number(blob.size || blob.bytes?.byteLength || 0);
          mediaStore.delete(mediaPath);
          removedPaths.add(mediaPath);
        }
      }
      const nextMedia: LocalMediaAttachment = {
        ...msg.media,
        status: 'missing',
        size: 0
      };
      delete nextMedia.path;
      msgStore.put({ ...msg, media: nextMedia });
    }

    await awaitTx(tx);
    for (const path of removedPaths) {
      evictMediaObjectUrl(path);
    }
    return { removedFiles: removedPaths.size, freedBytes };
  } finally {
    db.close();
  }
}

async function idbClearAllMedia(): Promise<{ removedFiles: number; freedBytes: number }> {
  if (typeof indexedDB === 'undefined') return { removedFiles: 0, freedBytes: 0 };
  const db = await openMessagesIndexedDb();
  try {
    const tx = db.transaction([STORE_MESSAGES, STORE_MEDIA_BLOBS], 'readwrite');
    const msgStore = tx.objectStore(STORE_MESSAGES);
    const mediaStore = tx.objectStore(STORE_MEDIA_BLOBS);

    const [blobs, messages] = await Promise.all([
      idbReq(mediaStore.getAll()) as Promise<MediaBlobRecord[]>,
      idbReq(msgStore.getAll()) as Promise<LocalMessage[]>
    ]);

    let removedFiles = 0;
    let freedBytes = 0;
    for (const blob of blobs) {
      removedFiles += 1;
      freedBytes += Number(blob.size || blob.bytes?.byteLength || 0);
    }
    mediaStore.clear();

    for (const msg of messages) {
      if (!msg.media || (!msg.media.path && !msg.media.size)) continue;
      const nextMedia: LocalMediaAttachment = {
        ...msg.media,
        status: 'missing',
        size: 0
      };
      delete nextMedia.path;
      msgStore.put({ ...msg, media: nextMedia });
    }

    await awaitTx(tx);
    evictAllMediaObjectUrls();
    return { removedFiles, freedBytes };
  } finally {
    db.close();
  }
}

async function idbClearAllLocalData(): Promise<{ ok: boolean }> {
  if (typeof indexedDB === 'undefined') return { ok: false };
  const db = await openMessagesIndexedDb();
  try {
    const tx = db.transaction([STORE_CONVERSATIONS, STORE_MESSAGES, STORE_MEDIA_BLOBS], 'readwrite');
    tx.objectStore(STORE_MESSAGES).clear();
    tx.objectStore(STORE_CONVERSATIONS).clear();
    tx.objectStore(STORE_MEDIA_BLOBS).clear();
    await awaitTx(tx);
    evictAllMediaObjectUrls();
    return { ok: true };
  } finally {
    db.close();
  }
}

function bridge(): ScreenLinkMessagesDbBridge | null {
  return typeof window !== 'undefined' && window.screenLinkMessagesDb ? window.screenLinkMessagesDb : null;
}

export async function listConversations(): Promise<LocalConversation[]> {
  const native = bridge();
  return native ? native.listConversations() : idbListConversations();
}

export async function upsertConversation(input: UpsertConversationInput): Promise<LocalConversation> {
  const native = bridge();
  return native ? native.upsertConversation(input) : idbUpsertConversation(input);
}

export async function getMessages(conversationId: string, limit = DEFAULT_MESSAGE_LIMIT): Promise<LocalMessage[]> {
  const native = bridge();
  return native ? native.getMessages(conversationId, limit) : idbGetMessages(conversationId, limit);
}

export async function getMessagesPage(
  conversationId: string,
  options: MessagesPageOptions = {}
): Promise<MessagesPageResult<LocalMessage>> {
  const native = bridge();
  if (native?.getMessagesPage) {
    return native.getMessagesPage(conversationId, options);
  }
  if (native) {
    const rows = await native.getMessages(conversationId, MAX_MESSAGE_LIMIT);
    return paginateMessagesPage(rows, options);
  }
  return idbGetMessagesPage(conversationId, options);
}

export async function searchMessages(
  conversationId: string,
  query: string,
  options: SearchMessagesOptions = {}
): Promise<SearchMessagesResult<LocalMessage>> {
  const native = bridge();
  if (native?.searchMessages) {
    return native.searchMessages(conversationId, query, options);
  }
  if (native) {
    const rows = await native.getMessages(conversationId, MAX_MESSAGE_LIMIT);
    return querySearchMessages(rows, query, options);
  }
  return idbSearchMessages(conversationId, query, options);
}

export async function listMediaAndLinks(
  conversationId: string,
  options: ListMediaAndLinksOptions = {}
): Promise<MediaAndLinksResult<LocalMessage>> {
  const native = bridge();
  if (native?.listMediaAndLinks) {
    return native.listMediaAndLinks(conversationId, options);
  }
  if (native) {
    const rows = await native.getMessages(conversationId, MAX_MESSAGE_LIMIT);
    return queryMediaAndLinks(rows, options);
  }
  return idbListMediaAndLinks(conversationId, options);
}

export async function getMessagesAround(
  conversationId: string,
  messageId: string,
  options: MessagesAroundOptions = {}
): Promise<MessagesAroundResult<LocalMessage>> {
  const native = bridge();
  if (native?.getMessagesAround) {
    return native.getMessagesAround(conversationId, messageId, options);
  }
  if (native) {
    const rows = await native.getMessages(conversationId, MAX_MESSAGE_LIMIT);
    return queryMessagesAround(rows, conversationId, messageId, options);
  }
  return idbGetMessagesAround(conversationId, messageId, options);
}

export async function saveMessage(message: LocalMessage, options?: SaveMessageOptions): Promise<SaveMessageResult> {
  const native = bridge();
  return native ? native.saveMessage(message, options) : idbSaveMessage(message, options);
}

export async function saveLocalMedia(
  mediaId: string,
  bytes: Uint8Array,
  mime: string
): Promise<{ mediaPath: string; size: number } | null> {
  if (!mediaId || !(bytes instanceof Uint8Array) || bytes.byteLength === 0) return null;
  const native = bridge();
  if (native) return native.saveMedia(mediaId, bytes, mime);
  if (typeof indexedDB === 'undefined') return null;
  return idbSaveMedia(mediaId, bytes, mime);
}

export async function readLocalMediaBytes(mediaPath: string): Promise<Uint8Array | null> {
  if (!mediaPath) return null;
  const native = bridge();
  if (native) return native.readMedia(mediaPath);
  if (typeof indexedDB === 'undefined') return null;
  return idbReadMedia(mediaPath);
}

export async function loadLocalMediaObjectUrl(mediaPath: string, mime: string): Promise<string | null> {
  if (!mediaPath) return null;
  const cached = mediaObjectUrlCache.get(mediaPath);
  if (cached) return cached;
  const bytes = await readLocalMediaBytes(mediaPath);
  if (!bytes || bytes.byteLength === 0) return null;
  const raceCached = mediaObjectUrlCache.get(mediaPath);
  if (raceCached) return raceCached;
  const copy = new Uint8Array(bytes.byteLength);
  copy.set(bytes);
  const url = URL.createObjectURL(new Blob([copy], { type: mime || 'application/octet-stream' }));
  mediaObjectUrlCache.set(mediaPath, url);
  return url;
}

export async function updateMessageMedia(messageId: string, patch: Partial<LocalMediaAttachment>): Promise<void> {
  const native = bridge();
  if (native) {
    await native.updateMessageMedia(messageId, patch);
    return;
  }
  await idbUpdateMessageMedia(messageId, patch);
}

export async function toggleMessageReaction(
  messageId: string,
  emoji: string,
  userId: string
): Promise<LocalReactionsMap> {
  const native = bridge();
  return native ? native.toggleReaction(messageId, emoji, userId) : idbToggleReaction(messageId, emoji, userId);
}

export async function deleteLocalMessage(messageId: string): Promise<{ deleted: boolean; conversationId?: string }> {
  const native = bridge();
  if (native) {
    const result = await native.deleteMessage(messageId);
    return result;
  }
  return idbDeleteMessage(messageId);
}

export async function updateDelivery(messageId: string, delivery: LocalMessageDelivery | null): Promise<boolean> {
  const native = bridge();
  return native ? native.updateDelivery(messageId, delivery) : idbUpdateDelivery(messageId, delivery);
}

export async function applyReadReceipt(conversationId: string, ownerId: string, ids: string[]) {
  const native = bridge();
  if (native) return native.readReceipt(conversationId, ownerId, ids);
  const db = await openMessagesIndexedDb();
  try {
    const tx = db.transaction(STORE_MESSAGES, 'readwrite');
    const store = tx.objectStore(STORE_MESSAGES);
    for (const id of ids) {
      const msg = await idbReq(store.get(id)) as LocalMessage | undefined;
      if (msg?.conversationId === conversationId && msg.senderId === ownerId) store.put({ ...msg, delivery: 'read' });
    }
    await awaitTx(tx);
    return true;
  } finally { db.close(); }
}

export async function markRead(conversationId: string, latestId?: string): Promise<boolean> {
  const native = bridge();
  return native ? native.markRead(conversationId, latestId) : idbMarkRead(conversationId, latestId);
}

export async function clearConversation(conversationId: string): Promise<boolean> {
  const native = bridge();
  if (native) {
    if (mediaObjectUrlCache.size > 0) {
      const existing = await native.getMessages(conversationId, MAX_MESSAGE_LIMIT).catch(() => []);
      for (const msg of existing) {
        evictMediaObjectUrl(msg.media?.path);
      }
    }
    return native.clearConversation(conversationId);
  }
  return idbClearConversation(conversationId);
}

export async function getLocalStorageStats(): Promise<LocalStorageStats> {
  const native = bridge();
  return native ? native.getStorageStats() : idbGetStorageStats();
}

export async function clearLocalConversationMedia(
  conversationId: string
): Promise<{ removedFiles: number; freedBytes: number }> {
  const native = bridge();
  if (native) {
    if (mediaObjectUrlCache.size > 0) {
      const existing = await native.getMessages(conversationId, MAX_MESSAGE_LIMIT).catch(() => []);
      for (const msg of existing) {
        evictMediaObjectUrl(msg.media?.path);
      }
    }
    return native.clearConversationMedia(conversationId);
  }
  return idbClearConversationMedia(conversationId);
}

export async function clearAllLocalMedia(): Promise<{ removedFiles: number; freedBytes: number }> {
  const native = bridge();
  if (native) {
    evictAllMediaObjectUrls();
    return native.clearAllMedia();
  }
  return idbClearAllMedia();
}

export async function clearAllLocalMessages(): Promise<boolean> {
  const native = bridge();
  if (native) {
    evictAllMediaObjectUrls();
    const res = await native.clearAllLocalData();
    return Boolean(res?.ok);
  }
  const res = await idbClearAllLocalData();
  return Boolean(res?.ok);
}

export async function openLocalStorageFolder(
  target: 'media' | 'db' = 'media'
): Promise<{ ok: boolean; path?: string; error?: string }> {
  const native = bridge();
  if (!native) {
    return { ok: false, error: 'Disponível no app desktop.' };
  }
  return native.openStorageFolder(target);
}
