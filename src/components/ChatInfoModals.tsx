import { SelectionInk } from './SelectionInk';
import { memo, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Avatar } from './Avatar';
import { Icon } from './Icons';
import type { MediaLightboxItem } from './MediaLightbox';
import { createAsyncRequestGuard } from '../dmStateGuards';
import {
  listMediaAndLinks,
  loadLocalMediaObjectUrl,
  type LocalMessage,
  type MediaAndLinksKind,
  type MessageCursor
} from '../localMessageStore';
import { formatMediaDuration, formatMediaSize } from '../mediaHelpers';

const DATE_ONLY_FORMAT = new Intl.DateTimeFormat('pt-BR', {
  day: '2-digit',
  month: '2-digit',
  year: 'numeric'
});

const FOCUSABLE_SELECTOR =
  'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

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

type DateFilterKey = 'all' | '7d' | '30d';

const DATE_FILTER_OPTIONS: ReadonlyArray<{ key: DateFilterKey; label: string }> = [
  { key: 'all', label: 'Todas as datas' },
  { key: '7d', label: 'Últimos 7 dias' },
  { key: '30d', label: 'Últimos 30 dias' }
];

const GALLERY_PAGE_LIMIT = 30;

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

const GalleryTile = memo(function GalleryTile({
  message,
  onJumpToMessage
}: {
  message: LocalMessage;
  onJumpToMessage: (messageId: string) => void;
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
  const dateLabel = DATE_ONLY_FORMAT.format(message.sentAt);

  return (
    <button
      type="button"
      className={`sl-gallery-tile is-${effectiveStatus}`}
      onClick={() => onJumpToMessage(message.id)}
      aria-label={`Ir para ${media.kind === 'video' ? 'vídeo' : 'foto'} de ${dateLabel}`}
      title={`${media.name || (media.kind === 'video' ? 'Vídeo' : 'Foto')} · ${dateLabel}`}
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

      <span className="sl-gallery-date">{dateLabel}</span>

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
  const dateLabel = DATE_ONLY_FORMAT.format(message.sentAt);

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
    <div
      className="sl-shared-row is-clickable"
      onClick={() => onJumpToMessage(message.id)}
      role="button"
      tabIndex={0}
      onKeyDown={event => {
        if (event.key === 'Enter' || event.key === ' ') {
          event.preventDefault();
          onJumpToMessage(message.id);
        }
      }}
      aria-label={`Ir para áudio de ${message.senderName} em ${dateLabel}`}
    >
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
        onClick={event => {
          event.stopPropagation();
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
          {[durationLabel, sizeLabel, dateLabel].filter(Boolean).join(' · ')}
        </small>
      </div>

      <span className="sl-shared-row-jump" aria-hidden="true">
        <Icon name="arrowDown" />
      </span>
    </div>
  );
});

const SharedLinkRow = memo(function SharedLinkRow({
  url,
  hostname,
  message,
  onJumpToMessage
}: {
  url: string;
  hostname: string;
  message: LocalMessage;
  onJumpToMessage: (messageId: string) => void;
}) {
  const dateLabel = DATE_ONLY_FORMAT.format(message.sentAt);
  return (
    <div
      className="sl-shared-row is-clickable"
      onClick={() => onJumpToMessage(message.id)}
      role="button"
      tabIndex={0}
      onKeyDown={event => {
        if (event.key === 'Enter' || event.key === ' ') {
          event.preventDefault();
          onJumpToMessage(message.id);
        }
      }}
      aria-label={`Ir para link ${hostname} de ${dateLabel}`}
    >
      <a
        href={url}
        target="_blank"
        rel="noreferrer noopener"
        className="sl-shared-row-icon is-link"
        aria-label={`Abrir ${hostname}`}
        title={`Abrir ${hostname}`}
        onClick={event => event.stopPropagation()}
      >
        <Icon name="externalLink" />
      </a>
      <div className="sl-shared-row-copy">
        <span className="sl-shared-link-url">{url}</span>
        <small>{`${hostname} · ${message.senderName} · ${dateLabel}`}</small>
      </div>
      <span className="sl-shared-row-jump" aria-hidden="true">
        <Icon name="arrowDown" />
      </span>
    </div>
  );
});

export interface SharedMediaModalProps {
  open: boolean;
  conversationId: string;
  messages: LocalMessage[];
  onClose: () => void;
  onOpenLightbox: (item: MediaLightboxItem) => void;
  onRequestMedia: (message: LocalMessage) => void;
  onJumpToMessage: (messageId: string) => void;
}

export const SharedMediaModal = memo(function SharedMediaModal({
  open,
  conversationId,
  onClose,
  onRequestMedia,
  onJumpToMessage
}: SharedMediaModalProps) {
  const [tab, setTab] = useState<MediaAndLinksKind>('media');
  const [dateFilter, setDateFilter] = useState<DateFilterKey>('all');
  const [items, setItems] = useState<LocalMessage[]>([]);
  const [hasMore, setHasMore] = useState(false);
  const [nextCursor, setNextCursor] = useState<MessageCursor | null>(null);
  const [loading, setLoading] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);
  const [error, setError] = useState('');

  const dialogRef = useRef<HTMLDivElement>(null);
  const previousFocusRef = useRef<HTMLElement | null>(null);
  const queryGuardRef = useRef(createAsyncRequestGuard());

  const dateFrom = useMemo(() => {
    if (dateFilter === '7d') return Date.now() - 7 * 86_400_000;
    if (dateFilter === '30d') return Date.now() - 30 * 86_400_000;
    return undefined;
  }, [dateFilter, open]);

  const fetchPage = useCallback(async (
    kind: MediaAndLinksKind,
    filterDateFrom: number | undefined,
    cursor: MessageCursor | null,
    append: boolean
  ) => {
    if (!conversationId) return;
    const scope = `${conversationId}::${kind}::${filterDateFrom ?? 'all'}`;
    const { token } = queryGuardRef.current.begin(scope);
    if (append) setLoadingMore(true);
    else {
      setLoading(true);
      setError('');
    }
    try {
      const res = await listMediaAndLinks(conversationId, {
        kind,
        limit: GALLERY_PAGE_LIMIT,
        ...(filterDateFrom !== undefined ? { dateFrom: filterDateFrom } : {}),
        ...(cursor ? { beforeSentAt: cursor.sentAt, beforeId: cursor.id } : {})
      });
      if (!queryGuardRef.current.isCurrent(token, scope)) return;
      setItems(prev => {
        if (!append) return res.items;
        const seen = new Set(prev.map(m => m.id));
        return [...prev, ...res.items.filter(m => !seen.has(m.id))];
      });
      setHasMore(res.hasMore);
      setNextCursor(res.nextCursor);
      setError('');
    } catch {
      if (!queryGuardRef.current.isCurrent(token, scope)) return;
      if (!append) {
        setItems([]);
        setHasMore(false);
        setNextCursor(null);
      }
      setError('Não foi possível carregar mídias e links do histórico local.');
    } finally {
      if (queryGuardRef.current.isCurrent(token, scope)) {
        setLoading(false);
        setLoadingMore(false);
      }
    }
  }, [conversationId]);

  useEffect(() => {
    if (!open) {
      queryGuardRef.current.invalidate();
      return undefined;
    }
    void fetchPage(tab, dateFrom, null, false);
    return undefined;
  }, [open, tab, dateFrom, fetchPage]);

  useEffect(() => {
    if (!open) return undefined;
    previousFocusRef.current = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const frame = window.requestAnimationFrame(() => {
      dialogRef.current?.querySelector<HTMLElement>('.sl-info-modal-close')?.focus({ preventScroll: true });
    });

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        event.stopPropagation();
        onClose();
        return;
      }
      if (event.key !== 'Tab') return;
      const dialog = dialogRef.current;
      if (!dialog) return;
      const focusable = Array.from(dialog.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR));
      if (focusable.length === 0) return;
      const first = focusable[0]!;
      const last = focusable[focusable.length - 1]!;
      const active = document.activeElement;
      if (event.shiftKey && (active === first || active === dialog)) {
        event.preventDefault();
        last.focus({ preventScroll: true });
      } else if (!event.shiftKey && active === last) {
        event.preventDefault();
        first.focus({ preventScroll: true });
      }
    };
    window.addEventListener('keydown', handleKeyDown, true);
    return () => {
      window.cancelAnimationFrame(frame);
      window.removeEventListener('keydown', handleKeyDown, true);
      previousFocusRef.current?.focus({ preventScroll: true });
      previousFocusRef.current = null;
    };
  }, [open, onClose]);

  if (!open) return null;

  const handleJump = (messageId: string) => {
    onClose();
    onJumpToMessage(messageId);
  };

  const visualMediaItems = tab === 'media'
    ? items.filter(msg => msg.media?.kind === 'image' || msg.media?.kind === 'video')
    : [];
  const audioItems = tab === 'media'
    ? items.filter(msg => msg.media?.kind === 'audio')
    : [];

  const linkRows = (tab === 'links' || tab === 'all')
    ? items.flatMap(msg => {
        if (!msg.text) return [];
        return extractLinks(msg.text).map((url, idx) => ({
          key: `${msg.id}-${idx}`,
          url,
          hostname: getHostnameLabel(url),
          message: msg
        }));
      })
    : [];

  return (
    <div
      className="sl-info-modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label="Mídias e links compartilhados"
      onClick={event => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <div ref={dialogRef} className="sl-info-modal sl-shared-modal" tabIndex={-1}>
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

        <div className="sl-shared-tabs sl-glass-selection" role="tablist" aria-label="Tipo de conteúdo">
          <SelectionInk selection={tab} />
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'media'}
            className={tab === 'media' ? 'is-active' : ''}
            onClick={() => setTab('media')}
          >
            Mídias
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'links'}
            className={tab === 'links' ? 'is-active' : ''}
            onClick={() => setTab('links')}
          >
            Links
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'all'}
            className={tab === 'all' ? 'is-active' : ''}
            onClick={() => setTab('all')}
          >
            Tudo
          </button>
        </div>

        <div className="sl-shared-date-filters" role="group" aria-label="Filtro de período">
          {DATE_FILTER_OPTIONS.map(opt => (
            <button
              key={opt.key}
              type="button"
              className={`sl-shared-date-pill ${dateFilter === opt.key ? 'is-active' : ''}`}
              aria-pressed={dateFilter === opt.key}
              onClick={() => setDateFilter(opt.key)}
            >
              {opt.label}
            </button>
          ))}
        </div>

        <div className="sl-shared-body">
          {loading ? (
            <div className="sl-shared-empty" role="status" aria-live="polite">
              <p>Carregando do histórico local…</p>
            </div>
          ) : error ? (
            <div className="sl-shared-empty" role="alert">
              <p>{error}</p>
              <button
                type="button"
                className="sl-shared-load-more"
                onClick={() => void fetchPage(tab, dateFrom, null, false)}
              >
                Tentar novamente
              </button>
            </div>
          ) : items.length === 0 ? (
            <div className="sl-shared-empty">
              <Icon name={tab === 'links' ? 'link' : 'image'} />
              <p>
                {tab === 'links'
                  ? 'Nenhum link encontrado neste período'
                  : tab === 'media'
                    ? 'Nenhuma mídia encontrada neste período'
                    : 'Nenhuma mídia ou link encontrado neste período'}
              </p>
            </div>
          ) : tab === 'media' ? (
            <div className="sl-shared-sections">
              {visualMediaItems.length > 0 && (
                <div className="sl-gallery-grid">
                  {visualMediaItems.map(msg => (
                    <GalleryTile
                      key={msg.id}
                      message={msg}
                      onJumpToMessage={handleJump}
                    />
                  ))}
                </div>
              )}
              {audioItems.length > 0 && (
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
              )}
            </div>
          ) : tab === 'links' ? (
            <div className="sl-shared-list">
              {linkRows.map(item => (
                <SharedLinkRow
                  key={item.key}
                  url={item.url}
                  hostname={item.hostname}
                  message={item.message}
                  onJumpToMessage={handleJump}
                />
              ))}
            </div>
          ) : (
            <div className="sl-shared-list">
              {items.map(msg => {
                if (msg.media?.kind === 'audio') {
                  return (
                    <SharedAudioRow
                      key={msg.id}
                      message={msg}
                      onRequestMedia={onRequestMedia}
                      onJumpToMessage={handleJump}
                    />
                  );
                }
                if (msg.media?.kind === 'image' || msg.media?.kind === 'video') {
                  const dateLabel = DATE_ONLY_FORMAT.format(msg.sentAt);
                  const kindLabel = msg.media.kind === 'video' ? 'Vídeo' : 'Foto';
                  return (
                    <div
                      key={msg.id}
                      className="sl-shared-row is-clickable"
                      onClick={() => handleJump(msg.id)}
                      role="button"
                      tabIndex={0}
                      onKeyDown={event => {
                        if (event.key === 'Enter' || event.key === ' ') {
                          event.preventDefault();
                          handleJump(msg.id);
                        }
                      }}
                      aria-label={`Ir para ${kindLabel} de ${dateLabel}`}
                    >
                      <span className="sl-shared-row-icon is-ready" aria-hidden="true">
                        <Icon name={msg.media.kind === 'video' ? 'play' : 'image'} />
                      </span>
                      <div className="sl-shared-row-copy">
                        <strong>{msg.media.name || kindLabel}</strong>
                        <small>{`${kindLabel} · ${msg.senderName} · ${dateLabel}`}</small>
                      </div>
                      <span className="sl-shared-row-jump" aria-hidden="true">
                        <Icon name="arrowDown" />
                      </span>
                    </div>
                  );
                }
                const urls = msg.text ? extractLinks(msg.text) : [];
                const firstUrl = urls[0];
                if (firstUrl) {
                  return (
                    <SharedLinkRow
                      key={msg.id}
                      url={firstUrl}
                      hostname={getHostnameLabel(firstUrl)}
                      message={msg}
                      onJumpToMessage={handleJump}
                    />
                  );
                }
                return null;
              })}
            </div>
          )}

          {hasMore && nextCursor && !loading && (
            <div className="sl-shared-more-wrap">
              <button
                type="button"
                className="sl-shared-load-more"
                disabled={loadingMore}
                onClick={() => void fetchPage(tab, dateFrom, nextCursor, true)}
              >
                {loadingMore ? 'Carregando…' : 'Carregar mais'}
              </button>
            </div>
          )}
        </div>
      </div>
    </div>
  );
});
