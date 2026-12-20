import {
  lazy,
  memo,
  Suspense,
  useCallback,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  type ChangeEvent,
  type ClipboardEvent,
  type DragEvent,
  type FormEvent,
  type PointerEvent as ReactPointerEvent
} from 'react';
import { Avatar } from './Avatar';
import { FriendProfileModal, SharedMediaModal } from './ChatInfoModals';
import { Icon } from './Icons';
import { MediaLightbox, type MediaLightboxItem } from './MediaLightbox';
import {
  loadLocalMediaObjectUrl,
  type LocalMediaAttachment,
  type LocalMessage,
  type LocalMessageDelivery,
  type LocalReplyPreview
} from '../localMessageStore';
import {
  formatMediaDuration,
  formatMediaSize,
  MAX_AUDIO_BYTES,
  MAX_AUDIO_DURATION_MS,
  MAX_AUDIO_SIZE_ERROR,
  MAX_VIDEO_BYTES,
  MAX_VIDEO_SIZE_ERROR,
  pickSupportedAudioRecorderMime
} from '../mediaHelpers';

const EmojiPicker = lazy(() => import('./EmojiPicker'));

const TIME_FORMAT = new Intl.DateTimeFormat('pt-BR', { hour: '2-digit', minute: '2-digit' });
const DAY_LABEL_FORMAT = new Intl.DateTimeFormat('pt-BR', { day: 'numeric', month: 'short' });
const GROUP_WINDOW_MS = 5 * 60_000;
const QUICK_REACTIONS = ['👍', '❤️', '😂', '😮', '🔥'] as const;

function calendarDayKey(timestamp: number): string {
  const d = new Date(timestamp);
  return `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`;
}

function formatDateSeparator(timestamp: number): string {
  const now = new Date();
  const todayStart = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const yesterdayStart = todayStart - 86_400_000;
  if (timestamp >= todayStart) return 'Hoje';
  if (timestamp >= yesterdayStart) return 'Ontem';
  const date = new Date(timestamp);
  const label = DAY_LABEL_FORMAT.format(date).replace(/ de /gi, ' de ');
  return date.getFullYear() !== now.getFullYear() ? `${label} de ${date.getFullYear()}` : label;
}

function renderSafeText(text: string) {
  return text.split(/(https?:\/\/[^\s<>"']+)/gi).map((part, index) =>
    /^https?:\/\//i.test(part) ? (
      <a key={`${index}-${part.slice(0, 12)}`} href={part} target="_blank" rel="noreferrer noopener">
        {part}
      </a>
    ) : (
      part
    )
  );
}

function DeliveryTick({
  delivery,
  onRetry
}: {
  delivery: LocalMessageDelivery | null;
  onRetry: () => void;
}) {
  if (!delivery) return null;
  if (delivery === 'failed') {
    return (
      <button
        type="button"
        className="sl-dm-tick is-failed"
        onClick={onRetry}
        aria-label="Falha ao enviar. Tentar novamente"
        title="Falha · tentar novamente"
      >
        <svg viewBox="0 0 16 16" aria-hidden="true">
          <circle cx="8" cy="8" r="6.25" />
          <path d="M8 4.5v4.25M8 11.35h.01" />
        </svg>
      </button>
    );
  }
  const label = delivery === 'pending' ? 'Enviando' : delivery === 'delivered' ? 'Entregue' : 'Enviada';
  return (
    <span className={`sl-dm-tick is-${delivery}`} role="status" aria-label={label} title={label}>
      {delivery === 'pending' ? (
        <svg viewBox="0 0 16 16" aria-hidden="true">
          <circle cx="8" cy="8" r="5.75" />
          <path d="M8 4.8v3.55l2.35 1.4" />
        </svg>
      ) : (
        <svg viewBox="0 0 19 13" aria-hidden="true">
          {delivery === 'delivered' && <path d="m1.5 7 3 3L10.8 3.7" />}
          <path d={delivery === 'delivered' ? 'm6.3 7 3 3 7.2-7.2' : 'm2.2 7 3 3 7.2-7.2'} />
        </svg>
      )}
    </span>
  );
}

function MediaProgressRing({ progress }: { progress: number }) {
  const clamped = Math.max(0, Math.min(1, progress));
  const radius = 17;
  const circumference = 2 * Math.PI * radius;
  const offset = circumference * (1 - clamped);
  return (
    <div className="sl-dm-media-progress" aria-label={`${Math.round(clamped * 100)}%`}>
      <svg viewBox="0 0 42 42" aria-hidden="true">
        <circle className="track" cx="21" cy="21" r={radius} />
        <circle
          className="fill"
          cx="21"
          cy="21"
          r={radius}
          strokeDasharray={circumference}
          strokeDashoffset={offset}
        />
      </svg>
      <span>{Math.round(clamped * 100)}%</span>
    </div>
  );
}

const AUDIO_WAVEFORM_BARS = 24;
const AUDIO_PLAYBACK_RATES = [1, 1.5, 2] as const;
const INITIAL_RECORD_LEVELS = [0.22, 0.22, 0.22, 0.22, 0.22];

let activeAudioPauseFn: (() => void) | null = null;

function generateWaveformBars(seed: string, count = AUDIO_WAVEFORM_BARS): number[] {
  let h = 2166136261 >>> 0;
  for (let i = 0; i < seed.length; i += 1) {
    h ^= seed.charCodeAt(i);
    h = Math.imul(h, 16777619) >>> 0;
  }
  const bars: number[] = [];
  for (let i = 0; i < count; i += 1) {
    h = Math.imul(h ^ (h >>> 15), 2246822507) >>> 0;
    h = Math.imul(h ^ (h >>> 13), 3266489909) >>> 0;
    const rand = ((h >>> 0) % 1000) / 1000;
    const envelope = Math.sin(((i + 0.5) / count) * Math.PI);
    const val = 0.22 + (0.28 + 0.5 * rand) * (0.55 + 0.45 * envelope);
    bars.push(Math.max(0.2, Math.min(1, Number(val.toFixed(3)))));
  }
  return bars;
}

const AudioBubbleContent = memo(function AudioBubbleContent({
  message,
  media,
  own,
  progress,
  mediaOnly,
  onRequestMedia,
  onRetry
}: {
  message: LocalMessage;
  media: LocalMediaAttachment;
  own: boolean;
  progress?: number;
  mediaOnly: boolean;
  onRequestMedia: (message: LocalMessage) => void;
  onRetry: () => void;
}) {
  const [objectUrl, setObjectUrl] = useState<string | null>(null);
  const [failedLocal, setFailedLocal] = useState(false);
  const [isPlaying, setIsPlaying] = useState(false);
  const [currentTimeSec, setCurrentTimeSec] = useState(0);
  const [durationSec, setDurationSec] = useState(() =>
    media.durationMs && media.durationMs > 0 ? media.durationMs / 1000 : 0
  );
  const [rateIndex, setRateIndex] = useState(0);

  const audioRef = useRef<HTMLAudioElement>(null);
  const waveformRef = useRef<HTMLDivElement>(null);
  const scrubbingRef = useRef(false);
  const pauseSelfRef = useRef<() => void>(() => undefined);

  const bars = useMemo(() => generateWaveformBars(message.id, AUDIO_WAVEFORM_BARS), [message.id]);
  const playbackRate = AUDIO_PLAYBACK_RATES[rateIndex]!;

  useEffect(() => {
    if (media.durationMs && media.durationMs > 0) {
      setDurationSec(prev => (prev > 0 ? prev : media.durationMs! / 1000));
    }
  }, [media.durationMs]);

  useEffect(() => {
    let active = true;
    setFailedLocal(false);
    setIsPlaying(false);
    setCurrentTimeSec(0);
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

  pauseSelfRef.current = () => {
    const el = audioRef.current;
    if (el && !el.paused) {
      el.pause();
    }
    setIsPlaying(false);
  };

  useEffect(() => {
    return () => {
      if (activeAudioPauseFn === pauseSelfRef.current) {
        activeAudioPauseFn = null;
      }
    };
  }, []);

  useEffect(() => {
    if (audioRef.current) {
      audioRef.current.playbackRate = playbackRate;
    }
  }, [playbackRate, objectUrl]);

  const effectiveStatus = media.status === 'ready' && failedLocal ? 'missing' : media.status;
  const fallbackDurationMs = media.durationMs && media.durationMs > 0 ? media.durationMs : 0;
  const totalDurationMs = durationSec > 0 ? durationSec * 1000 : fallbackDurationMs;
  const sizeLabel = media.size && media.size > 0 ? formatMediaSize(media.size) : '';
  const durationLabel = totalDurationMs > 0 ? formatMediaDuration(totalDurationMs) : '0:00';
  const missingSubtitle = ['Áudio', totalDurationMs > 0 ? durationLabel : '', sizeLabel].filter(Boolean).join(' · ');
  const ratio = durationSec > 0 ? Math.max(0, Math.min(1, currentTimeSec / durationSec)) : 0;

  const togglePlay = () => {
    const el = audioRef.current;
    if (!el || !objectUrl) return;
    if (el.paused) {
      if (activeAudioPauseFn && activeAudioPauseFn !== pauseSelfRef.current) {
        activeAudioPauseFn();
      }
      activeAudioPauseFn = pauseSelfRef.current;
      el.playbackRate = playbackRate;
      void el.play().catch(() => {
        setIsPlaying(false);
      });
    } else {
      el.pause();
      if (activeAudioPauseFn === pauseSelfRef.current) {
        activeAudioPauseFn = null;
      }
    }
  };

  const seekAtClientX = (clientX: number) => {
    const el = audioRef.current;
    const wave = waveformRef.current;
    if (!el || !wave || effectiveStatus !== 'ready' || !objectUrl) return;
    const rect = wave.getBoundingClientRect();
    if (rect.width <= 0) return;
    const fraction = Math.max(0, Math.min(1, (clientX - rect.left) / rect.width));
    const effectiveDur = Number.isFinite(el.duration) && el.duration > 0 ? el.duration : durationSec;
    if (effectiveDur > 0) {
      const nextTime = fraction * effectiveDur;
      try {
        el.currentTime = nextTime;
      } catch {
        // Ignora erro de seek antes dos metadados.
      }
      setCurrentTimeSec(nextTime);
    }
  };

  const handleWavePointerDown = (event: ReactPointerEvent<HTMLDivElement>) => {
    if (effectiveStatus !== 'ready' || !objectUrl) return;
    event.stopPropagation();
    scrubbingRef.current = true;
    try {
      event.currentTarget.setPointerCapture(event.pointerId);
    } catch {
      // Fallback sem pointer capture.
    }
    seekAtClientX(event.clientX);
  };

  const handleWavePointerMove = (event: ReactPointerEvent<HTMLDivElement>) => {
    if (!scrubbingRef.current) return;
    seekAtClientX(event.clientX);
  };

  const handleWavePointerUp = (event: ReactPointerEvent<HTMLDivElement>) => {
    if (!scrubbingRef.current) return;
    scrubbingRef.current = false;
    try {
      event.currentTarget.releasePointerCapture(event.pointerId);
    } catch {
      // Ignora.
    }
  };

  const handleCycleSpeed = (event: React.MouseEvent<HTMLButtonElement>) => {
    event.stopPropagation();
    setRateIndex(curr => (curr + 1) % AUDIO_PLAYBACK_RATES.length);
  };

  const timeLabel = isPlaying || currentTimeSec > 0.05
    ? `${formatMediaDuration(currentTimeSec * 1000)} / ${durationLabel}`
    : durationLabel;

  return (
    <div
      className={`sl-dm-audio-card is-${effectiveStatus}`}
      onClick={effectiveStatus === 'missing' ? () => onRequestMedia(message) : undefined}
    >
      {effectiveStatus === 'ready' && objectUrl && (
        <audio
          ref={audioRef}
          src={objectUrl}
          preload="metadata"
          onLoadedMetadata={event => {
            const d = event.currentTarget.duration;
            if (Number.isFinite(d) && d > 0) setDurationSec(d);
          }}
          onTimeUpdate={event => {
            if (!scrubbingRef.current) {
              setCurrentTimeSec(event.currentTarget.currentTime || 0);
            }
            const d = event.currentTarget.duration;
            if (Number.isFinite(d) && d > 0 && Math.abs(d - durationSec) > 0.25) {
              setDurationSec(d);
            }
          }}
          onPlay={() => setIsPlaying(true)}
          onPause={() => {
            setIsPlaying(false);
            if (activeAudioPauseFn === pauseSelfRef.current) activeAudioPauseFn = null;
          }}
          onEnded={() => {
            setIsPlaying(false);
            setCurrentTimeSec(0);
            if (activeAudioPauseFn === pauseSelfRef.current) activeAudioPauseFn = null;
          }}
        />
      )}

      <div className="sl-dm-audio-main">
        {effectiveStatus === 'missing' ? (
          <button
            type="button"
            className="sl-dm-audio-btn is-download"
            onClick={event => {
              event.stopPropagation();
              onRequestMedia(message);
            }}
            aria-label={`Baixar ${missingSubtitle}`}
            title="Baixar áudio"
          >
            <Icon name="download" />
          </button>
        ) : effectiveStatus === 'transferring' ? (
          <div className="sl-dm-audio-progress-wrap">
            <MediaProgressRing progress={progress ?? 0} />
          </div>
        ) : (
          <button
            type="button"
            className="sl-dm-audio-btn is-play"
            onClick={togglePlay}
            aria-label={isPlaying ? 'Pausar áudio' : 'Reproduzir áudio'}
            title={isPlaying ? 'Pausar' : 'Reproduzir'}
          >
            <Icon name={isPlaying ? 'pause' : 'play'} />
          </button>
        )}

        <div className="sl-dm-audio-body">
          <div
            ref={waveformRef}
            className={`sl-dm-audio-wave ${effectiveStatus === 'ready' ? 'is-interactive' : ''}`}
            role={effectiveStatus === 'ready' ? 'slider' : undefined}
            aria-label={effectiveStatus === 'ready' ? 'Progresso do áudio' : undefined}
            aria-valuemin={effectiveStatus === 'ready' ? 0 : undefined}
            aria-valuemax={effectiveStatus === 'ready' ? Math.round(totalDurationMs / 1000) : undefined}
            aria-valuenow={effectiveStatus === 'ready' ? Math.round(currentTimeSec) : undefined}
            onPointerDown={handleWavePointerDown}
            onPointerMove={handleWavePointerMove}
            onPointerUp={handleWavePointerUp}
            onPointerCancel={handleWavePointerUp}
          >
            {bars.map((height, idx) => {
              const barPos = (idx + 0.5) / bars.length;
              const played = effectiveStatus === 'ready' && ratio > 0 && barPos <= ratio;
              return (
                <span
                  key={idx}
                  className={played ? 'is-played' : undefined}
                  style={{ height: `${Math.round(height * 100)}%` }}
                />
              );
            })}
          </div>

          <div className="sl-dm-audio-sub">
            {effectiveStatus === 'missing' ? (
              <span className="sl-dm-audio-time">{missingSubtitle}</span>
            ) : effectiveStatus === 'transferring' ? (
              <span className="sl-dm-audio-time">
                {`Baixando · ${Math.round(Math.max(0, Math.min(1, progress ?? 0)) * 100)}%`}
              </span>
            ) : (
              <>
                <span className="sl-dm-audio-time">{timeLabel}</span>
                <button
                  type="button"
                  className="sl-dm-audio-speed"
                  onClick={handleCycleSpeed}
                  aria-label={`Velocidade ${playbackRate}x`}
                  title="Alterar velocidade"
                >
                  {`${playbackRate}x`}
                </button>
              </>
            )}

            {mediaOnly && (
              <span className="sl-dm-audio-meta">
                <time dateTime={new Date(message.sentAt).toISOString()}>
                  {TIME_FORMAT.format(message.sentAt)}
                </time>
                {own && <DeliveryTick delivery={message.delivery} onRetry={onRetry} />}
              </span>
            )}
          </div>
        </div>
      </div>
    </div>
  );
});

const MediaBubbleContent = memo(function MediaBubbleContent({
  message,
  media,
  own,
  progress,
  mediaOnly,
  onOpenLightbox,
  onRequestMedia,
  onRetry
}: {
  message: LocalMessage;
  media: LocalMediaAttachment;
  own: boolean;
  progress?: number;
  mediaOnly: boolean;
  onOpenLightbox: (item: MediaLightboxItem) => void;
  onRequestMedia: (message: LocalMessage) => void;
  onRetry: () => void;
}) {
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
  const aspectStyle =
    media.width && media.height
      ? { aspectRatio: `${Math.max(1, media.width)} / ${Math.max(1, media.height)}` }
      : undefined;
  const previewSrc = objectUrl || media.thumbBase64 || null;
  const sizeLabel = media.size && media.size > 0 ? formatMediaSize(media.size) : '';
  const downloadLabel = sizeLabel ? `Baixar · ${sizeLabel}` : 'Baixar';
  const canOpenReady = effectiveStatus === 'ready' && Boolean(objectUrl);
  const canRequestDownload = effectiveStatus === 'missing';
  const isCardInteractive = canOpenReady || canRequestDownload;

  const handleOpen = () => {
    if (!canOpenReady || !objectUrl || media.kind === 'audio') return;
    onOpenLightbox({
      url: objectUrl,
      kind: media.kind,
      name: media.name || (media.kind === 'video' ? 'video.mp4' : 'foto.jpg'),
      senderName: message.senderName,
      sentAt: message.sentAt
    });
  };

  const handleCardClick = () => {
    if (canOpenReady) handleOpen();
    else if (canRequestDownload) onRequestMedia(message);
  };

  const imgStateClass =
    effectiveStatus === 'ready' && objectUrl
      ? 'is-loaded'
      : effectiveStatus === 'missing' || effectiveStatus === 'transferring'
        ? 'is-blurred'
        : 'is-thumb';

  return (
    <div
      className={`sl-dm-media-card ${media.kind === 'video' ? 'is-video' : 'is-image'} ${isCardInteractive ? 'is-clickable' : ''} ${effectiveStatus === 'missing' ? 'is-missing' : effectiveStatus === 'transferring' ? 'is-transferring' : 'is-ready'}`}
      style={aspectStyle}
      onClick={isCardInteractive ? handleCardClick : undefined}
      role={isCardInteractive ? 'button' : undefined}
      tabIndex={isCardInteractive ? 0 : undefined}
      aria-label={
        canRequestDownload
          ? `${downloadLabel} ${media.kind === 'video' ? 'vídeo' : 'foto'}`
          : media.kind === 'video'
            ? 'Abrir vídeo'
            : 'Abrir foto'
      }
      onKeyDown={event => {
        if (isCardInteractive && (event.key === 'Enter' || event.key === ' ')) {
          event.preventDefault();
          handleCardClick();
        }
      }}
    >
      {media.kind === 'image' ? (
        previewSrc ? (
          <img
            src={previewSrc}
            alt={media.name || 'Foto'}
            className={imgStateClass}
            loading="lazy"
            draggable={false}
          />
        ) : (
          <div className="sl-dm-media-placeholder">
            <Icon name="image" />
          </div>
        )
      ) : objectUrl ? (
        media.thumbBase64 ? (
          <img
            src={media.thumbBase64}
            alt={media.name || 'Vídeo'}
            className="is-loaded"
            loading="lazy"
            draggable={false}
          />
        ) : (
          <video
            src={objectUrl}
            preload="metadata"
            muted
            playsInline
            className="sl-dm-video-poster"
          />
        )
      ) : media.thumbBase64 ? (
        <img src={media.thumbBase64} alt={media.name || 'Vídeo'} className={imgStateClass} draggable={false} />
      ) : (
        <div className="sl-dm-media-placeholder">
          <Icon name="play" />
        </div>
      )}

      {media.kind === 'video' && media.durationMs ? (
        <span className="sl-dm-media-duration">{formatMediaDuration(media.durationMs)}</span>
      ) : null}

      {media.kind === 'video' && effectiveStatus === 'ready' && objectUrl && (
        <span className="sl-dm-video-play" aria-hidden="true">
          <Icon name="play" />
        </span>
      )}

      {effectiveStatus === 'transferring' && (
        <div className="sl-dm-media-scrim">
          <MediaProgressRing progress={progress ?? 0} />
        </div>
      )}

      {effectiveStatus === 'missing' && (
        <div className="sl-dm-media-scrim">
          <button
            type="button"
            className="sl-dm-media-download-pill"
            onClick={event => {
              event.stopPropagation();
              onRequestMedia(message);
            }}
          >
            <Icon name="download" />
            <span>{downloadLabel}</span>
          </button>
        </div>
      )}

      {mediaOnly && (
        <span className="sl-dm-media-overlay">
          <time dateTime={new Date(message.sentAt).toISOString()}>
            {TIME_FORMAT.format(message.sentAt)}
          </time>
          {own && <DeliveryTick delivery={message.delivery} onRetry={onRetry} />}
        </span>
      )}
    </div>
  );
});

export interface SendDmOptions {
  replyTo?: LocalReplyPreview;
  mediaFile?: File;
}

export interface DirectChatPaneProps {
  conversationId: string;
  peerUserId: string;
  peerName: string;
  peerHandle: string;
  peerAvatar: string;
  peerOnline: boolean;
  peerActivity?: 'typing' | 'recording' | null;
  selfUserId: string;
  messages: LocalMessage[];
  transferProgress?: Record<string, number>;
  externalNotice?: { id: number; text: string } | null;
  inRoom: boolean;
  phone: boolean;
  isMuted?: boolean;
  onBack: () => void;
  onCallPeer: (peerUserId: string) => void;
  onSendMessage: (peerUserId: string, text: string, options?: SendDmOptions) => Promise<boolean>;
  onSendAudio: (peerUserId: string, blob: Blob, durationMs: number, replyTo?: LocalReplyPreview) => Promise<boolean>;
  onRetryMessage: (message: LocalMessage) => void;
  onClearHistory: (conversationId: string) => Promise<void>;
  onClearConversationMedia?: (conversationId: string) => Promise<void>;
  onToggleMute?: () => void;
  onToggleReaction: (message: LocalMessage, emoji: string) => void;
  onDeleteMessage: (message: LocalMessage) => void;
  onRequestMedia: (message: LocalMessage) => void;
  onActivityChange?: (peerUserId: string, activity: 'typing' | 'recording' | null) => void;
}

type PendingMediaDraft = {
  file: File;
  previewUrl: string;
  kind: 'image' | 'video' | 'audio';
  name: string;
  sizeLabel: string;
};

export const DirectChatPane = memo(function DirectChatPane({
  conversationId,
  peerUserId,
  peerName,
  peerHandle,
  peerAvatar,
  peerOnline,
  peerActivity = null,
  selfUserId,
  messages,
  transferProgress,
  externalNotice,
  inRoom,
  phone,
  isMuted = false,
  onBack,
  onCallPeer,
  onSendMessage,
  onSendAudio,
  onRetryMessage,
  onClearHistory,
  onClearConversationMedia,
  onToggleMute,
  onToggleReaction,
  onDeleteMessage,
  onRequestMedia,
  onActivityChange
}: DirectChatPaneProps) {
  const [draft, setDraft] = useState('');
  const [sending, setSending] = useState(false);
  const [emojiOpen, setEmojiOpen] = useState(false);
  const [menuOpen, setMenuOpen] = useState(false);
  const [confirmClear, setConfirmClear] = useState(false);
  const [confirmClearMedia, setConfirmClearMedia] = useState(false);
  const [profileModalOpen, setProfileModalOpen] = useState(false);
  const [sharedMediaOpen, setSharedMediaOpen] = useState(false);
  const [searchOpen, setSearchOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [searchIndex, setSearchIndex] = useState(0);
  const [jumpHighlightId, setJumpHighlightId] = useState<string | null>(null);
  const [replyTarget, setReplyTarget] = useState<LocalReplyPreview | null>(null);
  const [pendingMedia, setPendingMedia] = useState<PendingMediaDraft | null>(null);
  const [mediaNotice, setMediaNotice] = useState('');
  const [dragActive, setDragActive] = useState(false);
  const [showScrollBottom, setShowScrollBottom] = useState(false);
  const [lightboxItem, setLightboxItem] = useState<MediaLightboxItem | null>(null);
  const [copiedMsgId, setCopiedMsgId] = useState<string | null>(null);
  const [isRecording, setIsRecording] = useState(false);
  const [recordElapsedMs, setRecordElapsedMs] = useState(0);
  const [recordLevels, setRecordLevels] = useState<number[]>(INITIAL_RECORD_LEVELS);

  const threadRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLTextAreaElement>(null);
  const searchInputRef = useRef<HTMLInputElement>(null);
  const menuAnchorRef = useRef<HTMLDivElement>(null);
  const jumpHighlightTimerRef = useRef<number | null>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const emojiAnchorRef = useRef<HTMLDivElement>(null);
  const emojiPanelRef = useRef<HTMLElement>(null);
  const stickToBottomRef = useRef(true);
  const dragCounterRef = useRef(0);
  const pendingMediaRef = useRef<PendingMediaDraft | null>(null);
  const lastActivitySentRef = useRef<{ value: 'typing' | 'recording' | null; at: number }>({ value: null, at: 0 });
  const typingIdleTimerRef = useRef<number | null>(null);
  const recordActivityTimerRef = useRef<number | null>(null);
  const mediaRecorderRef = useRef<MediaRecorder | null>(null);
  const mediaStreamRef = useRef<MediaStream | null>(null);
  const audioCtxRef = useRef<AudioContext | null>(null);
  const analyserRef = useRef<AnalyserNode | null>(null);
  const recordRafRef = useRef<number | null>(null);
  const recordTimerRef = useRef<number | null>(null);
  const recordStartedAtRef = useRef(0);
  const recordChunksRef = useRef<BlobPart[]>([]);
  const recordCancelRef = useRef(false);
  const recordMimeRef = useRef('audio/webm');
  const recordReplyRef = useRef<LocalReplyPreview | undefined>(undefined);
  const recordPeerRef = useRef(peerUserId);
  const isRecordingRef = useRef(false);

  const cleanupRecordingResources = useCallback(() => {
    if (recordRafRef.current !== null) {
      window.cancelAnimationFrame(recordRafRef.current);
      recordRafRef.current = null;
    }
    if (recordTimerRef.current !== null) {
      window.clearInterval(recordTimerRef.current);
      recordTimerRef.current = null;
    }
    if (recordActivityTimerRef.current !== null) {
      window.clearInterval(recordActivityTimerRef.current);
      recordActivityTimerRef.current = null;
    }
    analyserRef.current = null;
    if (audioCtxRef.current) {
      void audioCtxRef.current.close().catch(() => undefined);
      audioCtxRef.current = null;
    }
    if (mediaStreamRef.current) {
      for (const track of mediaStreamRef.current.getTracks()) {
        track.stop();
      }
      mediaStreamRef.current = null;
    }
  }, []);

  const emitActivity = useCallback((activity: 'typing' | 'recording' | null, targetPeer = peerUserId) => {
    if (!onActivityChange) return;
    const now = Date.now();
    if (activity === 'typing') {
      if (lastActivitySentRef.current.value === 'typing' && now - lastActivitySentRef.current.at < 1800) return;
      lastActivitySentRef.current = { value: 'typing', at: now };
      onActivityChange(targetPeer, 'typing');
      if (typingIdleTimerRef.current !== null) window.clearTimeout(typingIdleTimerRef.current);
      typingIdleTimerRef.current = window.setTimeout(() => {
        typingIdleTimerRef.current = null;
        if (lastActivitySentRef.current.value === 'typing') {
          lastActivitySentRef.current = { value: null, at: Date.now() };
          onActivityChange(targetPeer, null);
        }
      }, 2600);
    } else if (activity === 'recording') {
      if (typingIdleTimerRef.current !== null) {
        window.clearTimeout(typingIdleTimerRef.current);
        typingIdleTimerRef.current = null;
      }
      if (lastActivitySentRef.current.value === 'recording' && now - lastActivitySentRef.current.at < 1800) return;
      lastActivitySentRef.current = { value: 'recording', at: now };
      onActivityChange(targetPeer, 'recording');
    } else {
      if (typingIdleTimerRef.current !== null) {
        window.clearTimeout(typingIdleTimerRef.current);
        typingIdleTimerRef.current = null;
      }
      if (lastActivitySentRef.current.value === null) return;
      lastActivitySentRef.current = { value: null, at: now };
      onActivityChange(targetPeer, null);
    }
  }, [onActivityChange, peerUserId]);

  const cancelRecording = useCallback(() => {
    recordCancelRef.current = true;
    const wasRecording = isRecordingRef.current;
    const targetPeer = recordPeerRef.current;
    const recorder = mediaRecorderRef.current;
    mediaRecorderRef.current = null;
    if (recorder && recorder.state !== 'inactive') {
      try {
        recorder.stop();
      } catch {
        // Ignora erro ao parar gravador já inativo.
      }
    }
    recordChunksRef.current = [];
    recordReplyRef.current = undefined;
    cleanupRecordingResources();
    isRecordingRef.current = false;
    setIsRecording(false);
    setRecordElapsedMs(0);
    setRecordLevels(INITIAL_RECORD_LEVELS);
    if (wasRecording) {
      emitActivity(null, targetPeer);
    }
  }, [cleanupRecordingResources, emitActivity]);

  const finishRecording = useCallback(() => {
    const recorder = mediaRecorderRef.current;
    if (!recorder || recorder.state === 'inactive') {
      cancelRecording();
      return;
    }
    recordCancelRef.current = false;
    try {
      recorder.stop();
    } catch {
      cancelRecording();
    }
  }, [cancelRecording]);

  const startRecording = useCallback(async () => {
    if (isRecordingRef.current || sending) return;
    if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === 'undefined') {
      setMediaNotice('Gravação de áudio indisponível neste dispositivo.');
      return;
    }
    if (activeAudioPauseFn) {
      activeAudioPauseFn();
    }
    setEmojiOpen(false);
    setMediaNotice('');
    emitActivity(null);

    let stream: MediaStream;
    try {
      stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    } catch {
      setMediaNotice('Permita o acesso ao microfone para gravar áudio.');
      return;
    }

    const { recorderMime, normalizedMime } = pickSupportedAudioRecorderMime();
    let recorder: MediaRecorder;
    try {
      recorder = recorderMime
        ? new MediaRecorder(stream, { mimeType: recorderMime })
        : new MediaRecorder(stream);
    } catch {
      try {
        recorder = new MediaRecorder(stream);
      } catch {
        for (const track of stream.getTracks()) track.stop();
        setMediaNotice('Não foi possível iniciar o gravador de áudio.');
        return;
      }
    }

    mediaStreamRef.current = stream;
    mediaRecorderRef.current = recorder;
    recordChunksRef.current = [];
    recordCancelRef.current = false;
    recordMimeRef.current = normalizedMime;
    recordReplyRef.current = replyTarget ?? undefined;
    recordPeerRef.current = peerUserId;
    recordStartedAtRef.current = Date.now();
    isRecordingRef.current = true;
    setIsRecording(true);
    setRecordElapsedMs(0);

    try {
      const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
      if (AudioCtx) {
        const ctx = new AudioCtx();
        const source = ctx.createMediaStreamSource(stream);
        const analyser = ctx.createAnalyser();
        analyser.fftSize = 64;
        analyser.smoothingTimeConstant = 0.72;
        source.connect(analyser);
        audioCtxRef.current = ctx;
        analyserRef.current = analyser;

        const bins = new Uint8Array(analyser.frequencyBinCount);
        const sample = () => {
          if (!analyserRef.current || !isRecordingRef.current) return;
          analyserRef.current.getByteFrequencyData(bins);
          const nextLevels = [0, 1, 2, 3, 4].map(slot => {
            const start = slot * 2 + 1;
            const avg = ((bins[start] ?? 0) + (bins[start + 1] ?? 0)) / 510;
            return Math.max(0.18, Math.min(1, avg * 1.45 + 0.16));
          });
          setRecordLevels(nextLevels);
          recordRafRef.current = window.requestAnimationFrame(sample);
        };
        recordRafRef.current = window.requestAnimationFrame(sample);
      }
    } catch {
      // Visualizador opcional; gravação continua mesmo sem AudioContext.
    }

    recordTimerRef.current = window.setInterval(() => {
      const elapsed = Date.now() - recordStartedAtRef.current;
      setRecordElapsedMs(elapsed);
      if (elapsed >= MAX_AUDIO_DURATION_MS) {
        finishRecording();
      }
    }, 200);

    emitActivity('recording', peerUserId);
    recordActivityTimerRef.current = window.setInterval(() => {
      if (isRecordingRef.current) {
        emitActivity('recording', recordPeerRef.current);
      }
    }, 2000);

    recorder.ondataavailable = event => {
      if (event.data && event.data.size > 0) {
        recordChunksRef.current.push(event.data);
      }
    };

    recorder.onstop = () => {
      const cancelled = recordCancelRef.current;
      const chunks = recordChunksRef.current;
      const elapsed = Math.max(0, Date.now() - recordStartedAtRef.current);
      const mime = recordMimeRef.current || 'audio/webm';
      const targetPeer = recordPeerRef.current;
      const replySnapshot = recordReplyRef.current;

      mediaRecorderRef.current = null;
      recordChunksRef.current = [];
      recordReplyRef.current = undefined;
      cleanupRecordingResources();
      isRecordingRef.current = false;
      setIsRecording(false);
      setRecordElapsedMs(0);
      setRecordLevels(INITIAL_RECORD_LEVELS);
      emitActivity(null, targetPeer);

      if (cancelled || chunks.length === 0) return;
      const blob = new Blob(chunks, { type: mime });
      if (blob.size === 0) return;
      if (blob.size > MAX_AUDIO_BYTES) {
        setMediaNotice(MAX_AUDIO_SIZE_ERROR);
        return;
      }

      setReplyTarget(null);
      stickToBottomRef.current = true;
      setSending(true);
      void onSendAudio(targetPeer, blob, Math.min(MAX_AUDIO_DURATION_MS, Math.max(300, elapsed)), replySnapshot)
        .catch(err => {
          setMediaNotice(err instanceof Error ? err.message : 'Não foi possível enviar o áudio.');
        })
        .finally(() => {
          setSending(false);
        });
    };

    try {
      recorder.start(250);
    } catch {
      cancelRecording();
      setMediaNotice('Não foi possível iniciar a gravação.');
    }
  }, [cancelRecording, cleanupRecordingResources, emitActivity, finishRecording, onSendAudio, peerUserId, replyTarget, sending]);

  useEffect(() => {
    pendingMediaRef.current = pendingMedia;
  }, [pendingMedia]);

  useEffect(() => {
    return () => {
      cancelRecording();
      if (pendingMediaRef.current) {
        URL.revokeObjectURL(pendingMediaRef.current.previewUrl);
      }
      if (typingIdleTimerRef.current !== null) {
        window.clearTimeout(typingIdleTimerRef.current);
      }
    };
  }, [cancelRecording]);

  useEffect(() => {
    cancelRecording();
    setMenuOpen(false);
    setConfirmClear(false);
    setConfirmClearMedia(false);
    setProfileModalOpen(false);
    setSharedMediaOpen(false);
    setSearchOpen(false);
    setSearchQuery('');
    setSearchIndex(0);
    setJumpHighlightId(null);
    setEmojiOpen(false);
    setReplyTarget(null);
    setMediaNotice('');
    setDragActive(false);
    setShowScrollBottom(false);
    setPendingMedia(prev => {
      if (prev) URL.revokeObjectURL(prev.previewUrl);
      return null;
    });
    stickToBottomRef.current = true;
    dragCounterRef.current = 0;
    lastActivitySentRef.current = { value: null, at: 0 };
    if (typingIdleTimerRef.current !== null) {
      window.clearTimeout(typingIdleTimerRef.current);
      typingIdleTimerRef.current = null;
    }
  }, [conversationId, cancelRecording]);

  useEffect(() => {
    return () => {
      if (jumpHighlightTimerRef.current !== null) {
        window.clearTimeout(jumpHighlightTimerRef.current);
      }
    };
  }, []);

  useEffect(() => {
    if (!menuOpen) {
      setConfirmClear(false);
      setConfirmClearMedia(false);
      return undefined;
    }
    const onPointerDown = (event: PointerEvent) => {
      if (!menuAnchorRef.current?.contains(event.target as Node)) {
        setMenuOpen(false);
      }
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        setMenuOpen(false);
      }
    };
    document.addEventListener('pointerdown', onPointerDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('pointerdown', onPointerDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [menuOpen]);

  useEffect(() => {
    if (!searchOpen) return undefined;
    const frame = window.requestAnimationFrame(() => searchInputRef.current?.focus());
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !profileModalOpen && !sharedMediaOpen && !lightboxItem) {
        event.preventDefault();
        setSearchOpen(false);
        setSearchQuery('');
        setSearchIndex(0);
      }
    };
    document.addEventListener('keydown', onKeyDown);
    return () => {
      window.cancelAnimationFrame(frame);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [lightboxItem, profileModalOpen, searchOpen, sharedMediaOpen]);

  useEffect(() => {
    if (!mediaNotice) return undefined;
    const timer = window.setTimeout(() => setMediaNotice(''), 3600);
    return () => window.clearTimeout(timer);
  }, [mediaNotice]);

  useEffect(() => {
    if (!externalNotice?.text) return;
    setMediaNotice(externalNotice.text);
  }, [externalNotice]);

  useLayoutEffect(() => {
    const el = threadRef.current;
    if (!el || !stickToBottomRef.current) return;
    el.scrollTop = el.scrollHeight;
  }, [messages.length, conversationId]);

  useEffect(() => {
    if (!emojiOpen) return undefined;
    const dismiss = (event: PointerEvent) => {
      const target = event.target as Node;
      if (!emojiAnchorRef.current?.contains(target) && !emojiPanelRef.current?.contains(target)) {
        setEmojiOpen(false);
      }
    };
    document.addEventListener('pointerdown', dismiss);
    return () => document.removeEventListener('pointerdown', dismiss);
  }, [emojiOpen]);

  const resizeTextarea = useCallback((el: HTMLTextAreaElement | null) => {
    if (!el) return;
    el.style.height = '0px';
    const next = Math.min(120, Math.max(22, el.scrollHeight));
    el.style.height = `${next}px`;
    el.style.overflowY = el.scrollHeight > 120 ? 'auto' : 'hidden';
  }, []);

  const stageMediaFile = useCallback((file: File | null | undefined) => {
    if (!file) return;
    const isImage = file.type.startsWith('image/');
    const isVideo = file.type.startsWith('video/');
    const isAudio = file.type.startsWith('audio/');
    if (!isImage && !isVideo && !isAudio) {
      setMediaNotice('Selecione uma foto, vídeo ou áudio.');
      return;
    }
    if (isVideo && file.size > MAX_VIDEO_BYTES) {
      setMediaNotice(MAX_VIDEO_SIZE_ERROR);
      return;
    }
    if (isAudio && file.size > MAX_AUDIO_BYTES) {
      setMediaNotice(MAX_AUDIO_SIZE_ERROR);
      return;
    }
    const kind: 'image' | 'video' | 'audio' = isVideo ? 'video' : isAudio ? 'audio' : 'image';
    const previewUrl = URL.createObjectURL(file);
    setPendingMedia(prev => {
      if (prev) URL.revokeObjectURL(prev.previewUrl);
      return {
        file,
        previewUrl,
        kind,
        name: file.name || (isVideo ? 'video.mp4' : isAudio ? 'audio.m4a' : 'foto.jpg'),
        sizeLabel: formatMediaSize(file.size)
      };
    });
    setMediaNotice('');
    window.requestAnimationFrame(() => inputRef.current?.focus());
  }, []);

  const clearPendingMedia = useCallback(() => {
    setPendingMedia(prev => {
      if (prev) URL.revokeObjectURL(prev.previewUrl);
      return null;
    });
  }, []);

  const handleFileInputChange = (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    stageMediaFile(file);
  };

  const handlePaste = (event: ClipboardEvent<HTMLTextAreaElement>) => {
    const items = event.clipboardData?.items;
    if (!items) return;
    for (let i = 0; i < items.length; i += 1) {
      const item = items[i]!;
      if (
        item.kind === 'file' &&
        (item.type.startsWith('image/') || item.type.startsWith('video/') || item.type.startsWith('audio/'))
      ) {
        const file = item.getAsFile();
        if (file) {
          event.preventDefault();
          stageMediaFile(file);
          return;
        }
      }
    }
  };

  const handleDragEnter = (event: DragEvent<HTMLElement>) => {
    if (!event.dataTransfer?.types?.includes('Files')) return;
    event.preventDefault();
    dragCounterRef.current += 1;
    setDragActive(true);
  };

  const handleDragOver = (event: DragEvent<HTMLElement>) => {
    if (!event.dataTransfer?.types?.includes('Files')) return;
    event.preventDefault();
    event.dataTransfer.dropEffect = 'copy';
  };

  const handleDragLeave = (event: DragEvent<HTMLElement>) => {
    if (!event.dataTransfer?.types?.includes('Files')) return;
    event.preventDefault();
    dragCounterRef.current = Math.max(0, dragCounterRef.current - 1);
    if (dragCounterRef.current === 0) setDragActive(false);
  };

  const handleDrop = (event: DragEvent<HTMLElement>) => {
    if (!event.dataTransfer?.types?.includes('Files')) return;
    event.preventDefault();
    dragCounterRef.current = 0;
    setDragActive(false);
    const file = event.dataTransfer.files?.[0];
    stageMediaFile(file);
  };

  const handleThreadScroll = () => {
    const el = threadRef.current;
    if (!el) return;
    const distanceFromBottom = el.scrollHeight - el.scrollTop - el.clientHeight;
    stickToBottomRef.current = distanceFromBottom < 64;
    setShowScrollBottom(distanceFromBottom > 200);
  };

  const scrollToBottom = () => {
    const el = threadRef.current;
    if (!el) return;
    stickToBottomRef.current = true;
    setShowScrollBottom(false);
    el.scrollTo({ top: el.scrollHeight, behavior: 'smooth' });
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    const text = draft.replace(/\r\n?/g, '\n').trim();
    const mediaDraft = pendingMedia;
    if ((!text && !mediaDraft) || sending) return;

    const replySnapshot = replyTarget ?? undefined;
    setSending(true);
    setDraft('');
    setEmojiOpen(false);
    setReplyTarget(null);
    emitActivity(null);
    if (inputRef.current) {
      inputRef.current.style.height = '';
      inputRef.current.style.overflowY = 'hidden';
    }
    if (mediaDraft) {
      setPendingMedia(null);
    }
    stickToBottomRef.current = true;

    try {
      const ok = await onSendMessage(peerUserId, text, {
        replyTo: replySnapshot,
        mediaFile: mediaDraft?.file
      });
      if (mediaDraft) {
        URL.revokeObjectURL(mediaDraft.previewUrl);
      }
      if (!ok && text) {
        setDraft(current => current || text);
      }
    } catch (err) {
      if (mediaDraft) {
        URL.revokeObjectURL(mediaDraft.previewUrl);
      }
      const message = err instanceof Error ? err.message : 'Não foi possível enviar.';
      setMediaNotice(message);
    } finally {
      setSending(false);
      window.requestAnimationFrame(() => inputRef.current?.focus());
    }
  };

  const handleInsertEmoji = useCallback((emoji: string) => {
    const el = inputRef.current;
    let caret = 0;
    setDraft(current => {
      const start = Math.min(el?.selectionStart ?? current.length, current.length);
      const end = Math.min(el?.selectionEnd ?? current.length, current.length);
      caret = start + emoji.length;
      return `${current.slice(0, start)}${emoji}${current.slice(end)}`.slice(0, 4_000);
    });
    if (!phone) setEmojiOpen(false);
    window.requestAnimationFrame(() => {
      const target = inputRef.current;
      if (!target) return;
      target.focus();
      target.setSelectionRange(caret, caret);
      resizeTextarea(target);
    });
  }, [phone, resizeTextarea]);

  const handleConfirmClear = async () => {
    setConfirmClear(false);
    setMenuOpen(false);
    await onClearHistory(conversationId);
  };

  const handleConfirmClearMedia = async () => {
    if (!onClearConversationMedia) return;
    setConfirmClearMedia(false);
    setMenuOpen(false);
    await onClearConversationMedia(conversationId);
  };

  const scrollToMessageById = useCallback((messageId: string, withHighlight = true) => {
    const container = threadRef.current;
    if (!container) return;
    const safeId = typeof CSS !== 'undefined' && typeof CSS.escape === 'function'
      ? CSS.escape(messageId)
      : messageId.replace(/"/g, '\\"');
    const target = container.querySelector<HTMLElement>(`[data-msg-id="${safeId}"]`);
    if (!target) return;
    stickToBottomRef.current = false;
    target.scrollIntoView({ behavior: 'smooth', block: 'center' });
    if (withHighlight) {
      setJumpHighlightId(messageId);
      if (jumpHighlightTimerRef.current !== null) {
        window.clearTimeout(jumpHighlightTimerRef.current);
      }
      jumpHighlightTimerRef.current = window.setTimeout(() => {
        setJumpHighlightId(curr => (curr === messageId ? null : curr));
        jumpHighlightTimerRef.current = null;
      }, 1700);
    }
  }, []);

  const hasReadyLocalMedia = useMemo(
    () => messages.some(msg => msg.media?.status === 'ready'),
    [messages]
  );

  const searchMatches = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    if (!q) return [] as string[];
    const ids: string[] = [];
    for (const msg of messages) {
      if (msg.system) continue;
      if (msg.text && msg.text.toLowerCase().includes(q)) {
        ids.push(msg.id);
      } else if (msg.media?.name && msg.media.name.toLowerCase().includes(q)) {
        ids.push(msg.id);
      }
    }
    return ids;
  }, [messages, searchQuery]);

  const searchMatchSet = useMemo(() => new Set(searchMatches), [searchMatches]);
  const activeSearchMsgId = searchMatches.length > 0
    ? searchMatches[Math.min(searchIndex, searchMatches.length - 1)] ?? null
    : null;

  useEffect(() => {
    if (!searchQuery.trim()) {
      setSearchIndex(0);
      return;
    }
    setSearchIndex(searchMatches.length > 0 ? searchMatches.length - 1 : 0);
  }, [searchQuery, searchMatches.length]);

  useEffect(() => {
    if (!searchOpen || !activeSearchMsgId) return;
    scrollToMessageById(activeSearchMsgId, false);
  }, [activeSearchMsgId, scrollToMessageById, searchOpen]);

  const handleStepSearch = (direction: -1 | 1) => {
    if (searchMatches.length === 0) return;
    setSearchIndex(prev => (prev + direction + searchMatches.length) % searchMatches.length);
  };

  const handleStartReply = useCallback((msg: LocalMessage) => {
    const previewText = msg.text.trim()
      ? msg.text.trim().replace(/\s+/g, ' ').slice(0, 120)
      : msg.media?.kind === 'video'
        ? '🎬 Vídeo'
        : msg.media?.kind === 'audio'
          ? '🎤 Áudio'
          : msg.media?.kind === 'image'
            ? '📷 Foto'
            : '';
    setReplyTarget({
      id: msg.id,
      senderName: msg.senderId === selfUserId ? 'Você' : peerName,
      text: previewText
    });
    window.requestAnimationFrame(() => inputRef.current?.focus());
  }, [peerName, selfUserId]);

  const handleCopyMessage = useCallback((msg: LocalMessage) => {
    if (!msg.text) return;
    void navigator.clipboard?.writeText(msg.text).then(() => {
      setCopiedMsgId(msg.id);
      window.setTimeout(() => {
        setCopiedMsgId(curr => (curr === msg.id ? null : curr));
      }, 1500);
    }).catch(() => undefined);
  }, []);

  const groupedMessages = useMemo(() => {
    return messages.map((msg, idx) => {
      const prev = messages[idx - 1];
      const next = messages[idx + 1];
      const own = Boolean(selfUserId && msg.senderId === selfUserId);
      const dayKey = calendarDayKey(msg.sentAt);
      const prevDayKey = prev ? calendarDayKey(prev.sentAt) : null;
      const showDateSeparator = !prev || prevDayKey !== dayKey;

      const isSameAsPrev = Boolean(
        !showDateSeparator &&
        prev &&
        !prev.system &&
        !msg.system &&
        prev.senderId === msg.senderId &&
        Math.abs(msg.sentAt - prev.sentAt) <= GROUP_WINDOW_MS
      );
      const isSameAsNext = Boolean(
        next &&
        calendarDayKey(next.sentAt) === dayKey &&
        !next.system &&
        !msg.system &&
        next.senderId === msg.senderId &&
        Math.abs(next.sentAt - msg.sentAt) <= GROUP_WINDOW_MS
      );
      return {
        msg,
        own,
        firstInGroup: !isSameAsPrev,
        lastInGroup: !isSameAsNext,
        showDateSeparator,
        dateLabel: showDateSeparator ? formatDateSeparator(msg.sentAt) : ''
      };
    });
  }, [messages, selfUserId]);

  const canSend = Boolean((draft.trim() || pendingMedia) && !sending);

  return (
    <section
      className="sl-dm-pane sl-pane-enter"
      aria-label={`Conversa com ${peerName}`}
      onDragEnter={handleDragEnter}
      onDragOver={handleDragOver}
      onDragLeave={handleDragLeave}
      onDrop={handleDrop}
    >
      <header className="sl-dm-header">
        <div className="sl-dm-header-left">
          <button
            type="button"
            className="sl-dm-back-btn"
            onClick={onBack}
            aria-label="Voltar para conversas"
          >
            <Icon name="arrowLeft" />
          </button>
          <button
            type="button"
            className="sl-dm-peer-trigger"
            onClick={() => setProfileModalOpen(true)}
            aria-label={`Ver perfil de ${peerName}`}
            title="Ver perfil"
          >
            <Avatar avatar={peerAvatar} name={peerName} size="small" online={peerOnline} />
            <div className="sl-dm-peer-meta">
              <strong>
                {peerName}
                {isMuted && (
                  <span className="sl-dm-muted-badge" title="Conversa silenciada" aria-label="Silenciada">
                    <Icon name="bellOff" />
                  </span>
                )}
              </strong>
              {peerActivity === 'recording' ? (
                <small className="is-recording">
                  <span className="sl-rec-mini-dot" aria-hidden="true" />
                  gravando áudio
                  <span className="sl-typing-dots" aria-hidden="true">
                    <i /><i /><i />
                  </span>
                </small>
              ) : peerActivity === 'typing' ? (
                <small className="is-typing">
                  digitando
                  <span className="sl-typing-dots" aria-hidden="true">
                    <i /><i /><i />
                  </span>
                </small>
              ) : (
                <small className={peerOnline ? 'is-online' : ''}>
                  {peerOnline ? 'Online' : peerHandle ? `@${peerHandle} · Offline` : 'Offline'}
                </small>
              )}
            </div>
          </button>
        </div>

        <div className="sl-dm-header-actions">
          <button
            type="button"
            className="sl-dm-call-btn"
            onClick={() => onCallPeer(peerUserId)}
            title={inRoom ? `Convidar ${peerName} para a chamada atual` : `Ligar para ${peerName}`}
          >
            <Icon name="phone" />
            <span>{inRoom ? 'Convidar' : 'Ligar'}</span>
          </button>

          <div className="sl-dm-menu-anchor" ref={menuAnchorRef}>
            <button
              type="button"
              className={`sl-dm-icon-btn ${menuOpen ? 'is-open' : ''}`}
              onClick={() => setMenuOpen(open => !open)}
              aria-label="Mais opções da conversa"
              aria-expanded={menuOpen}
              aria-haspopup="menu"
              title="Opções"
            >
              <Icon name="moreVertical" />
            </button>

            {menuOpen && (
              <div className="sl-dm-menu-popover" role="menu" aria-label="Opções da conversa">
                <button
                  type="button"
                  role="menuitem"
                  className="sl-dm-menu-item"
                  onClick={() => {
                    setMenuOpen(false);
                    setProfileModalOpen(true);
                  }}
                >
                  <Icon name="userCircle" />
                  <span>Ver perfil</span>
                </button>
                <button
                  type="button"
                  role="menuitem"
                  className="sl-dm-menu-item"
                  onClick={() => {
                    setMenuOpen(false);
                    setSearchOpen(true);
                  }}
                >
                  <Icon name="search" />
                  <span>Buscar na conversa</span>
                </button>
                <button
                  type="button"
                  role="menuitem"
                  className="sl-dm-menu-item"
                  onClick={() => {
                    setMenuOpen(false);
                    setSharedMediaOpen(true);
                  }}
                >
                  <Icon name="image" />
                  <span>Mídias e links</span>
                </button>
                {onToggleMute && (
                  <button
                    type="button"
                    role="menuitem"
                    className="sl-dm-menu-item"
                    onClick={() => {
                      setMenuOpen(false);
                      onToggleMute();
                    }}
                  >
                    <Icon name={isMuted ? 'bell' : 'bellOff'} />
                    <span>{isMuted ? 'Ativar som' : 'Silenciar conversa'}</span>
                  </button>
                )}

                {(hasReadyLocalMedia && onClearConversationMedia) || messages.length > 0 ? (
                  <div className="sl-dm-menu-divider" role="separator" />
                ) : null}

                {hasReadyLocalMedia && onClearConversationMedia && (
                  <button
                    type="button"
                    role="menuitem"
                    className={`sl-dm-menu-item ${confirmClearMedia ? 'is-confirming' : ''}`}
                    onClick={() => {
                      if (!confirmClearMedia) {
                        setConfirmClearMedia(true);
                        setConfirmClear(false);
                      } else {
                        void handleConfirmClearMedia();
                      }
                    }}
                  >
                    <Icon name="hardDrive" />
                    <span>{confirmClearMedia ? 'Confirmar exclusão?' : 'Apagar mídias locais'}</span>
                  </button>
                )}

                {messages.length > 0 && (
                  <button
                    type="button"
                    role="menuitem"
                    className={`sl-dm-menu-item is-danger ${confirmClear ? 'is-confirming' : ''}`}
                    onClick={() => {
                      if (!confirmClear) {
                        setConfirmClear(true);
                        setConfirmClearMedia(false);
                      } else {
                        void handleConfirmClear();
                      }
                    }}
                  >
                    <Icon name="trash" />
                    <span>{confirmClear ? 'Confirmar limpeza?' : 'Limpar conversa'}</span>
                  </button>
                )}
              </div>
            )}
          </div>
        </div>
      </header>

      <div className="sl-dm-thread-wrap">
        {searchOpen && (
          <div className="sl-dm-search-bar" role="search" aria-label="Buscar mensagens na conversa">
            <Icon name="search" />
            <input
              ref={searchInputRef}
              type="search"
              value={searchQuery}
              onChange={event => setSearchQuery(event.target.value)}
              onKeyDown={event => {
                if (event.key === 'Enter') {
                  event.preventDefault();
                  handleStepSearch(event.shiftKey ? 1 : -1);
                }
              }}
              placeholder="Buscar mensagens…"
              aria-label="Buscar mensagens"
              autoComplete="off"
              spellCheck={false}
            />
            {searchQuery.trim() && (
              <span className="sl-dm-search-count" aria-live="polite">
                {searchMatches.length > 0
                  ? `${Math.min(searchIndex, searchMatches.length - 1) + 1} / ${searchMatches.length}`
                  : '0'}
              </span>
            )}
            <button
              type="button"
              className="sl-dm-search-nav"
              disabled={searchMatches.length === 0}
              onClick={() => handleStepSearch(-1)}
              aria-label="Resultado anterior"
              title="Anterior"
            >
              <Icon name="chevronUp" />
            </button>
            <button
              type="button"
              className="sl-dm-search-nav"
              disabled={searchMatches.length === 0}
              onClick={() => handleStepSearch(1)}
              aria-label="Próximo resultado"
              title="Próximo"
            >
              <Icon name="chevronDown" />
            </button>
            <button
              type="button"
              className="sl-dm-search-nav"
              onClick={() => {
                setSearchOpen(false);
                setSearchQuery('');
                setSearchIndex(0);
              }}
              aria-label="Fechar busca"
              title="Fechar (Esc)"
            >
              <Icon name="x" />
            </button>
          </div>
        )}
        <div
          ref={threadRef}
          className="sl-dm-thread"
          onScroll={handleThreadScroll}
          role="log"
          aria-live="polite"
          aria-relevant="additions"
        >
          {groupedMessages.length === 0 ? (
            <div className="sl-dm-empty">
              <p>Nenhuma mensagem ainda · Salvo apenas neste dispositivo</p>
            </div>
          ) : (
            groupedMessages.map(({ msg, own, firstInGroup, lastInGroup, showDateSeparator, dateLabel }) => {
              const hasMedia = Boolean(msg.media);
              const isAudioMedia = msg.media?.kind === 'audio';
              const hasText = Boolean(msg.text.trim());
              const mediaOnly = hasMedia && !hasText && !msg.replyTo;
              const reactionEntries = msg.reactions ? Object.entries(msg.reactions).filter(([, users]) => users.length > 0) : [];
              const isSearchMatch = Boolean(searchOpen && searchMatchSet.has(msg.id));
              const isSearchCurrent = Boolean(searchOpen && activeSearchMsgId === msg.id);
              const isJumpHighlight = jumpHighlightId === msg.id;

              return (
                <div key={msg.id} className="sl-dm-item" data-msg-id={msg.id}>
                  {showDateSeparator && (
                    <div className="sl-dm-date-sep" aria-hidden="true">
                      <span>{dateLabel}</span>
                    </div>
                  )}
                  {msg.system ? (
                    <p className="sl-dm-system">{msg.text}</p>
                  ) : (
                    <div
                      className={`sl-dm-row sl-msg-in ${own ? 'is-own' : 'is-peer'} ${firstInGroup ? 'is-first' : ''} ${lastInGroup ? 'is-last' : ''}`}
                    >
                      <div className="sl-dm-bubble-stack">
                        <div className="sl-dm-bubble-line">
                          <div
                            className={`sl-dm-bubble ${own ? 'is-own' : 'is-peer'} ${
                              isAudioMedia
                                ? 'is-audio-bubble'
                                : mediaOnly
                                  ? 'is-media-only'
                                  : hasMedia
                                    ? 'has-media'
                                    : ''
                            } ${isSearchMatch ? 'is-search-match' : ''} ${isSearchCurrent ? 'is-search-current' : ''} ${isJumpHighlight ? 'is-jump-highlight' : ''}`}
                          >
                            {msg.replyTo && (
                              <div className="sl-dm-quote">
                                <strong>{msg.replyTo.senderName}</strong>
                                <span>{msg.replyTo.text || 'Mensagem'}</span>
                              </div>
                            )}

                            {msg.media && (
                              isAudioMedia ? (
                                <AudioBubbleContent
                                  message={msg}
                                  media={msg.media}
                                  own={own}
                                  progress={transferProgress?.[msg.id]}
                                  mediaOnly={mediaOnly}
                                  onRequestMedia={onRequestMedia}
                                  onRetry={() => onRetryMessage(msg)}
                                />
                              ) : (
                                <MediaBubbleContent
                                  message={msg}
                                  media={msg.media}
                                  own={own}
                                  progress={transferProgress?.[msg.id]}
                                  mediaOnly={mediaOnly}
                                  onOpenLightbox={setLightboxItem}
                                  onRequestMedia={onRequestMedia}
                                  onRetry={() => onRetryMessage(msg)}
                                />
                              )
                            )}

                            {!mediaOnly && (
                              <div className={hasMedia ? 'sl-dm-media-caption' : 'sl-dm-content-inline'}>
                                {hasText && <span className="sl-dm-text">{renderSafeText(msg.text)}</span>}
                                <span className="sl-dm-meta">
                                  <time dateTime={new Date(msg.sentAt).toISOString()}>
                                    {TIME_FORMAT.format(msg.sentAt)}
                                  </time>
                                  {own && (
                                    <DeliveryTick
                                      delivery={msg.delivery}
                                      onRetry={() => onRetryMessage(msg)}
                                    />
                                  )}
                                </span>
                              </div>
                            )}
                          </div>

                          {/* Compact floating hover action bar */}
                          <div className="sl-dm-hover-bar" role="toolbar" aria-label="Ações da mensagem">
                            <div className="sl-dm-quick-reacts">
                              {QUICK_REACTIONS.map(emoji => (
                                <button
                                  key={emoji}
                                  type="button"
                                  className="sl-dm-react-pick"
                                  onClick={() => onToggleReaction(msg, emoji)}
                                  aria-label={`Reagir com ${emoji}`}
                                >
                                  {emoji}
                                </button>
                              ))}
                            </div>
                            <button
                              type="button"
                              className="sl-dm-action-btn"
                              onClick={() => handleStartReply(msg)}
                              title="Responder"
                              aria-label="Responder"
                            >
                              <Icon name="reply" />
                            </button>
                            {hasText && (
                              <button
                                type="button"
                                className="sl-dm-action-btn"
                                onClick={() => handleCopyMessage(msg)}
                                title={copiedMsgId === msg.id ? 'Copiado' : 'Copiar'}
                                aria-label="Copiar texto"
                              >
                                <Icon name={copiedMsgId === msg.id ? 'check' : 'copy'} />
                              </button>
                            )}
                            <button
                              type="button"
                              className="sl-dm-action-btn is-danger"
                              onClick={() => onDeleteMessage(msg)}
                              title="Apagar localmente"
                              aria-label="Apagar localmente"
                            >
                              <Icon name="trash" />
                            </button>
                          </div>
                        </div>

                        {reactionEntries.length > 0 && (
                          <div className="sl-dm-reactions">
                            {reactionEntries.map(([emoji, users]) => {
                              const reactedBySelf = Boolean(selfUserId && users.includes(selfUserId));
                              return (
                                <button
                                  key={emoji}
                                  type="button"
                                  className={`sl-dm-reaction-pill ${reactedBySelf ? 'is-self' : ''}`}
                                  onClick={() => onToggleReaction(msg, emoji)}
                                  aria-label={`${emoji} ${users.length}`}
                                >
                                  <span>{emoji}</span>
                                  {users.length > 1 && <small>{users.length}</small>}
                                </button>
                              );
                            })}
                          </div>
                        )}
                      </div>
                    </div>
                  )}
                </div>
              );
            })
          )}
        </div>

        <button
          type="button"
          className={`sl-dm-scroll-bottom ${showScrollBottom ? 'is-visible' : ''}`}
          onClick={scrollToBottom}
          aria-label="Ir para o fim da conversa"
          title="Últimas mensagens"
          tabIndex={showScrollBottom ? 0 : -1}
        >
          <Icon name="arrowDown" />
        </button>

        {dragActive && (
          <div className="sl-dm-drop-overlay" aria-hidden="true">
            <div className="sl-dm-drop-card">
              <Icon name="image" />
              <span>Solte foto, vídeo ou áudio para enviar</span>
            </div>
          </div>
        )}
        <div className="sl-dm-bottom-fade" aria-hidden="true" />
      </div>

      <footer className="sl-dm-composer-wrap">
        {mediaNotice && (
          <div className="sl-dm-notice" role="alert">
            <span>{mediaNotice}</span>
            <button type="button" onClick={() => setMediaNotice('')} aria-label="Fechar aviso">
              <Icon name="x" />
            </button>
          </div>
        )}

        {replyTarget && (
          <div className="sl-dm-reply-bar">
            <div className="sl-dm-reply-bar-copy">
              <strong>Respondendo a {replyTarget.senderName}</strong>
              <span>{replyTarget.text || 'Mensagem'}</span>
            </div>
            <button
              type="button"
              className="sl-dm-bar-close"
              onClick={() => setReplyTarget(null)}
              aria-label="Cancelar resposta"
            >
              <Icon name="x" />
            </button>
          </div>
        )}

        {pendingMedia && (
          <div className="sl-dm-pending-media">
            <div className={`sl-dm-pending-thumb ${pendingMedia.kind === 'audio' ? 'is-audio' : ''}`}>
              {pendingMedia.kind === 'image' ? (
                <img src={pendingMedia.previewUrl} alt={pendingMedia.name} />
              ) : pendingMedia.kind === 'video' ? (
                <video src={pendingMedia.previewUrl} muted playsInline preload="metadata" />
              ) : (
                <span className="sl-dm-pending-audio-icon" aria-hidden="true">
                  <Icon name="microphone" />
                </span>
              )}
              {pendingMedia.kind === 'video' && (
                <span className="sl-dm-pending-play" aria-hidden="true">
                  <Icon name="play" />
                </span>
              )}
            </div>
            <div className="sl-dm-pending-meta">
              <strong>{pendingMedia.name}</strong>
              <small>
                {pendingMedia.sizeLabel || (pendingMedia.kind === 'video' ? 'Vídeo' : pendingMedia.kind === 'audio' ? 'Áudio' : 'Foto')}
              </small>
            </div>
            <button
              type="button"
              className="sl-dm-bar-close"
              onClick={clearPendingMedia}
              aria-label="Remover mídia"
            >
              <Icon name="x" />
            </button>
          </div>
        )}

        {isRecording ? (
          <div className="sl-dm-composer is-recording" role="region" aria-label="Gravando mensagem de voz">
            <button
              type="button"
              className="sl-dm-rec-cancel"
              onClick={cancelRecording}
              aria-label="Cancelar gravação"
              title="Cancelar gravação"
            >
              <Icon name="trash" />
            </button>

            <div className="sl-dm-rec-center">
              <span className="sl-dm-rec-dot" aria-hidden="true" />
              <span className="sl-dm-rec-label">Gravando áudio</span>
              <time className="sl-dm-rec-timer" aria-live="off">
                {formatMediaDuration(recordElapsedMs)}
              </time>
              <div className="sl-dm-rec-bars" aria-hidden="true">
                {recordLevels.map((lvl, idx) => (
                  <span key={idx} style={{ transform: `scaleY(${lvl.toFixed(2)})` }} />
                ))}
              </div>
            </div>

            <button
              type="button"
              className="sl-dm-send-btn"
              onClick={finishRecording}
              aria-label="Enviar áudio"
              title="Enviar áudio"
            >
              <Icon name="send" />
            </button>
          </div>
        ) : (
          <form className="sl-dm-composer" onSubmit={event => void handleSubmit(event)}>
            <input
              ref={fileInputRef}
              type="file"
              accept="image/*,video/*,audio/*"
              hidden
              onChange={handleFileInputChange}
            />
            <button
              type="button"
              className="sl-dm-emoji-btn"
              onClick={() => fileInputRef.current?.click()}
              aria-label="Anexar foto, vídeo ou áudio"
              title="Foto, vídeo ou áudio"
            >
              <Icon name="image" />
            </button>

            <div className="sl-dm-emoji-anchor" ref={emojiAnchorRef}>
              <button
                type="button"
                className={`sl-dm-emoji-btn ${emojiOpen ? 'is-open' : ''}`}
                onClick={() => setEmojiOpen(open => !open)}
                aria-label="Emojis"
                aria-expanded={emojiOpen}
              >
                <Icon name="smile" />
              </button>
              {emojiOpen && (
                <div className="sl-dm-emoji-popover">
                  <Suspense fallback={null}>
                    <EmojiPicker
                      panelRef={emojiPanelRef}
                      phone={false}
                      sheetProps={{}}
                      onSelect={handleInsertEmoji}
                    />
                  </Suspense>
                </div>
              )}
            </div>

            <textarea
              ref={inputRef}
              rows={1}
              value={draft}
              placeholder={pendingMedia ? 'Legenda (opcional)' : 'Mensagem'}
              aria-label={pendingMedia ? 'Legenda opcional' : 'Mensagem'}
              enterKeyHint={phone ? 'enter' : 'send'}
              maxLength={4000}
              onPaste={handlePaste}
              onChange={event => {
                const val = event.target.value;
                setDraft(val);
                resizeTextarea(event.currentTarget);
                emitActivity(val.trim() ? 'typing' : null);
              }}
              onKeyDown={event => {
                if (!phone && event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing) {
                  event.preventDefault();
                  event.currentTarget.form?.requestSubmit();
                }
              }}
            />

            {draft.trim() || pendingMedia ? (
              <button
                type="submit"
                className="sl-dm-send-btn"
                disabled={!canSend}
                aria-label="Enviar mensagem"
              >
                <Icon name="send" />
              </button>
            ) : (
              <button
                type="button"
                className="sl-dm-mic-btn"
                disabled={sending}
                onClick={() => void startRecording()}
                aria-label="Gravar áudio"
                title="Gravar mensagem de voz"
              >
                <Icon name="microphone" />
              </button>
            )}
          </form>
        )}
      </footer>

      <FriendProfileModal
        open={profileModalOpen}
        peerName={peerName}
        peerHandle={peerHandle}
        peerAvatar={peerAvatar}
        peerOnline={peerOnline}
        inRoom={inRoom}
        isMuted={isMuted}
        messages={messages}
        onClose={() => setProfileModalOpen(false)}
        onCall={() => onCallPeer(peerUserId)}
        onOpenSharedMedia={() => setSharedMediaOpen(true)}
        onToggleMute={() => onToggleMute?.()}
        onClearMedia={
          onClearConversationMedia
            ? async () => {
                await onClearConversationMedia(conversationId);
              }
            : undefined
        }
      />

      <SharedMediaModal
        open={sharedMediaOpen}
        messages={messages}
        onClose={() => setSharedMediaOpen(false)}
        onOpenLightbox={setLightboxItem}
        onRequestMedia={onRequestMedia}
        onJumpToMessage={id => scrollToMessageById(id, true)}
      />

      <MediaLightbox item={lightboxItem} onClose={() => setLightboxItem(null)} />
    </section>
  );
});
