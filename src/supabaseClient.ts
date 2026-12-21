import { createClient, type RealtimeChannel, type Session } from '@supabase/supabase-js';

export const SUPABASE_URL = 'https://xpvlhnjjgkxcxmxeklwk.supabase.co';
export const SUPABASE_PUBLISHABLE_KEY = 'sb_publishable_G57g91oRy8d5smLbacs1HQ_bxv5uA3E';

export const supabase = createClient(SUPABASE_URL, SUPABASE_PUBLISHABLE_KEY, {
  auth: {
    persistSession: true,
    autoRefreshToken: true,
    detectSessionInUrl: false,
    storageKey: 'screenlink-supabase-auth'
  }
});

export type CloudProfile = {
  id: string;
  username: string;
  display_name: string;
  avatar: string;
  status_text: string;
  last_seen_at: string;
};

export type FriendshipRow = {
  id: string;
  requester_id: string;
  addressee_id: string;
  status: 'pending' | 'accepted';
  created_at: string;
  updated_at: string;
};

export type FriendItem = {
  friendshipId: string;
  profile: CloudProfile;
  online: boolean;
};

export type FriendRequestItem = {
  friendshipId: string;
  direction: 'incoming' | 'outgoing';
  profile: CloudProfile;
  createdAt: string;
};

export type IncomingRoomInvite = {
  id: string;
  senderId: string;
  senderProfile: CloudProfile | null;
  roomId: string;
  roomToken: string;
  joinCode: string;
  createdAt: string;
  expiresAt: string;
};

export type FriendsSnapshot = {
  friends: FriendItem[];
  incomingRequests: FriendRequestItem[];
  outgoingRequests: FriendRequestItem[];
  incomingInvites: IncomingRoomInvite[];
};

const USERNAME_REGEX = /^[a-z0-9._]{3,24}$/;
const ONLINE_WINDOW_MS = 95_000;
const PRESET_AVATAR_REGEX = /^[a-z0-9-]{1,24}$/i;
const CUSTOM_AVATAR_DATA_URL_REGEX = /^data:image\/(?:jpeg|png|webp|gif);base64,[a-z0-9+/=]+$/i;
const MAX_EPHEMERAL_AVATAR_LENGTH = 128_000;

export function sanitizeCloudAvatar(avatar?: string): string {
  const trimmed = (avatar || '').trim();
  if (!trimmed || trimmed.startsWith('data:image/')) return 'orbit';
  return PRESET_AVATAR_REGEX.test(trimmed) ? trimmed : 'orbit';
}

function isValidEphemeralAvatar(raw: unknown): raw is string {
  if (typeof raw !== 'string') return false;
  const trimmed = raw.trim();
  if (!trimmed) return false;
  if (PRESET_AVATAR_REGEX.test(trimmed)) return true;
  return trimmed.length <= MAX_EPHEMERAL_AVATAR_LENGTH && CUSTOM_AVATAR_DATA_URL_REGEX.test(trimmed);
}

export function normalizeUsername(raw: string): string {
  return raw.trim().replace(/^@+/, '').toLowerCase().replace(/[^a-z0-9._]/g, '').slice(0, 24);
}

export function isValidUsername(username: string): boolean {
  return USERNAME_REGEX.test(username);
}

export function isProfileOnline(lastSeenAt: string | null | undefined, presentIds?: Set<string>, userId?: string): boolean {
  if (userId && presentIds?.has(userId)) return true;
  if (!lastSeenAt) return false;
  const parsed = Date.parse(lastSeenAt);
  if (!Number.isFinite(parsed)) return false;
  return Date.now() - parsed <= ONLINE_WINDOW_MS;
}

export function translateAuthError(message: string | undefined): string {
  const lower = (message || '').toLowerCase();
  if (lower.includes('invalid login credentials')) return 'E-mail ou senha incorretos.';
  if (lower.includes('email not confirmed')) return 'Confirme seu e-mail antes de entrar.';
  if (lower.includes('user already registered')) return 'Este e-mail já possui uma conta.';
  if (lower.includes('password should be at least')) return 'A senha precisa ter pelo menos 6 caracteres.';
  if (lower.includes('rate limit') || lower.includes('too many requests')) return 'Muitas tentativas seguidas. Aguarde um instante.';
  if (lower.includes('invalid email') || lower.includes('unable to validate email')) return 'Digite um endereço de e-mail válido.';
  if (lower.includes('profiles_username') || lower.includes('duplicate key')) return 'Este @usuario já está em uso. Escolha outro.';
  return message || 'Não foi possível concluir agora. Tente novamente.';
}

export async function signUpAccount(params: {
  email: string;
  password: string;
  username: string;
  displayName: string;
  avatar: string;
  statusText: string;
}): Promise<{ session: Session | null; needsEmailConfirmation: boolean; error?: string }> {
  const cleanUsername = normalizeUsername(params.username);
  if (!isValidUsername(cleanUsername)) {
    return {
      session: null,
      needsEmailConfirmation: false,
      error: 'Use de 3 a 24 caracteres no @usuario (letras, números, ponto ou underline).'
    };
  }
  const email = params.email.trim().toLowerCase();
  if (!email.includes('@')) {
    return { session: null, needsEmailConfirmation: false, error: 'Digite um e-mail válido.' };
  }
  if (params.password.length < 6) {
    return { session: null, needsEmailConfirmation: false, error: 'A senha deve ter pelo menos 6 caracteres.' };
  }

  const { data, error } = await supabase.auth.signUp({
    email,
    password: params.password,
    options: {
      data: {
        username: cleanUsername,
        display_name: params.displayName.trim().slice(0, 28) || cleanUsername,
        avatar: sanitizeCloudAvatar(params.avatar),
        status_text: params.statusText.trim().slice(0, 64) || 'Disponível'
      }
    }
  });
  if (error) {
    return { session: null, needsEmailConfirmation: false, error: translateAuthError(error.message) };
  }
  if (data.session) {
    await ensureOwnProfile(data.session.user.id, cleanUsername, params.displayName, params.avatar, params.statusText);
    return { session: data.session, needsEmailConfirmation: false };
  }
  return { session: null, needsEmailConfirmation: true };
}

export async function signInAccount(email: string, password: string): Promise<{ session: Session | null; error?: string }> {
  const { data, error } = await supabase.auth.signInWithPassword({
    email: email.trim().toLowerCase(),
    password
  });
  if (error) {
    return { session: null, error: translateAuthError(error.message) };
  }
  return { session: data.session };
}

export async function signOutAccount(): Promise<void> {
  await supabase.auth.signOut().catch(() => undefined);
}

export async function ensureOwnProfile(
  userId: string,
  preferredUsername?: string,
  displayName?: string,
  avatar?: string,
  statusText?: string
): Promise<CloudProfile | null> {
  const { data: existing } = await supabase
    .from('profiles')
    .select('id, username, display_name, avatar, status_text, last_seen_at')
    .eq('id', userId)
    .maybeSingle<CloudProfile>();
  if (existing) return existing;

  const fallback = `user_${userId.replace(/-/g, '').slice(0, 8)}`;
  const candidate = preferredUsername && isValidUsername(normalizeUsername(preferredUsername))
    ? normalizeUsername(preferredUsername)
    : fallback;

  const { data: created } = await supabase
    .from('profiles')
    .upsert({
      id: userId,
      username: candidate,
      display_name: (displayName || candidate).trim().slice(0, 28) || candidate,
      avatar: sanitizeCloudAvatar(avatar),
      status_text: (statusText || 'Disponível').trim().slice(0, 64) || 'Disponível',
      last_seen_at: new Date().toISOString()
    }, { onConflict: 'id' })
    .select('id, username, display_name, avatar, status_text, last_seen_at')
    .maybeSingle<CloudProfile>();
  return created ?? null;
}

export async function syncCloudProfile(
  userId: string,
  updates: { display_name?: string; avatar?: string; status_text?: string; username?: string }
): Promise<{ profile: CloudProfile | null; error?: string }> {
  const payload: Record<string, string> = {
    last_seen_at: new Date().toISOString()
  };
  if (updates.display_name !== undefined) payload.display_name = updates.display_name.trim().slice(0, 28) || 'Você';
  if (updates.avatar !== undefined) payload.avatar = sanitizeCloudAvatar(updates.avatar);
  if (updates.status_text !== undefined) payload.status_text = updates.status_text.trim().slice(0, 64) || 'Disponível';
  if (updates.username !== undefined) {
    const clean = normalizeUsername(updates.username);
    if (!isValidUsername(clean)) return { profile: null, error: 'Use 3 a 24 caracteres válidos no @usuario.' };
    payload.username = clean;
  }

  const { data, error } = await supabase
    .from('profiles')
    .update(payload)
    .eq('id', userId)
    .select('id, username, display_name, avatar, status_text, last_seen_at')
    .maybeSingle<CloudProfile>();
  if (error) return { profile: null, error: translateAuthError(error.message) };
  return { profile: data ?? null };
}

export async function touchPresenceHeartbeat(userId: string): Promise<void> {
  await supabase
    .from('profiles')
    .update({ last_seen_at: new Date().toISOString() })
    .eq('id', userId);
}

export async function fetchFriendsSnapshot(userId: string, presentIds?: Set<string>): Promise<FriendsSnapshot> {
  const [friendshipsRes, invitesRes] = await Promise.all([
    supabase
      .from('friendships')
      .select('id, requester_id, addressee_id, status, created_at, updated_at')
      .or(`requester_id.eq.${userId},addressee_id.eq.${userId}`)
      .order('updated_at', { ascending: false }),
    supabase
      .from('room_invites')
      .select('id, sender_id, recipient_id, room_id, room_token, join_code, status, created_at, expires_at')
      .eq('recipient_id', userId)
      .eq('status', 'pending')
      .gt('expires_at', new Date().toISOString())
      .order('created_at', { ascending: false })
      .limit(12)
  ]);

  const rows = (friendshipsRes.data ?? []) as FriendshipRow[];
  const inviteRows = (invitesRes.data ?? []) as Array<{
    id: string;
    sender_id: string;
    room_id: string;
    room_token: string;
    join_code: string;
    created_at: string;
    expires_at: string;
  }>;

  const relatedIds = new Set<string>();
  for (const row of rows) {
    relatedIds.add(row.requester_id === userId ? row.addressee_id : row.requester_id);
  }
  for (const inv of inviteRows) {
    relatedIds.add(inv.sender_id);
  }

  const profileMap = new Map<string, CloudProfile>();
  if (relatedIds.size > 0) {
    const { data: profiles } = await supabase
      .from('profiles')
      .select('id, username, display_name, avatar, status_text, last_seen_at')
      .in('id', [...relatedIds]);
    for (const p of (profiles ?? []) as CloudProfile[]) {
      profileMap.set(p.id, p);
    }
  }

  const friends: FriendItem[] = [];
  const incomingRequests: FriendRequestItem[] = [];
  const outgoingRequests: FriendRequestItem[] = [];

  for (const row of rows) {
    const otherId = row.requester_id === userId ? row.addressee_id : row.requester_id;
    const profile = profileMap.get(otherId);
    if (!profile) continue;
    if (row.status === 'accepted') {
      friends.push({
        friendshipId: row.id,
        profile,
        online: isProfileOnline(profile.last_seen_at, presentIds, profile.id)
      });
    } else if (row.addressee_id === userId) {
      incomingRequests.push({
        friendshipId: row.id,
        direction: 'incoming',
        profile,
        createdAt: row.created_at
      });
    } else {
      outgoingRequests.push({
        friendshipId: row.id,
        direction: 'outgoing',
        profile,
        createdAt: row.created_at
      });
    }
  }

  friends.sort((a, b) => Number(b.online) - Number(a.online) || a.profile.display_name.localeCompare(b.profile.display_name));

  const incomingInvites: IncomingRoomInvite[] = inviteRows.map(inv => ({
    id: inv.id,
    senderId: inv.sender_id,
    senderProfile: profileMap.get(inv.sender_id) ?? null,
    roomId: inv.room_id,
    roomToken: inv.room_token,
    joinCode: inv.join_code,
    createdAt: inv.created_at,
    expiresAt: inv.expires_at
  }));

  return { friends, incomingRequests, outgoingRequests, incomingInvites };
}

export async function sendFriendRequestByUsername(
  selfId: string,
  rawUsername: string
): Promise<{ ok: boolean; message: string }> {
  const clean = normalizeUsername(rawUsername);
  if (!isValidUsername(clean)) {
    return { ok: false, message: 'Digite um @usuario válido (ex.: joao.silva).' };
  }

  const { data: target, error: lookupError } = await supabase
    .from('profiles')
    .select('id, username, display_name')
    .ilike('username', clean)
    .maybeSingle<{ id: string; username: string; display_name: string }>();

  if (lookupError) return { ok: false, message: 'Não foi possível buscar este usuário agora.' };
  if (!target) return { ok: false, message: `Usuário @${clean} não encontrado.` };
  if (target.id === selfId) return { ok: false, message: 'Você não pode adicionar a si mesmo.' };

  const { data: existing } = await supabase
    .from('friendships')
    .select('id, requester_id, addressee_id, status')
    .or(`and(requester_id.eq.${selfId},addressee_id.eq.${target.id}),and(requester_id.eq.${target.id},addressee_id.eq.${selfId})`)
    .maybeSingle<{ id: string; requester_id: string; addressee_id: string; status: string }>();

  if (existing) {
    if (existing.status === 'accepted') {
      return { ok: false, message: `@${target.username} já está na sua lista de amigos.` };
    }
    if (existing.addressee_id === selfId) {
      await supabase.from('friendships').update({ status: 'accepted' }).eq('id', existing.id);
      return { ok: true, message: `Você e @${target.username} agora são amigos!` };
    }
    return { ok: false, message: `Pedido já enviado para @${target.username}.` };
  }

  const { error: insertError } = await supabase
    .from('friendships')
    .insert({ requester_id: selfId, addressee_id: target.id, status: 'pending' });
  if (insertError) {
    return { ok: false, message: translateAuthError(insertError.message) };
  }
  return { ok: true, message: `Pedido de amizade enviado para @${target.username}.` };
}

export async function acceptFriendRequest(friendshipId: string): Promise<boolean> {
  const { error } = await supabase
    .from('friendships')
    .update({ status: 'accepted' })
    .eq('id', friendshipId);
  return !error;
}

export async function removeFriendship(friendshipId: string): Promise<boolean> {
  const { error } = await supabase
    .from('friendships')
    .delete()
    .eq('id', friendshipId);
  return !error;
}

export async function sendDirectRoomInvite(params: {
  senderId: string;
  recipientId: string;
  roomId: string;
  roomToken: string;
  joinCode: string;
}): Promise<{ ok: boolean; error?: string }> {
  const { error } = await supabase.from('room_invites').insert({
    sender_id: params.senderId,
    recipient_id: params.recipientId,
    room_id: params.roomId,
    room_token: params.roomToken,
    join_code: params.joinCode,
    status: 'pending'
  });
  if (error) return { ok: false, error: translateAuthError(error.message) };
  return { ok: true };
}

export async function respondToRoomInvite(inviteId: string, status: 'accepted' | 'declined'): Promise<boolean> {
  const { data, error } = await supabase.from('room_invites').update({ status }).eq('id', inviteId).select('id').maybeSingle();
  return !error && Boolean(data);
}

export function subscribeFriendsRealtime(
  userId: string,
  callbacks: {
    onDataChanged: () => void;
    onPresenceChanged: (onlineIds: Set<string>) => void;
  }
): () => void {
  const channels: RealtimeChannel[] = [];

  const dbChannel = supabase
    .channel(`sl-social-${userId}`)
    .on('postgres_changes', { event: '*', schema: 'public', table: 'friendships' }, () => {
      callbacks.onDataChanged();
    })
    .on('postgres_changes', { event: '*', schema: 'public', table: 'room_invites', filter: `recipient_id=eq.${userId}` }, () => {
      callbacks.onDataChanged();
    })
    .on('postgres_changes', { event: 'UPDATE', schema: 'public', table: 'profiles' }, () => {
      callbacks.onDataChanged();
    })
    .subscribe();
  channels.push(dbChannel);

  const presenceChannel = supabase.channel('screenlink-online-presence', {
    config: { presence: { key: userId } }
  });
  presenceChannel
    .on('presence', { event: 'sync' }, () => {
      const state = presenceChannel.presenceState();
      callbacks.onPresenceChanged(new Set(Object.keys(state)));
    })
    .subscribe(async status => {
      if (status === 'SUBSCRIBED') {
        await presenceChannel.track({ user_id: userId, online_at: new Date().toISOString() }).catch(() => undefined);
      }
    });
  channels.push(presenceChannel);

  return () => {
    for (const ch of channels) {
      void supabase.removeChannel(ch);
    }
  };
}

export type EphemeralReplyMeta = {
  id: string;
  senderName: string;
  text: string;
};

export type EphemeralMediaMeta = {
  id: string;
  kind: 'image' | 'video' | 'audio';
  mime: string;
  name: string;
  size: number;
  width?: number;
  height?: number;
  durationMs?: number;
  totalChunks: number;
  thumbBase64?: string;
  relayPath?: string;
  relayKeyB64?: string;
  relayIvB64?: string;
};

export type EphemeralDmPayload = {
  id: string;
  senderId: string;
  senderName: string;
  senderHandle: string;
  senderAvatar: string;
  recipientId: string;
  text: string;
  sentAt: number;
  replyTo?: EphemeralReplyMeta;
  media?: EphemeralMediaMeta;
};

export type EphemeralMediaChunkPayload = {
  messageId: string;
  mediaId: string;
  senderId: string;
  recipientId: string;
  index: number;
  total: number;
  dataBase64: string;
};

export type EphemeralMediaReqPayload = {
  messageId: string;
  mediaId: string;
  senderId: string;
  recipientId: string;
};

export type EphemeralDmReactionPayload = {
  messageId: string;
  senderId: string;
  recipientId: string;
  emoji: string;
};

export type EphemeralDmActivity = 'typing' | 'recording';

export type EphemeralDmTypingPayload = {
  senderId: string;
  recipientId: string;
  typing: boolean;
  activity?: EphemeralDmActivity;
};

export type EphemeralDmAckPayload = {
  readIds?: string[];
  messageId: string;
  senderId: string;
  recipientId: string;
};

export type EphemeralDmAvatarPayload = {
  senderId: string;
  recipientId: string;
  avatar: string;
  updatedAt: number;
};

export type EphemeralDmAvatarReqPayload = {
  senderId: string;
  recipientId: string;
};

type EphemeralDmEventName =
  | 'dm'
  | 'dm-ack'
  | 'dm-media-chunk'
  | 'dm-media-req'
  | 'dm-react'
  | 'dm-typing'
  | 'dm-avatar'
  | 'dm-avatar-req';

type EphemeralDmEventPayload =
  | EphemeralDmPayload
  | EphemeralDmAckPayload
  | EphemeralMediaChunkPayload
  | EphemeralMediaReqPayload
  | EphemeralDmReactionPayload
  | EphemeralDmTypingPayload
  | EphemeralDmAvatarPayload
  | EphemeralDmAvatarReqPayload;

const SAFE_MEDIA_ID_REGEX = /^[a-zA-Z0-9_-]{1,128}$/;
const SAFE_MEDIA_RELAY_PATH_REGEX = /^[A-Za-z0-9_-]{8,64}\/[A-Za-z0-9_-]{8,64}\/[A-Za-z0-9_-]{1,128}\.bin$/;
const SAFE_RELAY_ID_SEGMENT_REGEX = /^[A-Za-z0-9_-]{8,64}$/;
const E2EE_MEDIA_RELAY_BUCKET = 'e2ee-media-relay';
const MEDIA_THUMB_REGEX = /^data:image\/(?:jpeg|png|webp);base64,[a-z0-9+/=]+$/i;
const MAX_MEDIA_SIZE_BYTES = 20 * 1024 * 1024;
const MAX_MEDIA_CHUNKS = 1024;
const MAX_CHUNK_BASE64_LENGTH = 128_000;
const MAX_THUMB_LENGTH = 64_000;

export function dmInboxTopic(userId: string): string {
  return `screenlink-dm-inbox:${userId}`;
}

function isValidMediaMeta(raw: unknown): raw is EphemeralMediaMeta {
  if (!raw || typeof raw !== 'object') return false;
  const m = raw as Record<string, unknown>;
  return (
    typeof m.id === 'string' && SAFE_MEDIA_ID_REGEX.test(m.id) &&
    (m.kind === 'image' || m.kind === 'video' || m.kind === 'audio') &&
    typeof m.mime === 'string' && m.mime.length > 0 && m.mime.length <= 64 &&
    typeof m.name === 'string' && m.name.length <= 160 &&
    typeof m.size === 'number' && Number.isFinite(m.size) && m.size >= 0 && m.size <= MAX_MEDIA_SIZE_BYTES &&
    typeof m.totalChunks === 'number' && Number.isInteger(m.totalChunks) && m.totalChunks >= 0 && m.totalChunks <= MAX_MEDIA_CHUNKS
  );
}

function sanitizeMediaMeta(raw: unknown): EphemeralMediaMeta | undefined {
  if (!isValidMediaMeta(raw)) return undefined;
  const m = raw as Record<string, unknown>;
  const out: EphemeralMediaMeta = {
    id: (m.id as string).slice(0, 128),
    kind: m.kind as 'image' | 'video' | 'audio',
    mime: (m.mime as string).trim().toLowerCase().slice(0, 64),
    name: (m.name as string).slice(0, 160),
    size: Math.trunc(m.size as number),
    totalChunks: Math.trunc(m.totalChunks as number)
  };
  if (typeof m.width === 'number' && Number.isFinite(m.width) && m.width >= 0) {
    out.width = Math.trunc(m.width);
  }
  if (typeof m.height === 'number' && Number.isFinite(m.height) && m.height >= 0) {
    out.height = Math.trunc(m.height);
  }
  if (typeof m.durationMs === 'number' && Number.isFinite(m.durationMs) && m.durationMs >= 0) {
    out.durationMs = Math.trunc(m.durationMs);
  }
  if (typeof m.thumbBase64 === 'string' && m.thumbBase64.length <= MAX_THUMB_LENGTH && MEDIA_THUMB_REGEX.test(m.thumbBase64)) {
    out.thumbBase64 = m.thumbBase64;
  }
  if (typeof m.relayPath === 'string' && SAFE_MEDIA_RELAY_PATH_REGEX.test(m.relayPath.trim())) {
    out.relayPath = m.relayPath.trim();
  }
  if (typeof m.relayKeyB64 === 'string') {
    const key = m.relayKeyB64.trim();
    if (key.length >= 40 && key.length <= 64) {
      out.relayKeyB64 = key;
    }
  }
  if (typeof m.relayIvB64 === 'string') {
    const iv = m.relayIvB64.trim();
    if (iv.length >= 12 && iv.length <= 32) {
      out.relayIvB64 = iv;
    }
  }
  return out;
}

function sanitizeReplyMeta(raw: unknown): EphemeralReplyMeta | undefined {
  if (!raw || typeof raw !== 'object') return undefined;
  const r = raw as Record<string, unknown>;
  if (typeof r.id !== 'string' || r.id.trim().length === 0) return undefined;
  return {
    id: r.id.trim().slice(0, 128),
    senderName: typeof r.senderName === 'string' ? r.senderName.slice(0, 64) : 'Participante',
    text: typeof r.text === 'string' ? r.text.slice(0, 240) : ''
  };
}

function isValidDmPayload(raw: unknown): raw is EphemeralDmPayload {
  if (!raw || typeof raw !== 'object') return false;
  const p = raw as Record<string, unknown>;
  const hasText = typeof p.text === 'string' && p.text.trim().length > 0;
  const hasMedia = isValidMediaMeta(p.media);
  return (
    typeof p.id === 'string' && p.id.length > 0 &&
    typeof p.senderId === 'string' && p.senderId.length > 0 &&
    typeof p.recipientId === 'string' && p.recipientId.length > 0 &&
    typeof p.text === 'string' && (hasText || hasMedia) &&
    typeof p.sentAt === 'number' && Number.isFinite(p.sentAt)
  );
}

function isValidDmAckPayload(raw: unknown): raw is EphemeralDmAckPayload {
  if (!raw || typeof raw !== 'object') return false;
  const p = raw as Record<string, unknown>;
  return (
    typeof p.messageId === 'string' && p.messageId.length > 0 &&
    typeof p.senderId === 'string' && p.senderId.length > 0 &&
    typeof p.recipientId === 'string' && p.recipientId.length > 0
  );
}

function isValidMediaChunkPayload(raw: unknown): raw is EphemeralMediaChunkPayload {
  if (!raw || typeof raw !== 'object') return false;
  const p = raw as Record<string, unknown>;
  return (
    typeof p.messageId === 'string' && p.messageId.length > 0 &&
    typeof p.mediaId === 'string' && SAFE_MEDIA_ID_REGEX.test(p.mediaId) &&
    typeof p.senderId === 'string' && p.senderId.length > 0 &&
    typeof p.recipientId === 'string' && p.recipientId.length > 0 &&
    typeof p.index === 'number' && Number.isInteger(p.index) && p.index >= 0 &&
    typeof p.total === 'number' && Number.isInteger(p.total) && p.total >= 1 && p.total <= MAX_MEDIA_CHUNKS &&
    p.index < p.total &&
    typeof p.dataBase64 === 'string' && p.dataBase64.length > 0 && p.dataBase64.length <= MAX_CHUNK_BASE64_LENGTH
  );
}

function isValidMediaReqPayload(raw: unknown): raw is EphemeralMediaReqPayload {
  if (!raw || typeof raw !== 'object') return false;
  const p = raw as Record<string, unknown>;
  return (
    typeof p.messageId === 'string' && p.messageId.length > 0 &&
    typeof p.mediaId === 'string' && SAFE_MEDIA_ID_REGEX.test(p.mediaId) &&
    typeof p.senderId === 'string' && p.senderId.length > 0 &&
    typeof p.recipientId === 'string' && p.recipientId.length > 0
  );
}

function isValidReactionPayload(raw: unknown): raw is EphemeralDmReactionPayload {
  if (!raw || typeof raw !== 'object') return false;
  const p = raw as Record<string, unknown>;
  return (
    typeof p.messageId === 'string' && p.messageId.length > 0 &&
    typeof p.senderId === 'string' && p.senderId.length > 0 &&
    typeof p.recipientId === 'string' && p.recipientId.length > 0 &&
    typeof p.emoji === 'string' && p.emoji.trim().length > 0 && p.emoji.trim().length <= 16
  );
}

function isValidTypingPayload(raw: unknown): raw is EphemeralDmTypingPayload {
  if (!raw || typeof raw !== 'object') return false;
  const p = raw as Record<string, unknown>;
  const validActivity = p.activity === undefined || p.activity === 'typing' || p.activity === 'recording';
  return (
    typeof p.senderId === 'string' && p.senderId.length > 0 &&
    typeof p.recipientId === 'string' && p.recipientId.length > 0 &&
    typeof p.typing === 'boolean' &&
    validActivity
  );
}

export function sanitizeIncomingDmPayload(raw: unknown): EphemeralDmPayload | null {
  if (!isValidDmPayload(raw)) return null;
  const replyTo = sanitizeReplyMeta(raw.replyTo);
  const media = sanitizeMediaMeta(raw.media);
  return {
    id: raw.id.slice(0, 128),
    senderId: raw.senderId.slice(0, 128),
    senderName: typeof raw.senderName === 'string' ? raw.senderName.slice(0, 64) : 'Participante',
    senderHandle: typeof raw.senderHandle === 'string' ? raw.senderHandle.slice(0, 40) : '',
    senderAvatar: typeof raw.senderAvatar === 'string' ? raw.senderAvatar : '',
    recipientId: raw.recipientId.slice(0, 128),
    text: raw.text.slice(0, 4_000),
    sentAt: raw.sentAt,
    ...(replyTo ? { replyTo } : {}),
    ...(media ? { media } : {})
  };
}

export function sanitizeIncomingReactionPayload(raw: unknown): EphemeralDmReactionPayload | null {
  if (!isValidReactionPayload(raw)) return null;
  return {
    messageId: raw.messageId.slice(0, 128),
    senderId: raw.senderId.slice(0, 128),
    recipientId: raw.recipientId.slice(0, 128),
    emoji: raw.emoji.trim().slice(0, 16)
  };
}

export function sanitizeIncomingAvatarPayload(raw: unknown): EphemeralDmAvatarPayload | null {
  if (!isValidAvatarPayload(raw)) return null;
  return {
    senderId: raw.senderId.slice(0, 128),
    recipientId: raw.recipientId.slice(0, 128),
    avatar: raw.avatar.trim(),
    updatedAt: raw.updatedAt
  };
}

function isValidAvatarPayload(raw: unknown): raw is EphemeralDmAvatarPayload {
  if (!raw || typeof raw !== 'object') return false;
  const p = raw as Record<string, unknown>;
  return (
    typeof p.senderId === 'string' && p.senderId.length > 0 &&
    typeof p.recipientId === 'string' && p.recipientId.length > 0 &&
    isValidEphemeralAvatar(p.avatar) &&
    typeof p.updatedAt === 'number' && Number.isFinite(p.updatedAt)
  );
}

function isValidAvatarReqPayload(raw: unknown): raw is EphemeralDmAvatarReqPayload {
  if (!raw || typeof raw !== 'object') return false;
  const p = raw as Record<string, unknown>;
  return (
    typeof p.senderId === 'string' && p.senderId.length > 0 &&
    typeof p.recipientId === 'string' && p.recipientId.length > 0
  );
}

export function subscribeDirectMessages(
  userId: string,
  callbacks: {
    onMessage: (msg: EphemeralDmPayload) => void;
    onAck: (ack: EphemeralDmAckPayload) => void;
    onMediaChunk?: (chunk: EphemeralMediaChunkPayload) => void;
    onMediaRequest?: (req: EphemeralMediaReqPayload) => void;
    onReaction?: (react: EphemeralDmReactionPayload) => void;
    onTyping?: (typing: EphemeralDmTypingPayload) => void;
    onAvatar?: (avatar: EphemeralDmAvatarPayload) => void;
    onAvatarRequest?: (req: EphemeralDmAvatarReqPayload) => void;
  }
): () => void {
  const topic = dmInboxTopic(userId);
  const channel = supabase.channel(topic, {
    config: { broadcast: { self: false, ack: false } }
  });

  channel
    .on('broadcast', { event: 'dm' }, ({ payload }) => {
      const sanitized = sanitizeIncomingDmPayload(payload);
      if (!sanitized) return;
      callbacks.onMessage(sanitized);
    })
    .on('broadcast', { event: 'dm-ack' }, ({ payload }) => {
      if (!isValidDmAckPayload(payload)) return;
      callbacks.onAck({
        readIds: Array.isArray(payload.readIds)
          ? payload.readIds.slice(0, 64).filter(id => typeof id === 'string' && id.length > 0 && id.length <= 128)
          : undefined,
        messageId: payload.messageId.slice(0, 128),
        senderId: payload.senderId.slice(0, 128),
        recipientId: payload.recipientId.slice(0, 128)
      });
    })
    .on('broadcast', { event: 'dm-media-chunk' }, ({ payload }) => {
      if (!callbacks.onMediaChunk || !isValidMediaChunkPayload(payload)) return;
      callbacks.onMediaChunk({
        messageId: payload.messageId.slice(0, 128),
        mediaId: payload.mediaId.slice(0, 128),
        senderId: payload.senderId.slice(0, 128),
        recipientId: payload.recipientId.slice(0, 128),
        index: payload.index,
        total: payload.total,
        dataBase64: payload.dataBase64
      });
    })
    .on('broadcast', { event: 'dm-media-req' }, ({ payload }) => {
      if (!callbacks.onMediaRequest || !isValidMediaReqPayload(payload)) return;
      callbacks.onMediaRequest({
        messageId: payload.messageId.slice(0, 128),
        mediaId: payload.mediaId.slice(0, 128),
        senderId: payload.senderId.slice(0, 128),
        recipientId: payload.recipientId.slice(0, 128)
      });
    })
    .on('broadcast', { event: 'dm-react' }, ({ payload }) => {
      if (!callbacks.onReaction) return;
      const sanitized = sanitizeIncomingReactionPayload(payload);
      if (!sanitized) return;
      callbacks.onReaction(sanitized);
    })
    .on('broadcast', { event: 'dm-typing' }, ({ payload }) => {
      if (!callbacks.onTyping || !isValidTypingPayload(payload)) return;
      callbacks.onTyping({
        senderId: payload.senderId.slice(0, 128),
        recipientId: payload.recipientId.slice(0, 128),
        typing: payload.typing,
        activity: payload.activity === 'recording' ? 'recording' : 'typing'
      });
    })
    .on('broadcast', { event: 'dm-avatar' }, ({ payload }) => {
      if (!callbacks.onAvatar) return;
      const sanitized = sanitizeIncomingAvatarPayload(payload);
      if (!sanitized) return;
      callbacks.onAvatar(sanitized);
    })
    .on('broadcast', { event: 'dm-avatar-req' }, ({ payload }) => {
      if (!callbacks.onAvatarRequest || !isValidAvatarReqPayload(payload)) return;
      callbacks.onAvatarRequest({
        senderId: payload.senderId.slice(0, 128),
        recipientId: payload.recipientId.slice(0, 128)
      });
    })
    .subscribe();

  return () => {
    void supabase.removeChannel(channel);
  };
}

async function sendEphemeralBroadcast(
  topic: string,
  event: EphemeralDmEventName,
  payload: EphemeralDmEventPayload
): Promise<boolean> {
  const realtimeTopic = `realtime:${topic}`;
  const existingChannel = supabase.getChannels().find(ch => ch.topic === realtimeTopic);
  const channel = existingChannel ?? supabase.channel(topic);
  const createdTemp = !existingChannel;

  try {
    if (typeof channel.httpSend === 'function') {
      const result = await channel.httpSend(event, payload);
      if (result?.success) return true;
    }
  } catch {
    // Fallback para o endpoint REST de broadcast efêmero abaixo.
  } finally {
    if (createdTemp) {
      await supabase.removeChannel(channel).catch(() => undefined);
    }
  }

  try {
    const { data } = await supabase.auth.getSession();
    const accessToken = data.session?.access_token;
    const headers: Record<string, string> = {
      apikey: SUPABASE_PUBLISHABLE_KEY,
      'Content-Type': 'application/json'
    };
    if (accessToken) {
      headers.Authorization = `Bearer ${accessToken}`;
    }

    const response = await fetch(`${SUPABASE_URL}/realtime/v1/api/broadcast`, {
      method: 'POST',
      headers,
      body: JSON.stringify({
        messages: [{ topic, event, payload }]
      })
    });
    return response.ok;
  } catch {
    return false;
  }
}

export async function sendDirectMessageBroadcast(payload: EphemeralDmPayload): Promise<boolean> {
  if (!payload.recipientId || !payload.id) return false;
  const hasText = typeof payload.text === 'string' && payload.text.trim().length > 0;
  const hasMedia = isValidMediaMeta(payload.media);
  if (!hasText && !hasMedia) return false;
  return sendEphemeralBroadcast(dmInboxTopic(payload.recipientId), 'dm', payload);
}

export async function sendDirectMessageAck(payload: EphemeralDmAckPayload): Promise<boolean> {
  if (!payload.recipientId || !payload.messageId || !payload.senderId) return false;
  return sendEphemeralBroadcast(dmInboxTopic(payload.recipientId), 'dm-ack', payload);
}

export async function sendDirectMediaChunk(payload: EphemeralMediaChunkPayload): Promise<boolean> {
  if (!isValidMediaChunkPayload(payload)) return false;
  return sendEphemeralBroadcast(dmInboxTopic(payload.recipientId), 'dm-media-chunk', payload);
}

export async function sendDirectMediaRequest(payload: EphemeralMediaReqPayload): Promise<boolean> {
  if (!isValidMediaReqPayload(payload)) return false;
  return sendEphemeralBroadcast(dmInboxTopic(payload.recipientId), 'dm-media-req', payload);
}

export async function sendDirectReaction(payload: EphemeralDmReactionPayload): Promise<boolean> {
  if (!isValidReactionPayload(payload)) return false;
  return sendEphemeralBroadcast(dmInboxTopic(payload.recipientId), 'dm-react', payload);
}

export async function sendDirectTyping(payload: EphemeralDmTypingPayload): Promise<boolean> {
  if (!isValidTypingPayload(payload)) return false;
  return sendEphemeralBroadcast(dmInboxTopic(payload.recipientId), 'dm-typing', payload);
}

export async function sendDirectAvatarBroadcast(payload: EphemeralDmAvatarPayload): Promise<boolean> {
  if (!isValidAvatarPayload(payload)) return false;
  return sendEphemeralBroadcast(dmInboxTopic(payload.recipientId), 'dm-avatar', {
    senderId: payload.senderId.slice(0, 128),
    recipientId: payload.recipientId.slice(0, 128),
    avatar: payload.avatar.trim(),
    updatedAt: payload.updatedAt
  });
}

export async function sendDirectAvatarRequest(payload: EphemeralDmAvatarReqPayload): Promise<boolean> {
  if (!isValidAvatarReqPayload(payload)) return false;
  return sendEphemeralBroadcast(dmInboxTopic(payload.recipientId), 'dm-avatar-req', {
    senderId: payload.senderId.slice(0, 128),
    recipientId: payload.recipientId.slice(0, 128)
  });
}

/* ==========================================================================
   E2EE Device Registry & Auto-Deleting Encrypted Offline Relay Queue
   ZERO plaintext ever enters Postgres — only ECDH P-256 + AES-256-GCM ciphertexts.
   ========================================================================== */

export type RelayQueueRow = {
  id: string;
  sender_id: string;
  recipient_id: string;
  recipient_device_id: string;
  message_id: string;
  epk_spki: string;
  iv_b64: string;
  ciphertext_b64: string;
  created_at: string;
};

export type RelayQueueInsertRow = {
  sender_id: string;
  recipient_id: string;
  recipient_device_id: string;
  message_id: string;
  epk_spki: string;
  iv_b64: string;
  ciphertext_b64: string;
};

export async function registerE2eeDevice(
  userId: string,
  deviceId: string,
  publicKeySpki: string,
  platform: 'web' | 'desktop'
): Promise<boolean> {
  if (!userId || !deviceId || !publicKeySpki) return false;
  try {
    const { error } = await supabase
      .from('user_e2ee_devices')
      .upsert(
        {
          user_id: userId,
          device_id: deviceId,
          public_key_spki: publicKeySpki,
          platform,
          updated_at: new Date().toISOString()
        },
        { onConflict: 'user_id,device_id' }
      );
    return !error;
  } catch {
    return false;
  }
}

export async function fetchRecipientE2eeDevices(
  recipientId: string
): Promise<Array<{ device_id: string; public_key_spki: string }>> {
  if (!recipientId) return [];
  try {
    const { data, error } = await supabase
      .from('user_e2ee_devices')
      .select('device_id, public_key_spki')
      .eq('user_id', recipientId)
      .order('updated_at', { ascending: false })
      .limit(10);
    if (error || !Array.isArray(data)) return [];
    return data.filter(
      (row): row is { device_id: string; public_key_spki: string } =>
        typeof row?.device_id === 'string' &&
        row.device_id.length > 0 &&
        typeof row?.public_key_spki === 'string' &&
        row.public_key_spki.length > 0
    );
  } catch {
    return [];
  }
}

export async function enqueueEncryptedRelayRows(rows: RelayQueueInsertRow[]): Promise<boolean> {
  if (rows.length === 0) return false;
  try {
    const { error } = await supabase
      .from('dm_relay_queue')
      .upsert(rows, {
        onConflict: 'recipient_id,recipient_device_id,message_id',
        ignoreDuplicates: true
      });
    return !error;
  } catch {
    return false;
  }
}

export async function fetchPendingRelayRows(
  recipientId: string,
  recipientDeviceId: string
): Promise<RelayQueueRow[]> {
  if (!recipientId || !recipientDeviceId) return [];
  try {
    const { data, error } = await supabase
      .from('dm_relay_queue')
      .select('id, sender_id, recipient_id, recipient_device_id, message_id, epk_spki, iv_b64, ciphertext_b64, created_at')
      .eq('recipient_id', recipientId)
      .eq('recipient_device_id', recipientDeviceId)
      .order('created_at', { ascending: true })
      .limit(100);
    if (error || !Array.isArray(data)) return [];
    return data as RelayQueueRow[];
  } catch {
    return [];
  }
}

export async function deleteRelayRowsByIds(ids: string[]): Promise<void> {
  const uniqueIds = [...new Set(ids.filter(id => typeof id === 'string' && id.length > 0))];
  if (uniqueIds.length === 0) return;
  try {
    await supabase.from('dm_relay_queue').delete().in('id', uniqueIds);
  } catch {
    // Melhor esforço; será removido no próximo ciclo de drenagem.
  }
}

export async function deleteRelayRowByMessageId(
  recipientId: string,
  recipientDeviceId: string,
  messageId: string
): Promise<void> {
  if (!recipientId || !recipientDeviceId || !messageId) return;
  try {
    await supabase
      .from('dm_relay_queue')
      .delete()
      .eq('recipient_id', recipientId)
      .eq('recipient_device_id', recipientDeviceId)
      .eq('message_id', messageId);
  } catch {
    // Melhor esforço.
  }
}

export function subscribeRelayQueueInserts(
  recipientId: string,
  onInsert: () => void
): () => void {
  if (!recipientId) return () => undefined;
  const channel = supabase
    .channel(`sl-relay-queue-${recipientId}`)
    .on(
      'postgres_changes',
      {
        event: 'INSERT',
        schema: 'public',
        table: 'dm_relay_queue',
        filter: `recipient_id=eq.${recipientId}`
      },
      () => {
        onInsert();
      }
    )
    .subscribe();

  return () => {
    void supabase.removeChannel(channel);
  };
}

/* ==========================================================================
   Signal-Style E2EE Temporary Media Relay (Private Supabase Storage Bucket)
   ZERO plaintext media ever enters cloud storage — only random-key AES-256-GCM
   ciphertext blobs, immediately hard-deleted after recipient download.
   ========================================================================== */

export async function uploadEncryptedMediaRelay(
  recipientId: string,
  senderId: string,
  mediaId: string,
  encryptedBytes: Uint8Array
): Promise<string | null> {
  const cleanRecipient = typeof recipientId === 'string' ? recipientId.trim() : '';
  const cleanSender = typeof senderId === 'string' ? senderId.trim() : '';
  const cleanMediaId = typeof mediaId === 'string' ? mediaId.trim() : '';
  if (
    !SAFE_RELAY_ID_SEGMENT_REGEX.test(cleanRecipient) ||
    !SAFE_RELAY_ID_SEGMENT_REGEX.test(cleanSender) ||
    !SAFE_MEDIA_ID_REGEX.test(cleanMediaId) ||
    !(encryptedBytes instanceof Uint8Array) ||
    encryptedBytes.byteLength <= 16
  ) {
    return null;
  }

  const relayPath = `${cleanRecipient}/${cleanSender}/${cleanMediaId}.bin`;
  if (!SAFE_MEDIA_RELAY_PATH_REGEX.test(relayPath)) return null;

  try {
    const copy = new Uint8Array(encryptedBytes.byteLength);
    copy.set(encryptedBytes);
    const blob = new Blob([copy.buffer], { type: 'application/octet-stream' });
    const { error } = await supabase.storage
      .from(E2EE_MEDIA_RELAY_BUCKET)
      .upload(relayPath, blob, {
        contentType: 'application/octet-stream',
        upsert: true
      });
    if (error) return null;
    return relayPath;
  } catch {
    return null;
  }
}

export async function downloadEncryptedMediaRelay(relayPath: string): Promise<Uint8Array | null> {
  const cleanPath = typeof relayPath === 'string' ? relayPath.trim() : '';
  if (!SAFE_MEDIA_RELAY_PATH_REGEX.test(cleanPath)) return null;

  try {
    const { data, error } = await supabase.storage
      .from(E2EE_MEDIA_RELAY_BUCKET)
      .download(cleanPath);
    if (error || !data) return null;
    const bytes = new Uint8Array(await data.arrayBuffer());
    return bytes.byteLength > 16 ? bytes : null;
  } catch {
    return null;
  }
}

export async function deleteEncryptedMediaRelay(relayPath: string): Promise<void> {
  const cleanPath = typeof relayPath === 'string' ? relayPath.trim() : '';
  if (!SAFE_MEDIA_RELAY_PATH_REGEX.test(cleanPath)) return;

  try {
    await supabase.storage
      .from(E2EE_MEDIA_RELAY_BUCKET)
      .remove([cleanPath]);
  } catch {
    // Melhor esforço; política de expiração limpa blobs remanescentes.
  }
}
