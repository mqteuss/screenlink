import '../liquid-chat-motion.css';
import { preferredScroll } from '../liquidMotion';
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
  useSyncExternalStore,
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
  searchMessages,
  type LocalMediaAttachment,
  type LocalMessage,
  type LocalMessageDelivery,
  type LocalReplyPreview,
  type MessageCursor
} from '../localMessageStore';
import {
  createAsyncRequestGuard,
  makeDmScopeKey,
  type DmLoadStatus
} from '../dmStateGuards';
import { acquireVoiceRecordingStream } from '../voiceMicPreference';
import { acknowledgeDmComposerCommit, canReportLatestDmViewport, createDmComposerStore, MAX_DM_ATTACHMENT_ITEMS, submitDmPrefix, type DmAttachmentDraft, type DmComposerStore } from '../dmComposerState';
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
  const double = delivery === 'read' || delivery === 'delivered';
  const label = delivery === 'read' ? 'Lida' : delivery === 'pending' ? 'Enviando' : delivery === 'delivered' ? 'Entregue' : 'Enviada';
  return (
    <span className={`sl-dm-tick is-${delivery}`} role="status" aria-label={label} title={label}>
      {delivery === 'pending' ? (
        <svg viewBox="0 0 16 16" aria-hidden="true">
          <circle cx="8" cy="8" r="5.75" />
          <path d="M8 4.8v3.55l2.35 1.4" />
        </svg>
      ) : (
        <svg viewBox="0 0 19 13" aria-hidden="true">
          {double && <path d="m1.5 7 3 3L10.8 3.7" />}
          <path d={double ? 'm6.3 7 3 3 7.2-7.2' : 'm2.2 7 3 3 7.2-7.2'} />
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
const RECORD_METER_BARS = [0, 1, 2, 3, 4];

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
  const cardRef = useRef<HTMLDivElement>(null);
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
  const cardRef = useRef<HTMLDivElement>(null);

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
      source: cardRef.current,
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
      ref={cardRef}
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
  sticker?: boolean;
  replyTo?: LocalReplyPreview;
  mediaFile?: File;
  sentAt?: number;
  audioDurationMs?: number;
}

export interface DirectChatPaneProps {
  conversationId: string;
  composerStore?: DmComposerStore;
  peerUserId: string;
  peerName: string;
  peerHandle: string;
  peerAvatar: string;
  peerOnline: boolean;
  peerActivity?: 'typing' | 'recording' | null;
  selfUserId: string;
  messages: LocalMessage[];
  historyStatus?: DmLoadStatus;
  historyError?: string;
  hasOlder?: boolean;
  loadingOlder?: boolean;
  hasNewer?: boolean;
  onLoadOlder?: () => Promise<void> | void;
  onJumpToLatest?: () => Promise<void> | void;
  onJumpToMessage?: (messageId: string) => Promise<boolean>;
  onLatestVisibleMessage?: (conversationId: string, messageId: string) => void;
  readBlocked?: boolean;
  onMessagesRead?: (receipt: { senderId: string; recipientId: string; messageId: string; readIds: string[] }) => Promise<boolean>;
  preferredMicDeviceId?: string;
  audioDevices?: MediaDeviceInfo[];
  searchTrigger?: number;
  composerFocusTrigger?: number;
  onRetryLoadHistory?: () => void;
  clearingHistory?: boolean;
  clearingMedia?: boolean;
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

export const DirectChatPane = memo(function DirectChatPane({
  conversationId,
  composerStore: sharedComposerStore,
  peerUserId,
  peerName,
  peerHandle,
  peerAvatar,
  peerOnline,
  peerActivity = null,
  selfUserId,
  messages,
  historyStatus = 'ready',
  historyError = '',
  hasOlder = false,
  loadingOlder = false,
  hasNewer = false,
  onLoadOlder,
  onJumpToLatest,
  onJumpToMessage,
  onLatestVisibleMessage,
  readBlocked = false,
  onMessagesRead,
  preferredMicDeviceId = '',
  audioDevices = [],
  searchTrigger = 0,
  composerFocusTrigger = 0,
  onRetryLoadHistory,
  clearingHistory = false,
  clearingMedia = false,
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
  const scopeKey = makeDmScopeKey(selfUserId, conversationId);
  const [localComposerStore] = useState(() => createDmComposerStore());
  const composerStore = sharedComposerStore ?? localComposerStore;
  const readComposer = useCallback(() => composerStore.get(scopeKey), [composerStore, scopeKey]);
  const composer = useSyncExternalStore(composerStore.subscribe, readComposer, readComposer);
  const { draft, sending, reply: replyTarget, media: pendingMedia } = composer;
  const [acceptedMediaCount, setAcceptedMediaCount] = useState(0);
  const [emojiOpen, setEmojiOpen] = useState(false);
  const [menuOpen, setMenuOpen] = useState(false);
  const [confirmClear, setConfirmClear] = useState(false);
  const [confirmClearMedia, setConfirmClearMedia] = useState(false);
  const [profileModalOpen, setProfileModalOpen] = useState(false);
  const [sharedMediaOpen, setSharedMediaOpen] = useState(false);
  const [searchOpen, setSearchOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [searchIndex, setSearchIndex] = useState(0);
  const [searchResultIds, setSearchResultIds] = useState<string[]>([]);
  const [searchTotalMatches, setSearchTotalMatches] = useState(0);
  const [searchHasMore, setSearchHasMore] = useState(false);
  const [searchNextCursor, setSearchNextCursor] = useState<MessageCursor | null>(null);
  const [searchLoading, setSearchLoading] = useState(false);
  const [jumpHighlightId, setJumpHighlightId] = useState<string | null>(null);
  const [mediaNotice, setMediaNotice] = useState('');
  const [dragActive, setDragActive] = useState(false);
  const [showScrollBottom, setShowScrollBottom] = useState(false);
  const [lightboxItem, setLightboxItem] = useState<MediaLightboxItem | null>(null);
  const [copiedMsgId, setCopiedMsgId] = useState<string | null>(null);
  const [isRecording, setIsRecording] = useState(false);
  const [activeMicLabel, setActiveMicLabel] = useState('');


  const threadRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLTextAreaElement>(null);
  const searchInputRef = useRef<HTMLInputElement>(null);
  const menuAnchorRef = useRef<HTMLDivElement>(null);
  const menuButtonRef = useRef<HTMLButtonElement>(null);
  const emojiButtonRef = useRef<HTMLButtonElement>(null);
  const composerActionRef = useRef<HTMLButtonElement>(null);
  const recordingFocusRef = useRef(false);
  const recordingFinishRef = useRef<HTMLButtonElement>(null);
  const recordingBarsRef = useRef<HTMLDivElement>(null);
  const recordingTimeRef = useRef<HTMLTimeElement>(null);
  const jumpHighlightTimerRef = useRef<number | null>(null);
  const pendingJumpHighlightIdRef = useRef<string | null>(null);
  const scrollAnchorRef = useRef<{ scrollHeight: number; scrollTop: number } | null>(null);
  const searchGuardRef = useRef(createAsyncRequestGuard());
  const searchDebounceRef = useRef<number | null>(null);
  const lastSearchTriggerRef = useRef(searchTrigger);
  const lastComposerFocusTriggerRef = useRef(composerFocusTrigger);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const emojiAnchorRef = useRef<HTMLDivElement>(null);
  const emojiPanelRef = useRef<HTMLElement>(null);
  const stickToBottomRef = useRef(true);
  const dragCounterRef = useRef(0);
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
  const recordScopeRef = useRef(scopeKey);
  const isRecordingRef = useRef(false);
  const scopeKeyRef = useRef(scopeKey);
  const prevAccountRef = useRef(selfUserId);
  const draftRef = useRef(draft);
  const replyTargetRef = useRef(replyTarget);
  const noticeByScopeRef = useRef<Map<string, string>>(new Map());
  const seenExternalNoticeIdsRef = useRef<Set<number>>(new Set());
  const micRequestGuardRef = useRef(createAsyncRequestGuard());
  const micRequestPendingRef = useRef(false);
  const mountedRef = useRef(true);

  scopeKeyRef.current = scopeKey;
  draftRef.current = draft;
  replyTargetRef.current = replyTarget;

  const setSendingForScope = useCallback((targetScope: string, active: boolean) => {
    composerStore.update(targetScope, entry => entry.sending === active ? entry : { ...entry, sending: active });
  }, [composerStore]);

  const setNoticeForScope = useCallback((targetScope: string, text: string) => {
    if (!targetScope) return;
    if (text) noticeByScopeRef.current.set(targetScope, text);
    else noticeByScopeRef.current.delete(targetScope);
    if (mountedRef.current && scopeKeyRef.current === targetScope) {
      setMediaNotice(text);
    }
  }, []);

  const commitDraft = useCallback((nextDraft: string, targetScope = scopeKeyRef.current) => {
    if (mountedRef.current && scopeKeyRef.current === targetScope) draftRef.current = nextDraft;
    composerStore.update(targetScope, entry => entry.draft === nextDraft ? entry : { ...entry, draft: nextDraft });
  }, [composerStore]);

  const commitReplyTarget = useCallback((nextReply: LocalReplyPreview | null, targetScope = scopeKeyRef.current) => {
    if (mountedRef.current && scopeKeyRef.current === targetScope) replyTargetRef.current = nextReply;
    composerStore.update(targetScope, entry => entry.reply === nextReply ? entry : { ...entry, reply: nextReply });
  }, [composerStore]);

  const resizeTextarea = useCallback((el: HTMLTextAreaElement | null) => {
    if (!el) return;
    el.style.height = '0px';
    const next = Math.min(120, Math.max(22, el.scrollHeight));
    el.style.height = `${next}px`;
    el.style.overflowY = el.scrollHeight > 120 ? 'auto' : 'hidden';
  }, []);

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
    micRequestGuardRef.current.invalidate();
    micRequestPendingRef.current = false;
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
    setActiveMicLabel('');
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
    const originScope = scopeKeyRef.current;
    const originPeer = peerUserId;
    if (isRecordingRef.current || micRequestPendingRef.current || composerStore.get(originScope).sending) return;
    if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === 'undefined') {
      setNoticeForScope(originScope, 'Gravação de áudio indisponível neste dispositivo.');
      return;
    }
    if (activeAudioPauseFn) {
      activeAudioPauseFn();
    }
    setEmojiOpen(false);
    setNoticeForScope(originScope, '');
    emitActivity(null, originPeer);

    const { token } = micRequestGuardRef.current.begin(originScope);
    micRequestPendingRef.current = true;

    const micResult = await acquireVoiceRecordingStream({
      preferredDeviceId: preferredMicDeviceId,
      availableDevices: audioDevices,
      getUserMedia: constraints => navigator.mediaDevices.getUserMedia(constraints)
    });

    if (micRequestGuardRef.current.isCurrent(token, originScope)) {
      micRequestPendingRef.current = false;
    }

    if (!micResult.ok) {
      if (mountedRef.current && scopeKeyRef.current === originScope && micRequestGuardRef.current.isCurrent(token, originScope)) {
        setNoticeForScope(originScope, micResult.message);
      }
      return;
    }

    const stream = micResult.stream;
    if (!mountedRef.current || !micRequestGuardRef.current.isCurrent(token, scopeKeyRef.current)) {
      for (const track of stream.getTracks()) track.stop();
      return;
    }

    if (micResult.notice) {
      setNoticeForScope(originScope, micResult.notice);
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
        setNoticeForScope(originScope, 'Não foi possível iniciar o gravador de áudio.');
        return;
      }
    }

    mediaStreamRef.current = stream;
    mediaRecorderRef.current = recorder;
    recordChunksRef.current = [];
    recordCancelRef.current = false;
    recordMimeRef.current = normalizedMime;
    recordReplyRef.current = replyTargetRef.current ?? undefined;
    recordPeerRef.current = originPeer;
    recordScopeRef.current = originScope;
    recordStartedAtRef.current = Date.now();
    isRecordingRef.current = true;
    recordingFocusRef.current = document.activeElement === composerActionRef.current;
    setIsRecording(true);
    setActiveMicLabel(micResult.deviceLabel);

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
        const systemMotion = window.matchMedia('(prefers-reduced-motion: reduce)');
        let lastPaint = -Infinity;
        const sample = (now: number) => {
          if (!analyserRef.current || !isRecordingRef.current) return;
          const meter = recordingBarsRef.current;
          if (now - lastPaint >= 50 && meter && !systemMotion.matches && !meter.closest('.animations-disabled')) {
            lastPaint = now;
            analyserRef.current.getByteFrequencyData(bins);
            // The meter owns five decorative nodes; samples never re-render history or the composer.
            Array.from(meter.children).forEach((bar, slot) => {
              const start = slot * 2 + 1;
              const average = ((bins[start] ?? 0) + (bins[start + 1] ?? 0)) / 510;
              const level = Math.max(0.18, Math.min(1, average * 1.45 + 0.16));
              (bar as HTMLElement).style.transform = 'scaleY(' + level.toFixed(2) + ')';
            });
          }
          recordRafRef.current = window.requestAnimationFrame(sample);
        };
        recordRafRef.current = window.requestAnimationFrame(sample);
      }
    } catch {
      // Visualizador opcional; gravação continua mesmo sem AudioContext.
    }

    recordTimerRef.current = window.setInterval(() => {
      const elapsed = Date.now() - recordStartedAtRef.current;
      const time = recordingTimeRef.current;
      const label = formatMediaDuration(elapsed);
      if (time && time.textContent !== label) time.textContent = label;
      if (elapsed >= MAX_AUDIO_DURATION_MS) {
        finishRecording();
      }
    }, 200);

    emitActivity('recording', originPeer);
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
      const targetScope = recordScopeRef.current || originScope;
      const replySnapshot = recordReplyRef.current;

      mediaRecorderRef.current = null;
      recordChunksRef.current = [];
      recordReplyRef.current = undefined;
      cleanupRecordingResources();
      isRecordingRef.current = false;
      if (mountedRef.current) {
        setIsRecording(false);
        setActiveMicLabel('');
      }
      emitActivity(null, targetPeer);

      if (cancelled || chunks.length === 0) return;
      const blob = new Blob(chunks, { type: mime });
      if (blob.size === 0) return;
      if (blob.size > MAX_AUDIO_BYTES) {
        setNoticeForScope(targetScope, MAX_AUDIO_SIZE_ERROR);
        return;
      }

      if (scopeKeyRef.current === targetScope) stickToBottomRef.current = true;
      const keepRecording = () => {
        const file = new File([blob], mime.includes('mp4') ? 'audio.m4a' : 'audio.webm', { type: mime });
        composerStore.update(targetScope, entry => {
          if (entry.media.length >= MAX_DM_ATTACHMENT_ITEMS) return entry;
          return {
            ...entry,
            media: [...entry.media, {
              id: composerStore.allocateAttachmentId(),
              file,
              previewUrl: URL.createObjectURL(file),
              kind: 'audio',
              name: file.name,
              sizeLabel: formatMediaSize(file.size)
            }]
          };
        });
        setNoticeForScope(targetScope, 'Não foi possível salvar o áudio. A gravação ficou anexada para tentar novamente.');
      };
      setSendingForScope(targetScope, true);
      void onSendAudio(targetPeer, blob, Math.min(MAX_AUDIO_DURATION_MS, Math.max(300, elapsed)), replySnapshot)
        .then(accepted => {
          if (!accepted) return keepRecording();
          composerStore.update(targetScope, entry => entry.reply === replySnapshot ? { ...entry, reply: null } : entry);
        })
        .catch(keepRecording)
        .finally(() => {
          setSendingForScope(targetScope, false);
        });
    };

    try {
      recorder.start(250);
    } catch {
      cancelRecording();
      setNoticeForScope(originScope, 'Não foi possível iniciar a gravação.');
    }
  }, [audioDevices, cancelRecording, cleanupRecordingResources, composerStore, emitActivity, finishRecording, onSendAudio, peerUserId, preferredMicDeviceId, setNoticeForScope, setSendingForScope]);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
      cancelRecording();
      if (!sharedComposerStore) localComposerStore.clear();
      if (typingIdleTimerRef.current !== null) {
        window.clearTimeout(typingIdleTimerRef.current);
      }
    };
  }, [cancelRecording, sharedComposerStore, localComposerStore]);

  useEffect(() => {
    cancelRecording();
    if (prevAccountRef.current !== selfUserId) {
      if (!sharedComposerStore) localComposerStore.clear();
      noticeByScopeRef.current.clear();
      seenExternalNoticeIdsRef.current.clear();
      prevAccountRef.current = selfUserId;
    }

    const restored = composerStore.get(scopeKey);
    setMediaNotice(noticeByScopeRef.current.get(scopeKey) ?? '');

    if (inputRef.current) {
      if (!restored.draft) {
        inputRef.current.style.height = '';
        inputRef.current.style.overflowY = 'hidden';
      } else {
        window.requestAnimationFrame(() => resizeTextarea(inputRef.current));
      }
    }

    searchGuardRef.current.invalidate();
    if (searchDebounceRef.current !== null) {
      window.clearTimeout(searchDebounceRef.current);
      searchDebounceRef.current = null;
    }
    pendingJumpHighlightIdRef.current = null;
    scrollAnchorRef.current = null;
    setMenuOpen(false);
    setConfirmClear(false);
    setConfirmClearMedia(false);
    setProfileModalOpen(false);
    setSharedMediaOpen(false);
    setSearchOpen(false);
    setSearchQuery('');
    setSearchIndex(0);
    setSearchResultIds([]);
    setSearchTotalMatches(0);
    setSearchHasMore(false);
    setSearchNextCursor(null);
    setSearchLoading(false);
    setJumpHighlightId(null);
    setEmojiOpen(false);
    setDragActive(false);
    setShowScrollBottom(false);
    setAcceptedMediaCount(0);
    stickToBottomRef.current = true;
    dragCounterRef.current = 0;
    lastActivitySentRef.current = { value: null, at: 0 };
    if (typingIdleTimerRef.current !== null) {
      window.clearTimeout(typingIdleTimerRef.current);
      typingIdleTimerRef.current = null;
    }
  }, [scopeKey, selfUserId, cancelRecording, resizeTextarea]);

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
    const anchor = menuAnchorRef.current;
    const getItems = () => Array.from(
      anchor?.querySelectorAll<HTMLButtonElement>('[role="menuitem"]:not(:disabled)') ?? []
    );
    if (anchor?.contains(document.activeElement)) getItems()[0]?.focus({ preventScroll: true });
    const onPointerDown = (event: PointerEvent) => {
      if (!menuAnchorRef.current?.contains(event.target as Node)) {
        setMenuOpen(false);
      }
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.defaultPrevented) return;
      if (event.key === 'Escape') {
        event.preventDefault();
        if (anchor?.contains(document.activeElement)) menuButtonRef.current?.focus({ preventScroll: true });
        setMenuOpen(false);
        return;
      }
      if (!anchor?.contains(document.activeElement)) return;
      if (!['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) return;
      const items = getItems();
      if (!items.length) return;
      event.preventDefault();
      const current = items.indexOf(document.activeElement as HTMLButtonElement);
      const next = event.key === 'Home' ? 0 : event.key === 'End' ? items.length - 1 :
        (current + (event.key === 'ArrowUp' ? (current < 0 ? 0 : -1) : 1) + items.length) % items.length;
      items[next]?.focus({ preventScroll: true });
    };
    document.addEventListener('pointerdown', onPointerDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('pointerdown', onPointerDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [menuOpen]);

  useEffect(() => {
    if (searchTrigger === lastSearchTriggerRef.current) return;
    lastSearchTriggerRef.current = searchTrigger;
    setSearchOpen(true);
    window.requestAnimationFrame(() => {
      searchInputRef.current?.focus();
      searchInputRef.current?.select();
    });
  }, [searchTrigger]);

  useEffect(() => {
    if (composerFocusTrigger === lastComposerFocusTriggerRef.current) return;
    lastComposerFocusTriggerRef.current = composerFocusTrigger;
    window.requestAnimationFrame(() => inputRef.current?.focus());
  }, [composerFocusTrigger]);

  useEffect(() => {
    if (!searchOpen) return undefined;
    const frame = window.requestAnimationFrame(() => searchInputRef.current?.focus());
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !profileModalOpen && !sharedMediaOpen && !lightboxItem) {
        event.preventDefault();
        setSearchOpen(false);
        setSearchQuery('');
        setSearchIndex(0);
        setSearchResultIds([]);
        setSearchTotalMatches(0);
        setSearchHasMore(false);
        setSearchNextCursor(null);
        setSearchLoading(false);
        searchGuardRef.current.invalidate();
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
    const targetScope = scopeKeyRef.current;
    const timer = window.setTimeout(() => {
      setNoticeForScope(targetScope, '');
    }, 3600);
    return () => window.clearTimeout(timer);
  }, [mediaNotice, setNoticeForScope]);

  useEffect(() => {
    if (!externalNotice?.text) return;
    if (seenExternalNoticeIdsRef.current.has(externalNotice.id)) return;
    seenExternalNoticeIdsRef.current.add(externalNotice.id);
    setNoticeForScope(scopeKeyRef.current, externalNotice.text);
  }, [externalNotice, setNoticeForScope]);

  useLayoutEffect(() => {
    const el = threadRef.current;
    if (!el) return;
    const anchor = scrollAnchorRef.current;
    if (anchor) {
      el.scrollTop = anchor.scrollTop + (el.scrollHeight - anchor.scrollHeight);
      scrollAnchorRef.current = null;
      return;
    }
    if (!stickToBottomRef.current || hasNewer) return;
    el.scrollTop = el.scrollHeight;
  }, [messages, conversationId, hasNewer]);

  useLayoutEffect(() => {
    if (!recordingFocusRef.current) return;
    if (isRecording) {
      recordingFinishRef.current?.focus({ preventScroll: true });
    } else {
      recordingFocusRef.current = false;
      if (document.activeElement === document.body) {
        composerActionRef.current?.focus({ preventScroll: true });
      }
    }
  }, [isRecording]);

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

  const stageMediaFiles = useCallback((files: File[]) => {
    const originScope = scopeKeyRef.current;
    const entry = composerStore.get(originScope);
    if (!files.length || entry.sending || isRecordingRef.current) return;
    const additions: DmAttachmentDraft[] = [];
    let notice = '';
    for (const file of files) {
      if (entry.media.length + additions.length >= MAX_DM_ATTACHMENT_ITEMS) {
        notice = 'Limite de 8 anexos por envio.';
        break;
      }
      const kind = file.type.startsWith('video/') ? 'video'
        : file.type.startsWith('audio/') ? 'audio'
        : file.type.startsWith('image/') ? 'image'
        : null;
      if (!kind) { notice = 'Selecione uma foto, vídeo ou áudio.'; continue; }
      if (!file.size) { notice = 'O arquivo selecionado está vazio.'; continue; }
      if (kind === 'video' && file.size > MAX_VIDEO_BYTES) { notice = MAX_VIDEO_SIZE_ERROR; continue; }
      if (kind === 'audio' && file.size > MAX_AUDIO_BYTES) { notice = MAX_AUDIO_SIZE_ERROR; continue; }
      additions.push({
        id: composerStore.allocateAttachmentId(),
        file,
        previewUrl: URL.createObjectURL(file),
        kind,
        name: file.name || (kind === 'video' ? 'video.mp4' : kind === 'audio' ? 'audio.webm' : 'foto.jpg'),
        sizeLabel: formatMediaSize(file.size)
      });
    }
    if (additions.length) composerStore.update(originScope, current => ({ ...current, media: [...current.media, ...additions] }));
    setNoticeForScope(originScope, notice);
    window.requestAnimationFrame(() => inputRef.current?.focus());
  }, [composerStore, setNoticeForScope]);

  const clearPendingMedia = useCallback((id: string) => {
    composerStore.update(scopeKeyRef.current, entry => entry.sending ? entry : {
      ...entry,
      media: entry.media.filter(item => item.id !== id)
    });
  }, [composerStore]);

  const handleFileInputChange = (event: ChangeEvent<HTMLInputElement>) => {
    const files = Array.from(event.target.files ?? []);
    event.target.value = '';
    stageMediaFiles(files);
  };

  const handlePaste = (event: ClipboardEvent<HTMLTextAreaElement>) => {
    const files = Array.from(event.clipboardData?.items ?? [])
      .filter(item => item.kind === 'file' && /^(image|video|audio)\//.test(item.type))
      .map(item => item.getAsFile())
      .filter((file): file is File => file !== null);
    if (!files.length) return;
    event.preventDefault();
    stageMediaFiles(files);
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
    stageMediaFiles(Array.from(event.dataTransfer.files ?? []));
  };

  const readObstructed = Boolean(readBlocked || emojiOpen || searchOpen || profileModalOpen ||
    sharedMediaOpen || lightboxItem || menuOpen || confirmClear || confirmClearMedia);
  const reported = useRef(new Set<string>());
  useEffect(() => { reported.current.clear(); }, [scopeKey, peerOnline]);
  useEffect(() => {
    const thread = threadRef.current;
    if (!thread || !selfUserId || !onMessagesRead || readObstructed || historyStatus !== 'ready') return;
    const incoming = new Set(messages.filter(m => m.senderId === peerUserId && !m.system).map(m => m.id));
    const sent = reported.current;
    let timer: number;
    const check = () => {
      if (document.visibilityState !== 'visible' || !document.hasFocus()) return;
      const bounds = thread.getBoundingClientRect();
      const ids: string[] = [];
      for (const row of thread.querySelectorAll<HTMLElement>('[data-msg-id]')) {
        const id = row.dataset.msgId;
        if (!id || sent.has(id) || !incoming.has(id)) continue;
        const box = row.getBoundingClientRect();
        const visible = Math.min(box.bottom, bounds.bottom) - Math.max(box.top, bounds.top);
        if (visible > 0 && visible >= Math.min(box.height, bounds.height) * .6) ids.push(id);
      }
      if (!ids.length) return;
      ids.forEach(id => sent.add(id));
      void onMessagesRead({ senderId: selfUserId, recipientId: peerUserId, messageId: ids[0], readIds: ids })
        .catch(() => false).then(ok => { if (!ok) ids.forEach(id => sent.delete(id)); });
    };
    const schedule = () => { window.clearTimeout(timer); timer = window.setTimeout(check, 280); };
    const observer = new ResizeObserver(schedule);
    observer.observe(thread);
    thread.addEventListener('scroll', schedule);
    window.addEventListener('focus', schedule);
    document.addEventListener('visibilitychange', schedule);
    schedule();
    return () => {
      window.clearTimeout(timer);
      observer.disconnect();
      thread.removeEventListener('scroll', schedule);
      window.removeEventListener('focus', schedule);
      document.removeEventListener('visibilitychange', schedule);
    };
  }, [scopeKey, selfUserId, peerUserId, peerOnline, messages, historyStatus, readObstructed, onMessagesRead]);

  const reportLatestSeen = useCallback(() => {
    const thread = threadRef.current;
    const latest = messages.at(-1);
    if (!onLatestVisibleMessage || !latest || !thread || !canReportLatestDmViewport({
      ready: historyStatus === 'ready',
      hasNewer,
      obstructed: readObstructed,
      focused: document.hasFocus(),
      visibility: document.visibilityState,
      pixelsFromBottom: thread.scrollHeight - thread.scrollTop - thread.clientHeight
    })) return;
    onLatestVisibleMessage(conversationId, latest.id);
  }, [conversationId, messages, onLatestVisibleMessage, historyStatus, hasNewer, readObstructed]);

  useEffect(() => {
    const frame = window.requestAnimationFrame(reportLatestSeen);
    document.addEventListener('visibilitychange', reportLatestSeen);
    window.addEventListener('focus', reportLatestSeen);
    return () => {
      window.cancelAnimationFrame(frame);
      document.removeEventListener('visibilitychange', reportLatestSeen);
      window.removeEventListener('focus', reportLatestSeen);
    };
  }, [reportLatestSeen]);

  const handleThreadScroll = () => {
    const el = threadRef.current;
    if (!el) return;
    const distanceFromBottom = el.scrollHeight - el.scrollTop - el.clientHeight;
    stickToBottomRef.current = distanceFromBottom < 64;
    setShowScrollBottom(distanceFromBottom > 200);
    if (distanceFromBottom <= 16) reportLatestSeen();
  };

  const scrollToBottom = () => {
    const el = threadRef.current;
    if (!el) return;
    stickToBottomRef.current = true;
    setShowScrollBottom(false);
    el.scrollTo({ top: el.scrollHeight, behavior: preferredScroll(el) });
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    const originScope = scopeKeyRef.current;
    const originPeer = peerUserId;
    const snapshot = composerStore.get(originScope);
    const text = snapshot.draft.replace(/\r\n?/g, '\n').trim();
    if ((!text && !snapshot.media.length) || snapshot.sending) return;

    setSendingForScope(originScope, true);
    setAcceptedMediaCount(0);
    setEmojiOpen(false);
    setNoticeForScope(originScope, '');
    stickToBottomRef.current = true;

    const items = snapshot.media.length ? snapshot.media : [null];
    const firstSentAt = Date.now();
    let accepted = 0;
    try {
      await submitDmPrefix(
        items,
        // Do not start another local insert after leaving this conversation.
        () => mountedRef.current && scopeKeyRef.current === originScope,
        (mediaDraft, index) => onSendMessage(originPeer, index === 0 ? text : '', {
          ...(index === 0 && snapshot.reply ? { replyTo: snapshot.reply } : {}),
          ...(mediaDraft ? { mediaFile: mediaDraft.file } : {}),
          sentAt: firstSentAt + index
        }),
        (mediaDraft, index) => {
          accepted++;
          // This receipt lands in the same account/conversation store even after a route remount.
          composerStore.update(originScope, current =>
            acknowledgeDmComposerCommit(current, snapshot, mediaDraft?.id ?? null, index === 0));
          if (mountedRef.current && scopeKeyRef.current === originScope) setAcceptedMediaCount(accepted);
        }
      );
      if (accepted < items.length) {
        setNoticeForScope(originScope, snapshot.media.length
          ? `${accepted} de ${items.length} anexos salvos. Os restantes continuam aqui.`
          : 'Não foi possível salvar a mensagem neste dispositivo.');
      }
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Não foi possível salvar a mensagem.';
      setNoticeForScope(originScope, snapshot.media.length
        ? `${accepted} de ${items.length} anexos salvos. ${message}`
        : message);
    } finally {
      setSendingForScope(originScope, false);
      if (mountedRef.current && scopeKeyRef.current === originScope) {
        setAcceptedMediaCount(0);
        if (accepted) emitActivity(null, originPeer);
        window.requestAnimationFrame(() => {
          resizeTextarea(inputRef.current);
          inputRef.current?.focus();
        });
      }
    }
  };

  const handleInsertEmoji = useCallback((emoji: string) => {
    const el = inputRef.current;
    const current = draftRef.current;
    const start = Math.min(el?.selectionStart ?? current.length, current.length);
    const end = Math.min(el?.selectionEnd ?? current.length, current.length);
    const caret = start + emoji.length;
    const next = `${current.slice(0, start)}${emoji}${current.slice(end)}`;
    if (next.length > 4_000) return;
    commitDraft(next);
    if (!phone) setEmojiOpen(false);
    window.requestAnimationFrame(() => {
      const target = inputRef.current;
      if (!target) return;
      target.focus();
      target.setSelectionRange(caret, caret);
      resizeTextarea(target);
    });
  }, [commitDraft, phone, resizeTextarea]);

  const handleConfirmClear = async () => {
    if (clearingHistory) return;
    setConfirmClear(false);
    setMenuOpen(false);
    await onClearHistory(conversationId);
  };

  const handleConfirmClearMedia = async () => {
    if (!onClearConversationMedia || clearingMedia) return;
    setConfirmClearMedia(false);
    setMenuOpen(false);
    await onClearConversationMedia(conversationId);
  };

  const handleLoadOlderClick = useCallback(() => {
    if (!onLoadOlder || loadingOlder || !hasOlder) return;
    const el = threadRef.current;
    if (el) {
      scrollAnchorRef.current = {
        scrollHeight: el.scrollHeight,
        scrollTop: el.scrollTop
      };
    }
    stickToBottomRef.current = false;
    void onLoadOlder();
  }, [hasOlder, loadingOlder, onLoadOlder]);

  const handleJumpToLatestClick = useCallback(() => {
    stickToBottomRef.current = true;
    scrollAnchorRef.current = null;
    if (onJumpToLatest) {
      void onJumpToLatest();
    } else {
      scrollToBottom();
    }
  }, [onJumpToLatest]);

  const scrollToMessageById = useCallback((messageId: string, withHighlight = true): boolean => {
    const container = threadRef.current;
    if (!container) return false;
    const safeId = typeof CSS !== 'undefined' && typeof CSS.escape === 'function'
      ? CSS.escape(messageId)
      : messageId.replace(/"/g, '\\"');
    const target = container.querySelector<HTMLElement>(`[data-msg-id="${safeId}"]`);
    if (!target) return false;
    stickToBottomRef.current = false;
    target.scrollIntoView({ behavior: preferredScroll(target), block: 'center' });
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
    return true;
  }, []);

  const navigateToMessage = useCallback(async (messageId: string, withHighlight = true) => {
    if (scrollToMessageById(messageId, withHighlight)) {
      pendingJumpHighlightIdRef.current = null;
      return;
    }
    if (!onJumpToMessage) return;
    pendingJumpHighlightIdRef.current = messageId;
    scrollAnchorRef.current = null;
    stickToBottomRef.current = false;
    const found = await onJumpToMessage(messageId);
    if (!found && pendingJumpHighlightIdRef.current === messageId) {
      pendingJumpHighlightIdRef.current = null;
      setNoticeForScope(scopeKeyRef.current, 'Mensagem não encontrada no histórico local.');
    }
  }, [onJumpToMessage, scrollToMessageById, setNoticeForScope]);

  useEffect(() => {
    const pendingId = pendingJumpHighlightIdRef.current;
    if (!pendingId) return;
    if (messages.some(msg => msg.id === pendingId)) {
      const frame = window.requestAnimationFrame(() => {
        if (scrollToMessageById(pendingId, true)) {
          pendingJumpHighlightIdRef.current = null;
        }
      });
      return () => window.cancelAnimationFrame(frame);
    }
    return undefined;
  }, [messages, scrollToMessageById]);

  const hasReadyLocalMedia = useMemo(
    () => messages.some(msg => msg.media?.status === 'ready'),
    [messages]
  );

  // Real debounced full-DB search (results ordered newest-first).
  useEffect(() => {
    if (searchDebounceRef.current !== null) {
      window.clearTimeout(searchDebounceRef.current);
      searchDebounceRef.current = null;
    }
    const q = searchQuery.trim();
    if (!searchOpen || !q) {
      searchGuardRef.current.invalidate();
      setSearchResultIds([]);
      setSearchTotalMatches(0);
      setSearchHasMore(false);
      setSearchNextCursor(null);
      setSearchIndex(0);
      setSearchLoading(false);
      return undefined;
    }
    const targetScope = scopeKey;
    const requestScope = `${targetScope}::${q}`;
    const { token } = searchGuardRef.current.begin(requestScope);
    setSearchLoading(true);
    searchDebounceRef.current = window.setTimeout(() => {
      searchDebounceRef.current = null;
      void searchMessages(conversationId, q, { limit: 200 })
        .then(res => {
          if (!searchGuardRef.current.isCurrent(token, requestScope) || scopeKeyRef.current !== targetScope) return;
          setSearchResultIds(res.messages.map(m => m.id));
          setSearchTotalMatches(res.totalMatches);
          setSearchHasMore(res.hasMore);
          setSearchNextCursor(res.nextCursor);
          setSearchIndex(0);
        })
        .catch(() => {
          if (!searchGuardRef.current.isCurrent(token, requestScope) || scopeKeyRef.current !== targetScope) return;
          setSearchResultIds([]);
          setSearchTotalMatches(0);
          setSearchHasMore(false);
          setSearchNextCursor(null);
        })
        .finally(() => {
          if (searchGuardRef.current.isCurrent(token, requestScope) && scopeKeyRef.current === targetScope) {
            setSearchLoading(false);
          }
        });
    }, 180);
    return () => {
      if (searchDebounceRef.current !== null) {
        window.clearTimeout(searchDebounceRef.current);
        searchDebounceRef.current = null;
      }
    };
  }, [conversationId, scopeKey, searchOpen, searchQuery]);

  const searchMatchSet = useMemo(() => new Set(searchResultIds), [searchResultIds]);
  const activeSearchMsgId = searchResultIds.length > 0
    ? searchResultIds[Math.min(searchIndex, searchResultIds.length - 1)] ?? null
    : null;

  useEffect(() => {
    if (!searchOpen || !activeSearchMsgId) return;
    void navigateToMessage(activeSearchMsgId, true);
  }, [activeSearchMsgId, navigateToMessage, searchOpen]);

  const handleStepSearch = useCallback(async (direction: -1 | 1) => {
    // Results are newest-first: -1 ("Anterior" / older) advances index; +1 ("Próximo" / newer) decrements index.
    const total = searchTotalMatches || searchResultIds.length;
    if (total === 0) return;
    const nextIdx = direction === -1 ? searchIndex + 1 : searchIndex - 1;
    if (nextIdx >= searchResultIds.length && searchHasMore && searchNextCursor) {
      const q = searchQuery.trim();
      const targetScope = scopeKey;
      const requestScope = `${targetScope}::${q}`;
      const { token } = searchGuardRef.current.begin(requestScope);
      setSearchLoading(true);
      try {
        const more = await searchMessages(conversationId, q, {
          limit: 200,
          beforeSentAt: searchNextCursor.sentAt,
          beforeId: searchNextCursor.id
        });
        if (!searchGuardRef.current.isCurrent(token, requestScope) || scopeKeyRef.current !== targetScope) return;
        const moreIds = more.messages.map(m => m.id);
        setSearchResultIds(prev => {
          const seen = new Set(prev);
          return [...prev, ...moreIds.filter(id => !seen.has(id))];
        });
        setSearchTotalMatches(more.totalMatches);
        setSearchHasMore(more.hasMore);
        setSearchNextCursor(more.nextCursor);
        setSearchIndex(nextIdx);
      } finally {
        if (searchGuardRef.current.isCurrent(token, requestScope) && scopeKeyRef.current === targetScope) {
          setSearchLoading(false);
        }
      }
      return;
    }
    if (searchResultIds.length === 0) return;
    const wrapped = (nextIdx + searchResultIds.length) % searchResultIds.length;
    setSearchIndex(wrapped);
  }, [conversationId, scopeKey, searchHasMore, searchIndex, searchNextCursor, searchQuery, searchResultIds.length, searchTotalMatches]);

  const handleStartReply = useCallback((msg: LocalMessage) => {
    const previewText = msg.text.trim()
      ? msg.text.trim().replace(/\s+/g, ' ').slice(0, 120)
      : msg.media?.kind === 'video'
        ? '🎬 Vídeo'
        : msg.media?.kind === 'audio'
          ? '🎤 Áudio'
          : msg.media?.kind === 'image'
            ? msg.media.name === 'screenlink-sticker.webp' ? 'Figurinha' : '📷 Foto'
            : '';
    commitReplyTarget({
      id: msg.id,
      senderName: msg.senderId === selfUserId ? 'Você' : peerName,
      text: previewText
    });
    window.requestAnimationFrame(() => inputRef.current?.focus());
  }, [commitReplyTarget, peerName, selfUserId]);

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

  const canSend = Boolean((draft.trim() || pendingMedia.length) && !sending);
  const composerShowsSend = Boolean(draft.trim() || pendingMedia.length || sending);
  const composerIcon = composerShowsSend ? 'send' : 'microphone';

  return (
    <section
      className="sl-dm-pane sl-glass-chat"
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
            <div className="sl-dm-peer-meta sl-chat-title-arrival" key={scopeKey}>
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
              ref={menuButtonRef}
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
                    disabled={clearingMedia}
                    className={`sl-dm-menu-item ${confirmClearMedia ? 'is-confirming' : ''}`}
                    onClick={() => {
                      if (clearingMedia) return;
                      if (!confirmClearMedia) {
                        setConfirmClearMedia(true);
                        setConfirmClear(false);
                      } else {
                        void handleConfirmClearMedia();
                      }
                    }}
                  >
                    <Icon name="hardDrive" />
                    <span>
                      {clearingMedia
                        ? 'Apagando mídias...'
                        : confirmClearMedia
                          ? 'Confirmar exclusão?'
                          : 'Apagar mídias locais'}
                    </span>
                  </button>
                )}

                {messages.length > 0 && (
                  <button
                    type="button"
                    role="menuitem"
                    disabled={clearingHistory}
                    className={`sl-dm-menu-item is-danger ${confirmClear ? 'is-confirming' : ''}`}
                    onClick={() => {
                      if (clearingHistory) return;
                      if (!confirmClear) {
                        setConfirmClear(true);
                        setConfirmClearMedia(false);
                      } else {
                        void handleConfirmClear();
                      }
                    }}
                  >
                    <Icon name="trash" />
                    <span>
                      {clearingHistory
                        ? 'Limpando conversa...'
                        : confirmClear
                          ? 'Confirmar limpeza?'
                          : 'Limpar conversa'}
                    </span>
                  </button>
                )}
              </div>
            )}
          </div>
        </div>
      </header>

      <div className="sl-dm-thread-wrap">
        {searchOpen && (
          <div className="sl-dm-search-bar sl-chat-inline-arrival" role="search" aria-label="Buscar mensagens na conversa">
            <Icon name="search" />
            <input
              ref={searchInputRef}
              type="search"
              value={searchQuery}
              onChange={event => setSearchQuery(event.target.value)}
              onKeyDown={event => {
                if (event.key === 'Enter') {
                  event.preventDefault();
                  void handleStepSearch(event.shiftKey ? 1 : -1);
                }
              }}
              placeholder="Buscar em todo o histórico…"
              aria-label="Buscar mensagens"
              autoComplete="off"
              spellCheck={false}
            />
            {searchQuery.trim() && (
              <span className="sl-dm-search-count" aria-live="polite">
                {searchLoading
                  ? '…'
                  : searchTotalMatches > 0
                    ? `${Math.min(searchIndex, Math.max(0, searchResultIds.length - 1)) + 1} / ${searchTotalMatches}`
                    : '0'}
              </span>
            )}
            <button
              type="button"
              className="sl-dm-search-nav"
              disabled={searchTotalMatches === 0 || searchLoading}
              onClick={() => void handleStepSearch(-1)}
              aria-label="Resultado anterior"
              title="Mais antigo"
            >
              <Icon name="chevronUp" />
            </button>
            <button
              type="button"
              className="sl-dm-search-nav"
              disabled={searchTotalMatches === 0 || searchLoading}
              onClick={() => void handleStepSearch(1)}
              aria-label="Próximo resultado"
              title="Mais recente"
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
                setSearchResultIds([]);
                setSearchTotalMatches(0);
                setSearchHasMore(false);
                setSearchNextCursor(null);
                setSearchLoading(false);
                searchGuardRef.current.invalidate();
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
            historyStatus === 'loading' ? (
              <div className="sl-dm-empty sl-chat-state is-loading" role="status" aria-live="polite">
                <p>Carregando histórico local...</p>
              </div>
            ) : historyStatus === 'error' ? (
              <div className="sl-dm-empty sl-dm-empty-error sl-chat-state" role="alert">
                <p>{historyError || 'Não foi possível carregar o histórico local.'}</p>
                {onRetryLoadHistory && (
                  <button type="button" className="sl-dm-retry-btn" onClick={onRetryLoadHistory}>
                    <Icon name="refresh" />
                    <span>Tentar novamente</span>
                  </button>
                )}
              </div>
            ) : (
              <div className="sl-dm-empty sl-chat-state">
                <p>Nenhuma mensagem ainda · Salvo apenas neste dispositivo</p>
              </div>
            )
          ) : (
            <>
              {hasOlder && onLoadOlder && (
                <div className="sl-dm-load-older-wrap">
                  <button
                    type="button"
                    className="sl-dm-load-older-btn"
                    disabled={loadingOlder}
                    onClick={handleLoadOlderClick}
                  >
                    {loadingOlder ? 'Carregando mensagens anteriores…' : 'Carregar mensagens anteriores'}
                  </button>
                </div>
              )}
              {groupedMessages.map(({ msg, own, firstInGroup, lastInGroup, showDateSeparator, dateLabel }) => {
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
                      className={`sl-dm-row ${own ? 'is-own' : 'is-peer'} ${firstInGroup ? 'is-first' : ''} ${lastInGroup ? 'is-last' : ''}`}
                    >
                      <div className="sl-dm-bubble-stack">
                        <div className="sl-dm-bubble-line">
                          <div
                            className={`sl-dm-bubble ${own ? 'is-own' : 'is-peer'} ${
                              isAudioMedia
                                ? 'is-audio-bubble'
                                : mediaOnly
                                  ? msg.media?.name === 'screenlink-sticker.webp' ? 'is-media-only is-sticker' : 'is-media-only'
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
                                  aria-pressed={reactedBySelf}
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
            })}
            </>
          )}
        </div>

        {hasNewer ? (
          <button
            type="button"
            className="sl-dm-latest-pill"
            onClick={handleJumpToLatestClick}
          >
            <Icon name="arrowDown" />
            <span>Voltar às mais recentes</span>
          </button>
        ) : (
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
        )}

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
          <div className="sl-dm-notice" role="alert" key={mediaNotice}>
            <span>{mediaNotice}</span>
            <button type="button" onClick={() => setNoticeForScope(scopeKeyRef.current, '')} aria-label="Fechar aviso">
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
              onClick={() => commitReplyTarget(null)}
              aria-label="Cancelar resposta"
            >
              <Icon name="x" />
            </button>
          </div>
        )}

        {pendingMedia.length > 0 && (
          <div className="sl-dm-pending-media-list">
            {pendingMedia.map(item => (
              <div className="sl-dm-pending-media" key={item.id}>
                <div className={`sl-dm-pending-thumb ${item.kind === 'audio' ? 'is-audio' : ''}`}>
                  {item.kind === 'image' ? (
                    <img src={item.previewUrl} alt={item.name} />
                  ) : item.kind === 'video' ? (
                    <video src={item.previewUrl} muted playsInline preload="metadata" />
                  ) : (
                    <span className="sl-dm-pending-audio-icon" aria-hidden="true">
                      <Icon name="microphone" />
                    </span>
                  )}
                  {item.kind === 'video' && (
                    <span className="sl-dm-pending-play" aria-hidden="true">
                      <Icon name="play" />
                    </span>
                  )}
                </div>
                <div className="sl-dm-pending-meta">
                  <strong>{item.name}</strong>
                  <small>
                    {item.sizeLabel || (item.kind === 'video' ? 'Vídeo' : item.kind === 'audio' ? 'Áudio' : 'Foto')}
                  </small>
                </div>
                <button
                  type="button"
                  className="sl-dm-bar-close"
                  onClick={() => clearPendingMedia(item.id)}
                  disabled={sending}
                  aria-label="Remover mídia"
                >
                  <Icon name="x" />
                </button>
              </div>
            ))}
          </div>
        )}
        {sending && (pendingMedia.length > 0 || acceptedMediaCount > 0) && (
          <p className="sl-dm-pending-status" role="status">
            {acceptedMediaCount} de {acceptedMediaCount + pendingMedia.length} anexos salvos
          </p>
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
              <time ref={recordingTimeRef} className="sl-dm-rec-timer" aria-live="off">{formatMediaDuration(0)}</time>
              <div ref={recordingBarsRef} className="sl-dm-rec-bars" aria-hidden="true">
                {RECORD_METER_BARS.map(idx => <span key={idx} />)}
              </div>
              {activeMicLabel && (
                <span className="sl-dm-rec-mic" title={activeMicLabel}>
                  {activeMicLabel}
                </span>
              )}
            </div>

            <button
              type="button"
              className="sl-dm-send-btn"
              ref={recordingFinishRef}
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
              multiple
              accept="image/*,video/*,audio/*"
              hidden
              onChange={handleFileInputChange}
            />
            <button
              type="button"
              className="sl-dm-emoji-btn"
              onClick={() => fileInputRef.current?.click()}
              disabled={sending || pendingMedia.length >= MAX_DM_ATTACHMENT_ITEMS}
              aria-label="Anexar foto, vídeo ou áudio"
              title="Foto, vídeo ou áudio"
            >
              <Icon name="image" />
            </button>

            <div
              className="sl-dm-emoji-anchor"
              ref={emojiAnchorRef}
              onKeyDown={event => {
                if (!emojiOpen || event.key !== 'Escape') return;
                event.preventDefault();
                event.stopPropagation();
                setEmojiOpen(false);
                emojiButtonRef.current?.focus({ preventScroll: true });
              }}
            >
              <button
                type="button"
                className={`sl-dm-emoji-btn ${emojiOpen ? 'is-open' : ''}`}
                ref={emojiButtonRef}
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
                      owner={selfUserId || undefined}
                      onSticker={async file => {
                        const sent = await onSendMessage(peerUserId, '', { mediaFile: file, sticker: true });
                        if (sent) setEmojiOpen(false);
                        return sent;
                      }}
                    />
                  </Suspense>
                </div>
              )}
            </div>

            <textarea
              ref={inputRef}
              rows={1}
              value={draft}
              placeholder={pendingMedia.length ? 'Legenda (opcional)' : 'Mensagem'}
              aria-label={pendingMedia.length ? 'Legenda opcional' : 'Mensagem'}
              enterKeyHint={phone ? 'enter' : 'send'}
              maxLength={4000}
              onPaste={handlePaste}
              onChange={event => {
                const val = event.target.value;
                commitDraft(val);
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

            <button
              ref={composerActionRef}
              type={composerShowsSend ? 'submit' : 'button'}
              className={composerShowsSend ? 'sl-dm-send-btn sl-chat-action-slot' : 'sl-dm-mic-btn sl-chat-action-slot'}
              disabled={composerShowsSend ? !canSend : sending}
              onClick={composerShowsSend ? undefined : () => void startRecording()}
              aria-label={composerShowsSend ? 'Enviar mensagem' : 'Gravar áudio'}
              title={composerShowsSend ? undefined : 'Gravar mensagem de voz'}
            >
              <span key={composerIcon} className="sl-chat-action-glyph" aria-hidden="true">
                <Icon name={composerIcon} />
              </span>
            </button>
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
        conversationId={conversationId}
        messages={messages}
        onClose={() => setSharedMediaOpen(false)}
        onOpenLightbox={setLightboxItem}
        onRequestMedia={onRequestMedia}
        onJumpToMessage={id => void navigateToMessage(id, true)}
      />

      <MediaLightbox item={lightboxItem} onClose={() => setLightboxItem(null)} />
    </section>
  );
});
