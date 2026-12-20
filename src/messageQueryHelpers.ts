export type MessageCursor = {
  sentAt: number;
  id: string;
};

export type QueryableMessage = {
  id: string;
  conversationId: string;
  text: string;
  sentAt: number;
  system: boolean;
  media?: {
    kind?: string;
    name?: string;
  };
};

export type MessagesPageResult<T extends QueryableMessage = QueryableMessage> = {
  messages: T[];
  hasMore: boolean;
  nextCursor: MessageCursor | null;
};

export type SearchMessagesResult<T extends QueryableMessage = QueryableMessage> = {
  messages: T[];
  totalMatches: number;
  hasMore: boolean;
  nextCursor: MessageCursor | null;
};

export type MediaAndLinksKind = 'all' | 'media' | 'links';

export type MediaAndLinksResult<T extends QueryableMessage = QueryableMessage> = {
  items: T[];
  hasMore: boolean;
  nextCursor: MessageCursor | null;
};

export type MessagesAroundResult<T extends QueryableMessage = QueryableMessage> = {
  found: boolean;
  messages: T[];
  hasOlder: boolean;
  olderCursor: MessageCursor | null;
  hasNewer: boolean;
  newerCursor: MessageCursor | null;
};

export const URL_MATCH_PATTERN = /https?:\/\/[^\s<>"')]+/i;
const VALID_MEDIA_KINDS = new Set(['image', 'photo', 'video', 'audio']);
const DEFAULT_PAGE_LIMIT = 100;
const DEFAULT_AROUND_LIMIT = 40;
const MAX_QUERY_LIMIT = 1_000;

export function sanitizeQueryLimit(value: unknown, fallback = DEFAULT_PAGE_LIMIT, min = 1): number {
  const num = Number(value);
  if (!Number.isFinite(num)) return fallback;
  return Math.min(MAX_QUERY_LIMIT, Math.max(min, Math.trunc(num)));
}

export function normalizeCursor(beforeSentAt: unknown, beforeId: unknown): MessageCursor | null {
  if (beforeSentAt === undefined || beforeSentAt === null || beforeSentAt === '') return null;
  const sentAt = Number(beforeSentAt);
  if (!Number.isFinite(sentAt) || sentAt < 0) return null;
  const id = typeof beforeId === 'string' ? beforeId.trim() : '';
  if (!id) return null;
  return { sentAt: Math.trunc(sentAt), id };
}

export function compareMessagesAsc(a: { sentAt: number; id: string }, b: { sentAt: number; id: string }): number {
  if (a.sentAt !== b.sentAt) return a.sentAt - b.sentAt;
  if (a.id < b.id) return -1;
  if (a.id > b.id) return 1;
  return 0;
}

export function compareMessagesDesc(a: { sentAt: number; id: string }, b: { sentAt: number; id: string }): number {
  return compareMessagesAsc(b, a);
}

export function isStrictlyOlderThanCursor(msg: { sentAt: number; id: string }, cursor: MessageCursor): boolean {
  return compareMessagesAsc(msg, cursor) < 0;
}

export function isStrictlyNewerThanCursor(msg: { sentAt: number; id: string }, cursor: MessageCursor): boolean {
  return compareMessagesAsc(msg, cursor) > 0;
}

export function messageMatchesQuery(msg: QueryableMessage, normalizedQuery: string): boolean {
  if (!normalizedQuery || msg.system) return false;
  if (msg.text && msg.text.toLowerCase().includes(normalizedQuery)) return true;
  if (msg.media?.name && msg.media.name.toLowerCase().includes(normalizedQuery)) return true;
  return false;
}

export function messageContainsUrl(msg: QueryableMessage): boolean {
  return Boolean(msg.text && URL_MATCH_PATTERN.test(msg.text));
}

export function messageHasMedia(msg: QueryableMessage): boolean {
  const kind = msg.media?.kind;
  if (!kind || typeof kind !== 'string') return false;
  return VALID_MEDIA_KINDS.has(kind.toLowerCase()) || kind.trim().length > 0;
}

export function messageMatchesMediaOrLinksKind(msg: QueryableMessage, kind: MediaAndLinksKind): boolean {
  if (msg.system) return false;
  if (kind === 'media') return messageHasMedia(msg);
  if (kind === 'links') return messageContainsUrl(msg);
  return messageHasMedia(msg) || messageContainsUrl(msg);
}

export function paginateMessagesPage<T extends QueryableMessage>(
  rows: readonly T[],
  options: { limit?: number; beforeSentAt?: number; beforeId?: string } = {}
): MessagesPageResult<T> {
  const limit = sanitizeQueryLimit(options.limit, DEFAULT_PAGE_LIMIT, 1);
  const cursor = normalizeCursor(options.beforeSentAt, options.beforeId);

  const sortedDesc = [...rows].sort(compareMessagesDesc);
  const eligible = cursor ? sortedDesc.filter(msg => isStrictlyOlderThanCursor(msg, cursor)) : sortedDesc;
  const hasMore = eligible.length > limit;
  const sliceDesc = hasMore ? eligible.slice(0, limit) : eligible;
  const messages = [...sliceDesc].reverse();
  const oldest = messages[0];
  const nextCursor: MessageCursor | null = hasMore && oldest
    ? { sentAt: oldest.sentAt, id: oldest.id }
    : null;

  return { messages, hasMore, nextCursor };
}

export function querySearchMessages<T extends QueryableMessage>(
  rows: readonly T[],
  query: string,
  options: { limit?: number; beforeSentAt?: number; beforeId?: string } = {}
): SearchMessagesResult<T> {
  const trimmed = String(query ?? '').trim();
  if (!trimmed) {
    return { messages: [], totalMatches: 0, hasMore: false, nextCursor: null };
  }
  const normalizedQuery = trimmed.toLowerCase();
  const limit = sanitizeQueryLimit(options.limit, DEFAULT_PAGE_LIMIT, 1);
  const cursor = normalizeCursor(options.beforeSentAt, options.beforeId);

  const allMatchesDesc = rows
    .filter(msg => messageMatchesQuery(msg, normalizedQuery))
    .sort(compareMessagesDesc);
  const totalMatches = allMatchesDesc.length;
  const eligible = cursor ? allMatchesDesc.filter(msg => isStrictlyOlderThanCursor(msg, cursor)) : allMatchesDesc;
  const hasMore = eligible.length > limit;
  const messages = hasMore ? eligible.slice(0, limit) : eligible;
  const oldest = messages[messages.length - 1];
  const nextCursor: MessageCursor | null = hasMore && oldest
    ? { sentAt: oldest.sentAt, id: oldest.id }
    : null;

  return { messages, totalMatches, hasMore, nextCursor };
}

export function queryMediaAndLinks<T extends QueryableMessage>(
  rows: readonly T[],
  options: {
    kind?: MediaAndLinksKind;
    limit?: number;
    beforeSentAt?: number;
    beforeId?: string;
    dateFrom?: number;
    dateTo?: number;
  } = {}
): MediaAndLinksResult<T> {
  const kind: MediaAndLinksKind = options.kind === 'media' || options.kind === 'links' ? options.kind : 'all';
  const limit = sanitizeQueryLimit(options.limit, 50, 1);
  const cursor = normalizeCursor(options.beforeSentAt, options.beforeId);
  const dateFrom = options.dateFrom !== undefined && Number.isFinite(Number(options.dateFrom))
    ? Math.trunc(Number(options.dateFrom))
    : null;
  const dateTo = options.dateTo !== undefined && Number.isFinite(Number(options.dateTo))
    ? Math.trunc(Number(options.dateTo))
    : null;

  const filteredDesc = rows
    .filter(msg => {
      if (dateFrom !== null && msg.sentAt < dateFrom) return false;
      if (dateTo !== null && msg.sentAt > dateTo) return false;
      return messageMatchesMediaOrLinksKind(msg, kind);
    })
    .sort(compareMessagesDesc);

  const eligible = cursor ? filteredDesc.filter(msg => isStrictlyOlderThanCursor(msg, cursor)) : filteredDesc;
  const hasMore = eligible.length > limit;
  const items = hasMore ? eligible.slice(0, limit) : eligible;
  const oldest = items[items.length - 1];
  const nextCursor: MessageCursor | null = hasMore && oldest
    ? { sentAt: oldest.sentAt, id: oldest.id }
    : null;

  return { items, hasMore, nextCursor };
}

export function queryMessagesAround<T extends QueryableMessage>(
  rows: readonly T[],
  conversationId: string,
  messageId: string,
  options: { beforeLimit?: number; afterLimit?: number } = {}
): MessagesAroundResult<T> {
  const target = rows.find(msg => msg.id === messageId && msg.conversationId === conversationId);
  if (!target) {
    return {
      found: false,
      messages: [],
      hasOlder: false,
      olderCursor: null,
      hasNewer: false,
      newerCursor: null
    };
  }

  const beforeLimit = sanitizeQueryLimit(options.beforeLimit, DEFAULT_AROUND_LIMIT, 0);
  const afterLimit = sanitizeQueryLimit(options.afterLimit, DEFAULT_AROUND_LIMIT, 0);
  const targetCursor: MessageCursor = { sentAt: target.sentAt, id: target.id };

  const convRows = rows.filter(msg => msg.conversationId === conversationId);
  const olderDesc = convRows
    .filter(msg => isStrictlyOlderThanCursor(msg, targetCursor))
    .sort(compareMessagesDesc);
  const hasOlder = olderDesc.length > beforeLimit;
  const olderAsc = (hasOlder ? olderDesc.slice(0, beforeLimit) : olderDesc).reverse();
  const olderCursor: MessageCursor | null = hasOlder && olderAsc.length > 0
    ? { sentAt: olderAsc[0]!.sentAt, id: olderAsc[0]!.id }
    : null;

  const newerAllAsc = convRows
    .filter(msg => isStrictlyNewerThanCursor(msg, targetCursor))
    .sort(compareMessagesAsc);
  const hasNewer = newerAllAsc.length > afterLimit;
  const newerAsc = hasNewer ? newerAllAsc.slice(0, afterLimit) : newerAllAsc;
  const newerCursor: MessageCursor | null = hasNewer && newerAsc.length > 0
    ? { sentAt: newerAsc[newerAsc.length - 1]!.sentAt, id: newerAsc[newerAsc.length - 1]!.id }
    : null;

  return {
    found: true,
    messages: [...olderAsc, target, ...newerAsc],
    hasOlder,
    olderCursor,
    hasNewer,
    newerCursor
  };
}
