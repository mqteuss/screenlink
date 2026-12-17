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
        avatar: params.avatar || 'orbit',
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
      avatar: avatar || 'orbit',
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
  if (updates.avatar !== undefined) payload.avatar = updates.avatar;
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

export async function respondToRoomInvite(inviteId: string, status: 'accepted' | 'declined'): Promise<void> {
  await supabase.from('room_invites').update({ status }).eq('id', inviteId);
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
