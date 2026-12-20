import '../liquid-chat-motion.css';
import { memo, useEffect, useId, useMemo, useRef, useState, type FormEvent } from 'react';
import { Avatar } from './Avatar';
import { BrandMark, Icon } from './Icons';
import type { LocalConversation } from '../localMessageStore';
import { dmConversationId } from '../localMessageStore';
import {
  normalizeUsername,
  type CloudProfile,
  type FriendItem,
  type FriendRequestItem
} from '../supabaseClient';

export type ActiveAppView = 'lobby' | 'dm' | 'room';

export type MergedConversationItem = {
  conversationId: string;
  peerUserId: string;
  title: string;
  handle: string;
  avatar: string;
  online: boolean;
  lastMessageText: string;
  lastMessageAt: number;
  unreadCount: number;
};

const TIME_FORMAT = new Intl.DateTimeFormat('pt-BR', { hour: '2-digit', minute: '2-digit' });
const DAY_MONTH_FORMAT = new Intl.DateTimeFormat('pt-BR', { day: '2-digit', month: '2-digit' });

function formatCompactTime(timestamp: number): string {
  if (!timestamp || !Number.isFinite(timestamp)) return '';
  const date = new Date(timestamp);
  const now = new Date();
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const startOfYesterday = startOfToday - 86_400_000;
  if (timestamp >= startOfToday) return TIME_FORMAT.format(date);
  if (timestamp >= startOfYesterday) return 'Ontem';
  return DAY_MONTH_FORMAT.format(date);
}

export interface MessagingSidebarProps {
  activeView: ActiveAppView;
  activeDmId: string | null;
  signedIn: boolean;
  cloudProfile: CloudProfile | null;
  profileName: string;
  profileAvatar: string;
  friends: FriendItem[];
  incomingRequests: FriendRequestItem[];
  conversations: LocalConversation[];
  peerActivities?: Record<string, 'typing' | 'recording'>;
  mutedConversationIds?: Set<string>;
  inRoom: boolean;
  roomLabel: string;
  participantCount: number;
  hasUpdateBadge: boolean;
  speaking: boolean;
  isLeader: boolean;
  desktopApp: boolean;
  searchFocusTrigger?: number;
  className?: string;
  onOrderedItemsChange?: (items: MergedConversationItem[]) => void;
  onSelectLobby: () => void;
  onSelectDm: (item: MergedConversationItem) => void;
  onJumpToRoom: () => void;
  onLeaveRoom: () => void;
  onOpenAuth: () => void;
  onOpenSettings: (tab?: 'profile' | 'audio' | 'video' | 'interface') => void;
  onSendFriendRequest: (username: string) => Promise<{ ok: boolean; message: string }>;
  onAcceptRequest: (friendshipId: string) => Promise<void>;
  onRejectRequest: (friendshipId: string) => Promise<void>;
}

export const MessagingSidebar = memo(function MessagingSidebar({
  activeView,
  activeDmId,
  signedIn,
  cloudProfile,
  profileName,
  profileAvatar,
  friends,
  incomingRequests,
  conversations,
  peerActivities,
  mutedConversationIds,
  inRoom,
  roomLabel,
  participantCount,
  hasUpdateBadge,
  speaking,
  isLeader,
  desktopApp,
  searchFocusTrigger = 0,
  className = '',
  onOrderedItemsChange,
  onSelectLobby,
  onSelectDm,
  onJumpToRoom,
  onLeaveRoom,
  onOpenAuth,
  onOpenSettings,
  onSendFriendRequest,
  onAcceptRequest,
  onRejectRequest
}: MessagingSidebarProps) {
  const [searchQuery, setSearchQuery] = useState('');
  const [addFriendOpen, setAddFriendOpen] = useState(false);
  const [friendHandle, setFriendHandle] = useState('');
  const [addingFriend, setAddingFriend] = useState(false);
  const [requestFeedback, setRequestFeedback] = useState<{ ok: boolean; text: string } | null>(null);
  const searchInputRef = useRef<HTMLInputElement>(null);
  const addFriendButtonRef = useRef<HTMLButtonElement>(null);
  const addFriendPanelId = useId();
  const lastSearchFocusRef = useRef(searchFocusTrigger);

  const sortedItems = useMemo<MergedConversationItem[]>(() => {
    const byId = new Map<string, MergedConversationItem>();

    for (const conv of conversations) {
      if (conv.kind !== 'dm' || !conv.peerUserId) continue;
      byId.set(conv.id, {
        conversationId: conv.id,
        peerUserId: conv.peerUserId,
        title: conv.title || conv.handle || 'Amigo',
        handle: conv.handle || '',
        avatar: conv.avatar || 'orbit',
        online: false,
        lastMessageText: conv.lastMessageText || '',
        lastMessageAt: conv.lastMessageAt || 0,
        unreadCount: conv.unreadCount || 0
      });
    }

    for (const friend of friends) {
      const convId = dmConversationId(friend.profile.id);
      const existing = byId.get(convId);
      byId.set(convId, {
        conversationId: convId,
        peerUserId: friend.profile.id,
        title: friend.profile.display_name || friend.profile.username,
        handle: friend.profile.username,
        avatar: existing?.avatar?.startsWith('data:image/')
          ? existing.avatar
          : friend.profile.avatar || existing?.avatar || 'orbit',
        online: friend.online,
        lastMessageText: existing?.lastMessageText || '',
        lastMessageAt: existing?.lastMessageAt || 0,
        unreadCount: existing?.unreadCount || 0
      });
    }

    const list = [...byId.values()];
    list.sort((a, b) => {
      const aHasMsg = a.lastMessageAt > 0 ? 1 : 0;
      const bHasMsg = b.lastMessageAt > 0 ? 1 : 0;
      if (aHasMsg !== bHasMsg) return bHasMsg - aHasMsg;
      if (a.lastMessageAt !== b.lastMessageAt) return b.lastMessageAt - a.lastMessageAt;
      if (a.online !== b.online) return Number(b.online) - Number(a.online);
      return a.title.localeCompare(b.title, 'pt-BR');
    });

    return list;
  }, [conversations, friends]);

  const mergedItems = useMemo(() => {
    const term = searchQuery.trim().toLowerCase().replace(/^@+/, '');
    if (!term) return sortedItems;
    return sortedItems.filter(item =>
      item.title.toLowerCase().includes(term) || item.handle.toLowerCase().includes(term)
    );
  }, [sortedItems, searchQuery]);

  useEffect(() => {
    onOrderedItemsChange?.(mergedItems);
  }, [mergedItems, onOrderedItemsChange]);

  useEffect(() => {
    if (searchFocusTrigger === lastSearchFocusRef.current) return;
    lastSearchFocusRef.current = searchFocusTrigger;
    window.requestAnimationFrame(() => {
      searchInputRef.current?.focus();
      searchInputRef.current?.select();
    });
  }, [searchFocusTrigger]);

  const handleToggleAddFriend = () => {
    if (!signedIn) {
      onOpenAuth();
      return;
    }
    setAddFriendOpen(open => !open);
    setRequestFeedback(null);
  };

  const handleAddFriendSubmit = async (event: FormEvent) => {
    event.preventDefault();
    const cleaned = normalizeUsername(friendHandle);
    if (!cleaned || addingFriend) return;
    setAddingFriend(true);
    setRequestFeedback(null);
    const result = await onSendFriendRequest(cleaned);
    setAddingFriend(false);
    setRequestFeedback({ ok: result.ok, text: result.message });
    if (result.ok) setFriendHandle('');
  };

  const showActiveCallBar = inRoom && activeView !== 'room';
  const callBarLabel = roomLabel && roomLabel !== '------'
    ? `Em chamada · ${roomLabel}`
    : `Em chamada · ${participantCount || 1}`;

  return (
    <aside
      className={`sl-sidebar ${desktopApp ? 'is-electron' : ''} ${className}`}
      aria-label="Conversas e amigos"
      data-glass-conversations
    >
      <header className="sl-sidebar-header">
        <button
          type="button"
          className="sl-sidebar-brand"
          onClick={onSelectLobby}
          title="Chamadas"
        >
          <BrandMark />
          <span>ScreenLink</span>
        </button>
        <div className="sl-sidebar-header-actions">
          <button
            type="button"
            className={`sl-sidebar-icon-btn ${activeView === 'lobby' ? 'is-active' : ''}`}
            onClick={onSelectLobby}
            aria-label="Nova chamada ou entrar por código"
            title="Nova chamada ou entrar por código"
          >
            <Icon name="plus" />
          </button>
          <button
            type="button"
            className={`sl-sidebar-icon-btn ${addFriendOpen ? 'is-active' : ''}`}
            ref={addFriendButtonRef}
            onClick={handleToggleAddFriend}
            aria-controls={signedIn && addFriendOpen ? addFriendPanelId : undefined}
            aria-label="Adicionar amigo"
            aria-expanded={signedIn ? addFriendOpen : undefined}
            title="Adicionar amigo (@usuario)"
          >
            <Icon name="userPlus" />
          </button>
        </div>
      </header>

      {showActiveCallBar && (
        <div className="sl-call-minibar" role="region" aria-label="Chamada ativa">
          <button type="button" className="sl-call-minibar-main" onClick={onJumpToRoom}>
            <span className="sl-call-dot" aria-hidden="true" />
            <span className="sl-call-minibar-text">{callBarLabel}</span>
          </button>
          <button
            type="button"
            className="sl-call-minibar-hangup"
            onClick={onLeaveRoom}
            aria-label="Sair da chamada"
            title="Sair da chamada"
          >
            <Icon name="hangup" />
          </button>
        </div>
      )}

      <div className="sl-sidebar-search-wrap">
        <label className="sl-sidebar-search">
          <Icon name="search" />
          <input
            ref={searchInputRef}
            type="search"
            value={searchQuery}
            onChange={event => setSearchQuery(event.target.value)}
            placeholder="Buscar"
            aria-label="Buscar conversas"
            autoComplete="off"
            spellCheck={false}
          />
        </label>

        {addFriendOpen && signedIn && (
          <div
            className="sl-sidebar-add-wrap"
            id={addFriendPanelId}
            onKeyDown={event => {
              if (event.key !== 'Escape') return;
              event.preventDefault();
              event.stopPropagation();
              setAddFriendOpen(false);
              setRequestFeedback(null);
              addFriendButtonRef.current?.focus({ preventScroll: true });
            }}
          >
            <form className="sl-sidebar-add-form" onSubmit={event => void handleAddFriendSubmit(event)}>
              <input
                type="text"
                value={friendHandle}
                onChange={event => {
                  setFriendHandle(event.target.value);
                  if (requestFeedback) setRequestFeedback(null);
                }}
                placeholder="@usuario"
                aria-label="Adicionar amigo por @usuario"
                autoCapitalize="none"
                spellCheck={false}
                maxLength={25}
                autoFocus
              />
              <button type="submit" disabled={!friendHandle.trim() || addingFriend}>
                {addingFriend ? '…' : 'Enviar'}
              </button>
            </form>
            {requestFeedback && (
              <p className={`sl-sidebar-feedback ${requestFeedback.ok ? 'is-ok' : 'is-err'}`} role="status">
                {requestFeedback.text}
              </p>
            )}
          </div>
        )}
      </div>

      <div className="sl-conv-scroll">
        {incomingRequests.length > 0 && (
          <details className="sl-requests-section" open={incomingRequests.length === 1}>
            <summary className="sl-section-label sl-requests-summary">Pedidos ({incomingRequests.length})</summary>
            {incomingRequests.map(req => (
              <div className="sl-request-row" key={req.friendshipId}>
                <Avatar avatar={req.profile.avatar} name={req.profile.display_name} size="small" />
                <div className="sl-request-copy">
                  <strong>{req.profile.display_name}</strong>
                  <small>@{req.profile.username}</small>
                </div>
                <div className="sl-request-actions">
                  <button
                    type="button"
                    className="sl-req-btn is-accept"
                    aria-label={`Aceitar ${req.profile.display_name}`}
                    title="Aceitar"
                    onClick={() => void onAcceptRequest(req.friendshipId)}
                  >
                    <Icon name="check" />
                  </button>
                  <button
                    type="button"
                    className="sl-req-btn is-reject"
                    aria-label={`Recusar ${req.profile.display_name}`}
                    title="Recusar"
                    onClick={() => void onRejectRequest(req.friendshipId)}
                  >
                    <Icon name="close" />
                  </button>
                </div>
              </div>
            ))}
          </details>
        )}

        {!signedIn && mergedItems.length === 0 ? (
          <div className="sl-sidebar-empty-auth">
            <p>Entre para conversar com amigos</p>
            <button type="button" className="sl-sidebar-auth-btn" onClick={onOpenAuth}>
              Entrar
            </button>
          </div>
        ) : mergedItems.length === 0 ? (
          <div className="sl-sidebar-empty" key={searchQuery.trim() ? 'no-results' : 'empty'}>
            <p>{searchQuery.trim() ? 'Nenhuma conversa encontrada' : 'Nenhuma conversa ainda'}</p>
          </div>
        ) : (
          <ul className="sl-conv-list" role="list">
            {mergedItems.map(item => {
              const isSelected = activeView === 'dm' && activeDmId === item.conversationId;
              const activity = peerActivities?.[item.peerUserId];
              const isMuted = Boolean(mutedConversationIds?.has(item.conversationId));
              const preview = item.lastMessageText
                ? item.lastMessageText
                : item.online
                  ? 'Online'
                  : item.handle
                    ? `@${item.handle}`
                    : 'Offline';
              const timeLabel = formatCompactTime(item.lastMessageAt);

              return (
                <li key={item.conversationId}>
                  <button
                    type="button"
                    className={`sl-conv-item ${isSelected ? 'is-active' : ''}`}
                    aria-current={isSelected ? 'true' : undefined}
                    onClick={() => onSelectDm(item)}
                  >
                    {isSelected && <span className="sl-chat-current-rim" aria-hidden="true" />}
                    <span className="sl-conv-avatar">
                      <Avatar
                        avatar={item.avatar}
                        name={item.title}
                        size="small"
                        online={item.online}
                      />
                    </span>
                    <span className="sl-conv-body">
                      <span className="sl-conv-row-top">
                        <strong>{item.title}</strong>
                        <span className="sl-conv-top-meta">
                          {isMuted && item.unreadCount > 0 && (
                            <span className="sl-conv-muted-icon" title="Conversa silenciada" aria-label="Silenciada">
                              <Icon name="bellOff" />
                            </span>
                          )}
                          {timeLabel && <time>{timeLabel}</time>}
                        </span>
                      </span>
                      <span className="sl-conv-row-bottom">
                        {activity === 'recording' ? (
                          <span className="sl-conv-preview is-recording">
                            <span className="sl-rec-mini-dot" aria-hidden="true" />
                            gravando áudio
                            <span className="sl-typing-dots" aria-hidden="true">
                              <i /><i /><i />
                            </span>
                          </span>
                        ) : activity === 'typing' ? (
                          <span className="sl-conv-preview is-typing">
                            digitando
                            <span className="sl-typing-dots" aria-hidden="true">
                              <i /><i /><i />
                            </span>
                          </span>
                        ) : (
                          <span className={`sl-conv-preview ${item.unreadCount > 0 ? 'is-unread' : ''}`}>
                            {preview}
                          </span>
                        )}
                        {item.unreadCount > 0 ? (
                          <span className="sl-unread-pill" aria-label={`${item.unreadCount} não lidas`}>
                            {item.unreadCount > 99 ? '99+' : item.unreadCount}
                          </span>
                        ) : isMuted ? (
                          <span className="sl-conv-muted-icon" title="Conversa silenciada" aria-label="Silenciada">
                            <Icon name="bellOff" />
                          </span>
                        ) : null}
                      </span>
                    </span>
                  </button>
                </li>
              );
            })}
          </ul>
        )}
      </div>

      <footer className="sl-user-bar">
        <button
          type="button"
          className="sl-user-bar-profile"
          onClick={signedIn ? () => onOpenSettings('profile') : onOpenAuth}
          title={signedIn ? 'Editar perfil' : 'Entrar na conta'}
          aria-label={signedIn ? 'Editar perfil de ' + profileName : 'Entrar na conta'}
        >
          <Avatar
            avatar={profileAvatar}
            name={signedIn ? profileName : 'Convidado'}
            speaking={speaking}
            leader={isLeader}
            online={signedIn ? true : undefined}
            size="small"
          />
          <span className="sl-user-bar-copy">
            <strong>{signedIn ? profileName : 'Convidado'}</strong>
            <small>
              {signedIn && cloudProfile?.username ? `@${cloudProfile.username}` : 'Offline'}
            </small>
          </span>
        </button>

        <div className="sl-user-bar-actions">
          {!signedIn && (
            <button type="button" className="sl-user-login-btn" onClick={onOpenAuth}>
              Entrar
            </button>
          )}
          {activeView === 'dm' && (
            <button
              type="button"
              className="sl-sidebar-icon-btn"
              onClick={onSelectLobby}
              aria-label="Chamadas"
              title="Chamadas"
            >
              <Icon name="phone" />
            </button>
          )}
          <button
            type="button"
            className="sl-sidebar-icon-btn"
            onClick={() => onOpenSettings(inRoom ? 'audio' : 'profile')}
            aria-label="Configurações"
            title="Configurações"
          >
            <Icon name="settings" />
            {hasUpdateBadge && <i className="sl-update-dot" aria-label="Atualização disponível" />}
          </button>
        </div>
      </footer>
    </aside>
  );
});
