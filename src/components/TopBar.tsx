import { memo, useEffect, useRef, useState } from 'react';
import { Avatar } from './Avatar';
import { BrandMark, Icon, MotionIcon } from './Icons';
import { MotionText } from './UiControls';
import { SelectionInk } from './SelectionInk';
import '../liquid-shell-motion.css';

function useCompactDesktop() {
  const [compact, setCompact] = useState(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') return false;
    return window.matchMedia('(max-width: 1120px)').matches;
  });

  useEffect(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') return undefined;
    const mq = window.matchMedia('(max-width: 1120px)');
    const handleChange = () => setCompact(mq.matches);
    handleChange();
    if (typeof mq.addEventListener === 'function') {
      mq.addEventListener('change', handleChange);
      return () => mq.removeEventListener('change', handleChange);
    }
    mq.addListener(handleChange);
    return () => mq.removeListener(handleChange);
  }, []);

  return compact;
}

export type DrawerTab = 'chat' | 'room' | 'friends';

export interface TopBarProps {
  inCall: boolean;
  desktopApp: boolean;
  phone: boolean;
  roomLabel: string;
  hasJoinCode: boolean;
  hasInviteToken: boolean;
  copied: 'code' | 'link' | '';
  connectionQuality: string;
  connectionStatusLabel: string;
  signalingConnected: boolean;
  mediaLatency: number | null;
  latencyLabel: string;
  packetLossLabel: string;
  connectedPeerCount: number;
  turnAvailable: boolean;
  participantCount: number;
  unreadMessages: number;
  incomingFriendRequests: number;
  onlineFriendsCount: number;
  drawerTab: DrawerTab | null;
  hasUpdateBadge: boolean;
  profileName: string;
  profileAvatar: string;
  speaking: boolean;
  isLeader: boolean;
  animationsEnabled: boolean;
  showSidebarToggle?: boolean;
  sidebarOpen?: boolean;
  dmUnreadTotal?: number;
  onToggleSidebar?: () => void;
  onCopy: (kind: 'code' | 'link') => void;
  onOpenQr: () => void;
  onToggleDrawer: (tab: DrawerTab) => void;
  onOpenSettings: (tab?: 'profile' | 'audio' | 'video' | 'interface') => void;
}

export const TopBar = memo(function TopBar({
  inCall,
  desktopApp,
  phone,
  roomLabel,
  hasJoinCode,
  hasInviteToken,
  copied,
  connectionQuality,
  connectionStatusLabel,
  signalingConnected,
  mediaLatency,
  latencyLabel,
  packetLossLabel,
  connectedPeerCount,
  turnAvailable,
  participantCount,
  unreadMessages,
  incomingFriendRequests,
  onlineFriendsCount,
  drawerTab,
  hasUpdateBadge,
  profileName,
  profileAvatar,
  speaking,
  isLeader,
  animationsEnabled,
  showSidebarToggle = false,
  sidebarOpen = false,
  dmUnreadTotal = 0,
  onToggleSidebar,
  onCopy,
  onOpenQr,
  onToggleDrawer,
  onOpenSettings
}: TopBarProps) {
  const compactDesktop = useCompactDesktop();
  const useCompactInvite = !phone && compactDesktop;
  const [connectionOpen, setConnectionOpen] = useState(false);
  const [inviteOpen, setInviteOpen] = useState(false);

  const connectionWrapRef = useRef<HTMLDivElement>(null);
  const connectionBtnRef = useRef<HTMLButtonElement>(null);
  const inviteWrapRef = useRef<HTMLDivElement>(null);
  const inviteBtnRef = useRef<HTMLButtonElement>(null);
  const inviteItemRefs = useRef<Array<HTMLButtonElement | null>>([]);

  useEffect(() => {
    if (!inCall) {
      setConnectionOpen(false);
      setInviteOpen(false);
    }
  }, [inCall]);

  useEffect(() => {
    if (!useCompactInvite) setInviteOpen(false);
  }, [useCompactInvite]);

  useEffect(() => {
    if (!connectionOpen && !inviteOpen) return undefined;
    const handlePointerDown = (event: PointerEvent) => {
      const target = event.target as Node | null;
      if (!target) return;
      if (connectionOpen && connectionWrapRef.current && !connectionWrapRef.current.contains(target)) {
        setConnectionOpen(false);
      }
      if (inviteOpen && inviteWrapRef.current && !inviteWrapRef.current.contains(target)) {
        setInviteOpen(false);
      }
    };
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.defaultPrevented || document.activeElement?.closest('[aria-modal="true"]')) return;
      if (event.key === 'Escape') {
        if (inviteOpen) {
          event.preventDefault();
          setInviteOpen(false);
          inviteBtnRef.current?.focus();
          return;
        }
        if (connectionOpen) {
          event.preventDefault();
          setConnectionOpen(false);
          connectionBtnRef.current?.focus();
          return;
        }
      }
      if (inviteOpen && inviteWrapRef.current?.contains(document.activeElement) &&
          (event.key === 'ArrowDown' || event.key === 'ArrowUp')) {
        const items = inviteItemRefs.current.filter(
          (item): item is HTMLButtonElement => Boolean(item && !item.disabled)
        );
        if (!items.length) return;
        event.preventDefault();
        const active = document.activeElement as HTMLElement | null;
        const currentIndex = items.findIndex(item => item === active);
        if (event.key === 'ArrowDown') {
          items[currentIndex === -1 ? 0 : (currentIndex + 1) % items.length].focus();
        } else {
          items[currentIndex === -1 ? items.length - 1 : (currentIndex - 1 + items.length) % items.length].focus();
        }
      }
    };
    document.addEventListener('pointerdown', handlePointerDown);
    document.addEventListener('keydown', handleKeyDown);
    return () => {
      document.removeEventListener('pointerdown', handlePointerDown);
      document.removeEventListener('keydown', handleKeyDown);
    };
  }, [connectionOpen, inviteOpen]);

  const connectionHeaderStatus = !signalingConnected
    ? 'Reconectando sinalização'
    : connectedPeerCount === 0
      ? 'Sala pronta'
      : mediaLatency === null
        ? 'Medindo conexão'
        : 'Conexão ativa';

  const connectionNote = !signalingConnected
    ? 'Mídia P2P preservada enquanto a sinalização reconecta.'
    : connectedPeerCount === 0
      ? 'Compartilhe o código ou link para conectar alguém.'
      : '';

  const inviteCopied = copied === 'code' || copied === 'link';

  return (
    <header className={`app-topbar ${desktopApp ? 'is-electron' : ''} ${inCall ? 'is-in-call' : ''}`}>
      <div className="topbar-left">
        {showSidebarToggle && onToggleSidebar && (
          <button
            type="button"
            className={`topbar-icon-btn topbar-sidebar-toggle ${sidebarOpen ? 'is-active' : ''}`}
            onClick={onToggleSidebar}
            aria-label={sidebarOpen ? 'Ocultar conversas' : 'Mostrar conversas'}
            title={sidebarOpen ? 'Ocultar conversas' : 'Conversas'}
          >
            <Icon name="panelLeft" />
            {!sidebarOpen && dmUnreadTotal > 0 && (
              <span className="topbar-sidebar-badge">{dmUnreadTotal > 99 ? '99+' : dmUnreadTotal}</span>
            )}
          </button>
        )}
        <div className="topbar-brand">
          <BrandMark />
          <strong>{desktopApp ? (inCall ? 'Chamada' : 'Início') : 'ScreenLink'}</strong>
        </div>
      </div>

      <div className="topbar-center">
        {inCall && (
          <div className="topbar-call-cluster">
            {useCompactInvite ? (
              <div ref={inviteWrapRef} className="topbar-invite-wrap">
                <button
                  ref={inviteBtnRef}
                  type="button"
                  className={`topbar-invite-btn ${inviteOpen ? 'is-open' : ''} ${inviteCopied ? 'is-copied' : ''}`}
                  onClick={() => {
                    setInviteOpen(open => {
                      const next = !open;
                      if (next) setConnectionOpen(false);
                      return next;
                    });
                  }}
                  aria-expanded={inviteOpen}
                  aria-haspopup="menu"
                  aria-controls="topbar-invite-menu"
                >
                  <MotionIcon active={inviteCopied} activeIcon="check" inactiveIcon="link" />
                  <MotionText value={inviteCopied ? 'Copiado' : 'Convidar'} enabled={animationsEnabled} />
                </button>
                <div
                  id="topbar-invite-menu"
                  className="topbar-invite-menu sl-glass-popover"
                  data-expanded={inviteOpen}
                  inert={!inviteOpen}
                  aria-hidden={!inviteOpen}
                  role="menu"
                  aria-label="Opções de convite"
                >
                  <button
                    ref={el => { inviteItemRefs.current[0] = el; }}
                    type="button"
                    role="menuitem"
                    className={`topbar-menu-item ${copied === 'code' ? 'is-copied' : ''}`}
                    disabled={!hasJoinCode}
                    onClick={() => onCopy('code')}
                  >
                    <MotionIcon active={copied === 'code'} activeIcon="check" inactiveIcon="copy" />
                    <span>{copied === 'code' ? 'Código copiado' : 'Copiar código'}</span>
                    <strong className="topbar-menu-code">{roomLabel}</strong>
                  </button>
                  <button
                    ref={el => { inviteItemRefs.current[1] = el; }}
                    type="button"
                    role="menuitem"
                    className={`topbar-menu-item ${copied === 'link' ? 'is-copied' : ''}`}
                    onClick={() => onCopy('link')}
                  >
                    <MotionIcon active={copied === 'link'} activeIcon="check" inactiveIcon="link" />
                    <span>{copied === 'link' ? 'Link copiado' : 'Copiar link'}</span>
                  </button>
                  <button
                    ref={el => { inviteItemRefs.current[2] = el; }}
                    type="button"
                    role="menuitem"
                    className="topbar-menu-item"
                    disabled={!hasInviteToken}
                    onClick={() => {
                      setInviteOpen(false);
                      onOpenQr();
                    }}
                  >
                    <Icon name="qr" />
                    <span>QR Code</span>
                  </button>
                </div>
              </div>
            ) : (
              <div className="topbar-room-group">
                <button
                  className={`topbar-room-pill ${copied === 'code' ? 'is-copied' : ''}`}
                  type="button"
                  onClick={() => onCopy('code')}
                  disabled={!hasJoinCode}
                  aria-label={copied === 'code' ? `Código ${roomLabel} copiado` : `Copiar código da sala ${roomLabel}`}
                  title="Copiar código da sala"
                >
                  <MotionIcon active={copied === 'code'} activeIcon="check" inactiveIcon="copy" />
                  <span className="topbar-room-pill-label">
                    {copied === 'code' ? (
                      <span className="is-copied-copy">Copiado</span>
                    ) : (
                      <>
                        <span>Sala</span>
                        <strong>{roomLabel}</strong>
                      </>
                    )}
                  </span>
                </button>
                {!phone && (
                  <>
                    <button
                      className={`topbar-micro-btn ${copied === 'link' ? 'is-copied' : ''}`}
                      type="button"
                      onClick={() => onCopy('link')}
                      aria-label={copied === 'link' ? 'Link copiado' : 'Copiar link da chamada'}
                      title={copied === 'link' ? 'Link copiado!' : 'Copiar link completo'}
                    >
                      <MotionIcon active={copied === 'link'} activeIcon="check" inactiveIcon="link" />
                    </button>
                    <button
                      className="topbar-micro-btn"
                      type="button"
                      onClick={onOpenQr}
                      disabled={!hasInviteToken}
                      aria-label="Abrir QR Code da chamada"
                      title="QR Code da sala"
                    >
                      <Icon name="qr" />
                    </button>
                  </>
                )}
              </div>
            )}

            <div ref={connectionWrapRef} className="topbar-connection-wrap">
              <button
                ref={connectionBtnRef}
                className={`topbar-connection-pill room-status-${connectionQuality} ${connectionOpen ? 'is-open' : ''}`}
                type="button"
                aria-expanded={connectionOpen}
                aria-controls="topbar-connection-popover"
                onClick={() => {
                  setConnectionOpen(open => {
                    const next = !open;
                    if (next) setInviteOpen(false);
                    return next;
                  });
                }}
                aria-label={
                  !signalingConnected
                    ? 'Reconectando sinalização; mídia P2P preservada'
                    : mediaLatency === null
                      ? 'Conexão P2P aguardando medição'
                      : `Conexão P2P com ${mediaLatency} ms de latência e ${packetLossLabel} de perda`
                }
              >
                <i aria-hidden="true" />
                <MotionText value={connectionStatusLabel} enabled={animationsEnabled} />
              </button>
              <div
                id="topbar-connection-popover"
                className="topbar-connection-popover sl-glass-popover"
                data-expanded={connectionOpen}
                inert={!connectionOpen}
                aria-hidden={!connectionOpen}
                role="region"
                aria-label="Detalhes da conexão"
              >
                <div className="topbar-connection-popover-head">
                  <i className={`room-status-dot room-status-${connectionQuality}`} aria-hidden="true" />
                  <strong>{connectionHeaderStatus}</strong>
                </div>
                <dl className="topbar-connection-rows">
                  <div>
                    <dt>Latência</dt>
                    <dd>{mediaLatency === null ? 'Aguardando' : `${latencyLabel} ms`}</dd>
                  </div>
                  <div>
                    <dt>Perda</dt>
                    <dd>{mediaLatency === null ? '—' : packetLossLabel}</dd>
                  </div>
                  <div>
                    <dt>Pares P2P</dt>
                    <dd>{connectedPeerCount}</dd>
                  </div>
                  <div>
                    <dt>Rota</dt>
                    <dd>{turnAvailable ? 'Relay disponível' : 'P2P direto'}</dd>
                  </div>
                </dl>
                {connectionNote && <p className="topbar-connection-note">{connectionNote}</p>}
              </div>
            </div>
          </div>
        )}
      </div>

      <div className="topbar-right">
        {!phone && (
          <nav className="topbar-nav sl-glass-selection" aria-label="Painéis laterais">
            <SelectionInk selection={drawerTab ?? ''} selector='[aria-pressed="true"]' />
            {inCall && (
              <>
                <button
                  type="button"
                  className={`topbar-nav-btn ${drawerTab === 'chat' ? 'is-active' : ''}`}
                  onClick={() => onToggleDrawer('chat')}
                  aria-pressed={drawerTab === 'chat'}
                  aria-label={unreadMessages ? `Chat (${unreadMessages} não lidas)` : 'Chat da chamada'}
                  title="Chat"
                >
                  <Icon name="chat" />
                  <span className="topbar-nav-label">Chat</span>
                  {unreadMessages > 0 && (
                    <span className="topbar-badge">{unreadMessages > 99 ? '99+' : unreadMessages}</span>
                  )}
                </button>
                <button
                  type="button"
                  className={`topbar-nav-btn ${drawerTab === 'room' ? 'is-active' : ''}`}
                  onClick={() => onToggleDrawer('room')}
                  aria-pressed={drawerTab === 'room'}
                  aria-label={`Participantes na chamada (${participantCount})`}
                  title="Participantes e convite"
                >
                  <Icon name="users" />
                  <span className="topbar-nav-label">Sala</span>
                  <span className="topbar-count">{participantCount}</span>
                </button>
              </>
            )}

            <button
              type="button"
              className={`topbar-nav-btn ${drawerTab === 'friends' ? 'is-active' : ''}`}
              onClick={() => onToggleDrawer('friends')}
              aria-pressed={drawerTab === 'friends'}
              aria-label="Amigos"
              title="Amigos e convites diretos"
            >
              <Icon name="userPlus" />
              <span className="topbar-nav-label">Amigos</span>
              {incomingFriendRequests > 0 ? (
                <span className="topbar-badge is-alert">{incomingFriendRequests}</span>
              ) : onlineFriendsCount > 0 ? (
                <span className="topbar-online-pill">
                  <i aria-hidden="true" />
                  {onlineFriendsCount}
                </span>
              ) : null}
            </button>
          </nav>
        )}

        <div className="topbar-divider" aria-hidden="true" />

        <button
          type="button"
          className="topbar-icon-btn"
          onClick={() => onOpenSettings(inCall ? 'audio' : 'video')}
          aria-label="Configurações"
          title="Configurações (Ctrl+,)"
        >
          <Icon name="settings" />
          {hasUpdateBadge && <i className="topbar-update-dot" aria-label="Atualização disponível" />}
        </button>

        <button
          type="button"
          className="topbar-profile-btn"
          onClick={() => onOpenSettings('profile')}
          aria-label="Perfil e conta"
          title="Editar perfil e conta"
        >
          <Avatar
            avatar={profileAvatar}
            name={profileName}
            speaking={speaking}
            leader={isLeader}
            size="xs"
          />
          {!phone && <span className="topbar-profile-name">{profileName}</span>}
        </button>
      </div>
    </header>
  );
});
