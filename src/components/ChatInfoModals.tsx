import { memo, useEffect, useMemo, useRef, useState } from 'react';
import { Avatar } from './Avatar';
import { Icon } from './Icons';
import type { MediaLightboxItem } from './MediaLightbox';
import { loadLocalMediaObjectUrl, type LocalMessage } from '../localMessageStore';
import { formatMediaDuration, formatMediaSize } from '../mediaHelpers';

const DATE_SHORT_FORMAT = new Intl.DateTimeFormat('pt-BR', {
  day: '2-digit',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit'
});

const URL_REGEX = /https?:\/\/[^\s<>"')]+/gi;

function extractLinks(text: string): string[] {
  const matches = text.match(URL_REGEX);
  if (!matches) return [];
  return matches.map(raw => raw.replace(/[.,;:!?]+$/, ''));
}

function getHostnameLabel(url: string): string {
  try {
    return new URL(url).hostname.replace(/^www\./i, '');
  } catch {
    return url;
  }
}

export interface FriendProfileModalProps {
  open: boolean;
  peerName: string;
  peerHandle: string;
  peerAvatar: string;
  peerOnline: boolean;
  inRoom: boolean;
  isMuted: boolean;
  messages: LocalMessage[];
  onClose: () => void;
  onCall: () => void;
  onOpenSharedMedia: () => void;
  onToggleMute: () => void;
  onClearMedia?: () => Promise<void>;
}

export const FriendProfileModal = memo(function FriendProfileModal({
  open,
  peerName,
  peerHandle,
  peerAvatar,
  peerOnline,
  inRoom,
  isMuted,
  messages,
  onClose,
  onCall,
  onOpenSharedMedia,
  onToggleMute,
  onClearMedia
}: FriendProfileModalProps) {
  const [copiedHandle, setCopiedHandle] = useState(false);
  const [confirmClearMedia, setConfirmClearMedia] = useState(false);
  const [clearingMedia, setClearingMedia] = useState(false);

  const stats = useMemo(() => {
    let messageCount = 0;
    let mediaCount = 0;
    let readyMediaCount = 0;
    let totalBytes = 0;
    for (const msg of messages) {
      if (msg.system) continue;
      messageCount += 1;
      if (msg.media) {
        mediaCount += 1;
        if (msg.media.status === 'ready') {
          readyMediaCount += 1;
          totalBytes += Math.max(0, Number(msg.media.size) || 0);
        }
      }
    }
    return { messageCount, mediaCount, readyMediaCount, totalBytes };
  }, [messages]);

  useEffect(() => {
    if (!open) {
      setCopiedHandle(false);
      setConfirmClearMedia(false);
      setClearingMedia(false);
      return undefined;
    }
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        event.stopPropagation();
        onClose();
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [open, onClose]);

  if (!open) return null;

  const handleCopy = () => {
    if (!peerHandle) return;
    const text = `@${peerHandle}`;
    void navigator.clipboard?.writeText(text).then(() => {
      setCopiedHandle(true);
      window.setTimeout(() => setCopiedHandle(false), 1800);
    }).catch(() => undefined);
  };

  const handleClearMediaClick = async () => {
    if (!onClearMedia || clearingMedia) return;
    if (!confirmClearMedia) {
      setConfirmClearMedia(true);
      return;
    }
    setClearingMedia(true);
    try {
      await onClearMedia();
      setConfirmClearMedia(false);
    } finally {
      setClearingMedia(false);
    }
  };

  const statParts = [
    `${stats.messageCount} ${stats.messageCount === 1 ? 'mensagem' : 'mensagens'}`,
    `${stats.mediaCount} ${stats.mediaCount === 1 ? 'mídia' : 'mídias'}`
  ];
  if (stats.totalBytes > 0) {
    statParts.push(formatMediaSize(stats.totalBytes));
  }

  return (
    <div
      className="sl-info-modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label={`Perfil de ${peerName}`}
      onClick={event => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <div className="sl-info-modal sl-profile-modal">
        <button
          type="button"
          className="sl-info-modal-close"
          onClick={onClose}
          aria-label="Fechar perfil"
        >
          <Icon name="x" />
        </button>

        <div className="sl-profile-hero">
          <div className="sl-profile-avatar-lg">
            <Avatar avatar={peerAvatar} name={peerName} size="normal" online={peerOnline} />
          </div>
          <h2 className="sl-profile-name">{peerName}</h2>

          <div className="sl-profile-badges">
            {peerHandle && (
              <button
                type="button"
                className={`sl-profile-handle-pill ${copiedHandle ? 'is-copied' : ''}`}
                onClick={handleCopy}
                title="Copiar @usuario"
              >
                <span>{copiedHandle ? 'Copiado!' : `@${peerHandle}`}</span>
                <Icon name={copiedHandle ? 'check' : 'copy'} />
              </button>
            )}
            <span className={`sl-profile-status-pill ${peerOnline ? 'is-online' : ''}`}>
              <i aria-hidden="true" />
              {peerOnline ? 'Online' : 'Offline'}
            </span>
          </div>

          <div className="sl-profile-stat-pill" title="Armazenado localmente neste dispositivo">
            <Icon name="hardDrive" />
            <span>{statParts.join(' · ')}</span>
          </div>
        </div>

        <div className="sl-profile-actions">
          <button
            type="button"
            className="sl-profile-pill-btn is-primary"
            onClick={() => {
              onClose();
              onCall();
            }}
          >
            <Icon name="phone" />
            <span>{inRoom ? 'Convidar para sala' : 'Ligar'}</span>
          </button>

          <button
            type="button"
            className="sl-profile-pill-btn"
            onClick={() => {
              onClose();
              onOpenSharedMedia();
            }}
          >
            <Icon name="image" />
            <span>Mídias e links</span>
          </button>

          <button
            type="button"
            className="sl-profile-pill-btn"
            onClick={onToggleMute}
          >
            <Icon name={isMuted ? 'bell' : 'bellOff'} />
            <span>{isMuted ? 'Ativar som' : 'Silenciar'}</span>
          </button>

          {onClearMedia && stats.readyMediaCount > 0 && (
            <button
              type="button"
              className={`sl-profile-pill-btn is-danger ${confirmClearMedia ? 'is-confirming' : ''}`}
              onClick={() => void handleClearMediaClick()}
              disabled={clearingMedia}
            >
              <Icon name="trash" />
              <span>
                {clearingMedia
                  ? 'Apagando…'
                  : confirmClearMedia
                    ? 'Confirmar exclusão de mídias?'
                    : 'Apagar mídias locais'}
              </span>
            </button>
          )}
        </div>
      </div>
    </div>
  );
});

type SharedMediaTab = 'media' | 'audio' | 'links';

const GalleryTile = memo(function GalleryTile({
  message,
  onOpenLightbox,
  onRequestMedia
}: {
  message: LocalMessage;
  onOpenLightbox: (item: MediaLightboxItem) => void;
  onRequestMedia: (message: LocalMessage) => void;
}) {
  const media = message.media!;
  const [objectUrl, setObjectUrl] = useState<string | null>(null);
  const [failedLocal, setFailedLocal] = useState(false);

  useEffect(() => {
    let active = true;
    setFailedLocal(false);
    if (media.status !== 'ready' || !media.path) {
      setObjectUrl(null);
      return undefined;
    }
    void loadLocalMediaObjectUrl(media.path, media.mime)
      .then(url => {
        if (!active) return;
        setObjectUrl(url);
        if (!url) setFailedLocal(true);
      })
      .catch(() => {
        if (active) setFailedLocal(true);
      });
    return () => {
      active = false;
    };
  }, [media.path, media.mime, media.status]);

  const effectiveStatus = media.status === 'ready' && failedLocal ? 'missing' : media.status;
  const previewSrc = media.kind === 'video' ? media.thumbBase64 || objectUrl : objectUrl || media.thumbBase64;
  const isReady = effectiveStatus === 'ready' && Boolean(objectUrl);

  const handleClick = () => {
    if (isReady && objectUrl && (media.kind === 'image' || media.kind === 'video')) {
      onOpenLightbox({
        url: objectUrl,
        kind: media.kind,
        name: media.name || (media.kind === 'video' ? 'video.mp4' : 'foto.jpg'),
        senderName: message.senderName,
        sentAt: message.sentAt
      });
    } else if (effectiveStatus === 'missing') {
      onRequestMedia(message);
    }
  };

  return (
    <button
      type="button"
      className={`sl-gallery-tile is-${effectiveStatus}`}
      onClick={handleClick}
      aria-label={
        effectiveStatus === 'missing'
          ? `Baixar ${media.kind === 'video' ? 'vídeo' : 'foto'}`
          : media.kind === 'video'
            ? 'Abrir vídeo'
            : 'Abrir foto'
      }
      title={media.name || (media.kind === 'video' ? 'Vídeo' : 'Foto')}
    >
      {media.kind === 'video' && !media.thumbBase64 && objectUrl ? (
        <video src={objectUrl} muted playsInline preload="metadata" />
      ) : previewSrc ? (
        <img
          src={previewSrc}
          alt={media.name || 'Mídia'}
          className={effectiveStatus === 'missing' ? 'is-blurred' : undefined}
          loading="lazy"
          draggable={false}
        />
      ) : (
        <span className="sl-gallery-placeholder">
          <Icon name={media.kind === 'video' ? 'play' : 'image'} />
        </span>
      )}

      {media.kind === 'video' && (
        <>
          {isReady && (
            <span className="sl-gallery-video-play" aria-hidden="true">
              <Icon name="play" />
            </span>
          )}
          {media.durationMs ? (
            <span className="sl-gallery-duration">{formatMediaDuration(media.durationMs)}</span>
          ) : null}
        </>
      )}

      {effectiveStatus === 'missing' && (
        <span className="sl-gallery-missing-scrim" aria-hidden="true">
          <Icon name="download" />
        </span>
      )}
    </button>
  );
});

const SharedAudioRow = memo(function SharedAudioRow({
  message,
  onRequestMedia,
  onJumpToMessage
}: {
  message: LocalMessage;
  onRequestMedia: (message: LocalMessage) => void;
  onJumpToMessage: (messageId: string) => void;
}) {
  const media = message.media!;
  const [objectUrl, setObjectUrl] = useState<string | null>(null);
  const [failedLocal, setFailedLocal] = useState(false);
  const [playing, setPlaying] = useState(false);
  const audioRef = useRef<HTMLAudioElement>(null);

  useEffect(() => {
    let active = true;
    setFailedLocal(false);
    setPlaying(false);
    if (media.status !== 'ready' || !media.path) {
      setObjectUrl(null);
      return undefined;
    }
    void loadLocalMediaObjectUrl(media.path, media.mime)
      .then(url => {
        if (!active) return;
        setObjectUrl(url);
        if (!url) setFailedLocal(true);
      })
      .catch(() => {
        if (active) setFailedLocal(true);
      });
    return () => {
      active = false;
    };
  }, [media.path, media.mime, media.status]);

  const effectiveStatus = media.status === 'ready' && failedLocal ? 'missing' : media.status;
  const durationLabel = media.durationMs ? formatMediaDuration(media.durationMs) : 'Áudio';
  const sizeLabel = media.size ? formatMediaSize(media.size) : '';

  const togglePlay = () => {
    const el = audioRef.current;
    if (!el || !objectUrl) return;
    if (el.paused) {
      void el.play().catch(() => setPlaying(false));
    } else {
      el.pause();
    }
  };

  return (
    <div className="sl-shared-row">
      {effectiveStatus === 'ready' && objectUrl && (
        <audio
          ref={audioRef}
          src={objectUrl}
          preload="none"
          onPlay={() => setPlaying(true)}
          onPause={() => setPlaying(false)}
          onEnded={() => setPlaying(false)}
        />
      )}
      <button
        type="button"
        className={`sl-shared-row-icon ${effectiveStatus === 'ready' ? 'is-ready' : ''}`}
        onClick={() => {
          if (effectiveStatus === 'ready' && objectUrl) togglePlay();
          else if (effectiveStatus === 'missing') onRequestMedia(message);
        }}
        aria-label={effectiveStatus === 'missing' ? 'Baixar áudio' : playing ? 'Pausar áudio' : 'Reproduzir áudio'}
        title={effectiveStatus === 'missing' ? 'Baixar áudio' : playing ? 'Pausar' : 'Reproduzir'}
      >
        <Icon name={effectiveStatus === 'missing' ? 'download' : playing ? 'pause' : 'play'} />
      </button>

      <div className="sl-shared-row-copy">
        <strong>{message.senderName}</strong>
        <small>
          {[durationLabel, sizeLabel, DATE_SHORT_FORMAT.format(message.sentAt)].filter(Boolean).join(' · ')}
        </small>
      </div>

      <button
        type="button"
        className="sl-shared-row-jump"
        onClick={() => onJumpToMessage(message.id)}
        title="Ver na conversa"
        aria-label="Ver áudio na conversa"
      >
        <Icon name="arrowDown" />
      </button>
    </div>
  );
});

export interface SharedMediaModalProps {
  open: boolean;
  messages: LocalMessage[];
  onClose: () => void;
  onOpenLightbox: (item: MediaLightboxItem) => void;
  onRequestMedia: (message: LocalMessage) => void;
  onJumpToMessage: (messageId: string) => void;
}

export const SharedMediaModal = memo(function SharedMediaModal({
  open,
  messages,
  onClose,
  onOpenLightbox,
  onRequestMedia,
  onJumpToMessage
}: SharedMediaModalProps) {
  const [tab, setTab] = useState<SharedMediaTab>('media');

  useEffect(() => {
    if (!open) return undefined;
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        event.stopPropagation();
        onClose();
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [open, onClose]);

  const { mediaItems, audioItems, linkItems } = useMemo(() => {
    const mediaList: LocalMessage[] = [];
    const audioList: LocalMessage[] = [];
    const linkList: Array<{ key: string; url: string; hostname: string; messageId: string; senderName: string; sentAt: number }> = [];

    for (let i = messages.length - 1; i >= 0; i -= 1) {
      const msg = messages[i]!;
      if (msg.system) continue;
      if (msg.media) {
        if (msg.media.kind === 'image' || msg.media.kind === 'video') {
          mediaList.push(msg);
        } else if (msg.media.kind === 'audio') {
          audioList.push(msg);
        }
      }
      if (msg.text) {
        const urls = extractLinks(msg.text);
        urls.forEach((url, idx) => {
          linkList.push({
            key: `${msg.id}-${idx}`,
            url,
            hostname: getHostnameLabel(url),
            messageId: msg.id,
            senderName: msg.senderName,
            sentAt: msg.sentAt
          });
        });
      }
    }
    return { mediaItems: mediaList, audioItems: audioList, linkItems: linkList };
  }, [messages]);

  if (!open) return null;

  const handleJump = (messageId: string) => {
    onClose();
    onJumpToMessage(messageId);
  };

  return (
    <div
      className="sl-info-modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label="Mídias, áudios e links compartilhados"
      onClick={event => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <div className="sl-info-modal sl-shared-modal">
        <header className="sl-shared-header">
          <h2>Mídias e links</h2>
          <button
            type="button"
            className="sl-info-modal-close is-inline"
            onClick={onClose}
            aria-label="Fechar galeria"
          >
            <Icon name="x" />
          </button>
        </header>

        <div className="sl-shared-tabs" role="tablist" aria-label="Tipo de conteúdo">
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'media'}
            className={tab === 'media' ? 'is-active' : ''}
            onClick={() => setTab('media')}
          >
            Mídia
            <span>{mediaItems.length}</span>
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'audio'}
            className={tab === 'audio' ? 'is-active' : ''}
            onClick={() => setTab('audio')}
          >
            Áudios
            <span>{audioItems.length}</span>
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'links'}
            className={tab === 'links' ? 'is-active' : ''}
            onClick={() => setTab('links')}
          >
            Links
            <span>{linkItems.length}</span>
          </button>
        </div>

        <div className="sl-shared-body">
          {tab === 'media' && (
            mediaItems.length === 0 ? (
              <div className="sl-shared-empty">
                <Icon name="image" />
                <p>Nenhuma foto ou vídeo nesta conversa</p>
              </div>
            ) : (
              <div className="sl-gallery-grid">
                {mediaItems.map(msg => (
                  <GalleryTile
                    key={msg.id}
                    message={msg}
                    onOpenLightbox={onOpenLightbox}
                    onRequestMedia={onRequestMedia}
                  />
                ))}
              </div>
            )
          )}

          {tab === 'audio' && (
            audioItems.length === 0 ? (
              <div className="sl-shared-empty">
                <Icon name="microphone" />
                <p>Nenhum áudio nesta conversa</p>
              </div>
            ) : (
              <div className="sl-shared-list">
                {audioItems.map(msg => (
                  <SharedAudioRow
                    key={msg.id}
                    message={msg}
                    onRequestMedia={onRequestMedia}
                    onJumpToMessage={handleJump}
                  />
                ))}
              </div>
            )
          )}

          {tab === 'links' && (
            linkItems.length === 0 ? (
              <div className="sl-shared-empty">
                <Icon name="link" />
                <p>Nenhum link compartilhado ainda</p>
              </div>
            ) : (
              <div className="sl-shared-list">
                {linkItems.map(item => (
                  <div key={item.key} className="sl-shared-row">
                    <a
                      href={item.url}
                      target="_blank"
                      rel="noreferrer noopener"
                      className="sl-shared-row-icon is-link"
                      aria-label={`Abrir ${item.hostname}`}
                    >
                      <Icon name="link" />
                    </a>
                    <div className="sl-shared-row-copy">
                      <a href={item.url} target="_blank" rel="noreferrer noopener" className="sl-shared-link-url">
                        {item.url}
                      </a>
                      <small>
                        {`${item.hostname} · ${item.senderName} · ${DATE_SHORT_FORMAT.format(item.sentAt)}`}
                      </small>
                    </div>
                    <button
                      type="button"
                      className="sl-shared-row-jump"
                      onClick={() => handleJump(item.messageId)}
                      title="Ver na conversa"
                      aria-label="Ver link na conversa"
                    >
                      <Icon name="arrowDown" />
                    </button>
                  </div>
                ))}
              </div>
            )
          )}
        </div>
      </div>
    </div>
  );
});
