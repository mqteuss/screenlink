import { memo } from 'react';
import { Avatar } from './Avatar';
import { BrandMark, Icon, MotionIcon } from './Icons';
import { MotionText } from './UiControls';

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

            <button
              className={`topbar-connection-pill room-status-${connectionQuality}`}
              type="button"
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
              <span className="topbar-connection-tooltip" role="tooltip">
                <strong>
                  {!signalingConnected
                    ? 'Reconectando sinalização'
                    : connectedPeerCount === 0
                      ? 'Sala pronta'
                      : mediaLatency === null
                        ? 'Medindo conexão'
                        : `${latencyLabel} ms · ${packetLossLabel} perda`}
                </strong>
                <small>
                  {!signalingConnected
                    ? `${connectedPeerCount} par${connectedPeerCount === 1 ? '' : 'es'} P2P preservado${connectedPeerCount === 1 ? '' : 's'}`
                    : connectedPeerCount === 0
                      ? `Aguardando participantes · ${turnAvailable ? 'relay disponível' : 'P2P direto'}`
                      : `${connectedPeerCount} par${connectedPeerCount === 1 ? '' : 'es'} WebRTC · ${turnAvailable ? 'relay disponível' : 'conexão direta'}`}
                </small>
              </span>
            </button>
          </div>
        )}
      </div>

      <div className="topbar-right">
        {!phone && (
          <nav className="topbar-nav" aria-label="Painéis laterais">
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
