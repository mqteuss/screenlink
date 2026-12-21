import { lazy, memo, Suspense, useCallback, useEffect, useId, useLayoutEffect, useMemo, useRef, useState, type AnimationEvent as ReactAnimationEvent, type FormEvent, type MouseEvent as ReactMouseEvent, type PointerEvent as ReactPointerEvent, type TouchEvent as ReactTouchEvent } from 'react';
import { appIsForeground, claimIncomingAlert, clearSystemAlerts, freshIncoming, freshInvite, showSystemAlert, type IncomingAlertKind } from './incomingAlerts';
import { playInterfaceSound as playCallSound, setInterfaceSoundOutputDevice, unlockInterfaceSounds, type InterfaceSoundName } from './callSounds';
import type { NoiseSuppressorPipeline } from './audioNoiseSuppression';
import { canStartRoom, isConfirmedInviteJoin, isTerminalRoomFailure, RoomConnectionWindow, type IncomingInviteJoin, isCurrentPeerAnswer, shouldWaitForPeerAnswer, PEER_OFFER_ANSWER_MS, remotePeerInstanceChanged } from './roomConnectionPolicy';
import { createPrivateRoom, parseInvite, signalUrl, type IceServerConfig, type Invite, type RoomParticipant, type RoomProfile, type SessionDescription } from './protocol';
import { loadStoredProfile, prepareAvatar, saveStoredProfile, type DesktopDisplaySource, type DesktopUpdateState } from './profileStore';
import { BrandMark, Icon, MotionIcon } from './components/Icons';
import { AVATARS, Avatar, normalizeAvatar } from './components/Avatar';
import { FriendsPanel, IncomingInviteBanner } from './components/FriendsPanel';
import { LobbyStage } from './components/LobbyStage';
import { DirectChatPane, type SendDmOptions } from './components/DirectChatPane';
import { prepareSticker, roomStickerIndex } from './chatStickers';
import { createDmComposerStore } from './dmComposerState';
import { KeyboardShortcutsDialog } from './components/KeyboardShortcutsDialog';
import { useOverlayKeyboard } from './components/useOverlayKeyboard';
import { preferredScroll } from './liquidMotion';
import './liquid-room-overlays.css';
import { MessagingSidebar, type ActiveAppView, type MergedConversationItem } from './components/MessagingSidebar';
import { HomeNavigation } from './components/HomeNavigation';
import { SettingsModal, type SettingsTab } from './components/SettingsModal';
import { TopBar, type DrawerTab } from './components/TopBar';
import { InlineDeviceSelector, MotionSwitch, MotionText, motionMilliseconds, reducedInterfaceMotion } from './components/UiControls';
import {
  createAsyncRequestGuard,
  evaluateScreenDeliveryState,
  makeDmScopeKey,
  type DmLoadStatus,
  type ScreenDeliveryState
} from './dmStateGuards';
import {
  clearConversation,
  clearLocalConversationMedia,
  deleteLocalMessage,
  dmConversationId,
  getMessages,
  getMessagesAround,
  getMessagesPage,
  listConversations,
  markRead,
  applyReadReceipt,
  readLocalMediaBytes,
  roomConversationId,
  saveLocalMedia,
  saveMessage,
  toggleMessageReaction,
  updateDelivery,
  updateMessageMedia,
  upsertConversation,
  type LocalConversation,
  type LocalMediaAttachment,
  type LocalMessage,
  type LocalMessageDelivery,
  type LocalReactionsMap,
  type LocalReplyPreview,
  type MessageCursor
} from './localMessageStore';
import { compareMessagesAsc } from './messageQueryHelpers';
import { resolveDesktopShortcutAction } from './desktopShortcuts';
import {
  assembleMediaChunks,
  MEDIA_CHUNK_BYTES,
  MEDIA_CHUNK_PACING_MS,
  prepareAudioFileForSend,
  prepareAudioForSend,
  preparePhotoForSend,
  prepareVideoForSend,
  sliceMediaIntoChunks
} from './mediaHelpers';
import {
  decryptMediaBytes,
  decryptRelayEnvelope,
  encryptMediaBytes,
  encryptRelayEnvelope,
  getOrCreateLocalE2eeDevice,
  type E2eeEnvelope,
  type E2eeLocalDevice
} from './e2eeCrypto';
import {
  acceptFriendRequest,
  deleteEncryptedMediaRelay,
  deleteRelayRowByMessageId,
  deleteRelayRowsByIds,
  downloadEncryptedMediaRelay,
  enqueueEncryptedRelayRows,
  ensureOwnProfile,
  fetchFriendsSnapshot,
  fetchPendingRelayRows,
  fetchRecipientE2eeDevices,
  registerE2eeDevice,
  removeFriendship,
  respondToRoomInvite,
  sanitizeIncomingAvatarPayload,
  sanitizeIncomingDmPayload,
  sanitizeIncomingReactionPayload,
  sendDirectAvatarBroadcast,
  sendDirectAvatarRequest,
  sendDirectMediaChunk,
  sendDirectMediaRequest,
  sendDirectMessageAck,
  sendDirectMessageBroadcast,
  sendDirectReaction,
  sendDirectRoomInvite,
  sendDirectTyping,
  sendFriendRequestByUsername,
  signInAccount,
  signOutAccount,
  signUpAccount,
  subscribeDirectMessages,
  subscribeFriendsRealtime,
  subscribeRelayQueueInserts,
  supabase,
  syncCloudProfile,
  touchPresenceHeartbeat,
  uploadEncryptedMediaRelay,
  type CloudProfile,
  type EphemeralDmActivity,
  type EphemeralDmAvatarPayload,
  type EphemeralDmPayload,
  type EphemeralDmReactionPayload,
  type EphemeralMediaMeta,
  type FriendsSnapshot,
  type IncomingRoomInvite
} from './supabaseClient';
import { ChatComposer, type ChatComposerHandle } from './components/ChatComposer';
import {
  ADAPTIVE_NETWORK_PROFILES,
  MAX_BITRATE_MBPS,
  MIN_BITRATE_MBPS,
  SCREEN_AUDIO_BITRATE_BPS,
  SCREEN_AUDIO_CONSTRAINTS,
  VIDEO_PRESETS,
  adaptiveTargetBitrateMbps,
  enhanceScreenMediaSdp,
  extractPeerNetworkMetrics,
  updateAdaptiveNetworkLevel,
  type FrameRate,
  type PeerNetworkMetrics,
  type PeerNetworkSnapshot,
  type Resolution
} from './screenNetworkControl';

const EmojiPicker = lazy(() => import('./components/EmojiPicker'));
const OnboardingDialog = lazy(() => import('./components/OnboardingDialog'));

const CHAT_TIME_FORMAT = new Intl.DateTimeFormat('pt-BR', { hour: '2-digit', minute: '2-digit' });

type RoomMode = 'landing' | 'connecting' | 'connected' | 'error';
type Session = { invite: Invite; joinCode?: string; joinByCode?: boolean; ownerKey?: string; participantId?: string; resumeToken?: string; maxParticipants?: number };
type RoomEntry = { kind: 'invite'; invite: Invite } | { kind: 'code'; code: string };
type ChatDelivery = 'pending' | 'sent' | 'delivered' | 'failed';
type ChatMessage = { id: string; senderId: string; senderName: string; text: string; sentAt: number; system?: boolean; delivery?: ChatDelivery };
type ChatWireMessage = Pick<ChatMessage, 'id' | 'senderId' | 'senderName' | 'text' | 'sentAt'>;
type ChatChannelPayload =
  | { type: 'chat-message'; message: ChatWireMessage }
  | { type: 'chat-ack'; messageId: string }
  | { type: 'chat-history'; messages: ChatWireMessage[] };
type ChatAppearance = { ownBubble: string; otherBubble: string; nameColor: string };
type PendingChatMessage = { message: ChatMessage; awaiting: Set<string>; attempts: number; firstAttemptAt: number; lastAttemptAt: number; fallbackAccepted: boolean };
type AudioSettings = { inputDeviceId: string; outputDeviceId: string; inputVolume: number; outputVolume: number; echoCancellation: boolean; noiseSuppression: boolean; autoGainControl: boolean };
type VoiceSettingKey = 'echoCancellation' | 'noiseSuppression' | 'autoGainControl';
type VoiceSettingSupport = Record<VoiceSettingKey, boolean>;
type RuntimeConfig = { viewerOrigin?: string; mode?: string; turnEnabled?: boolean };
type ScreenWakeLock = { released: boolean; release: () => Promise<void>; addEventListener: (type: 'release', listener: () => void, options?: AddEventListenerOptions) => void };
type SheetDragSession = {
  element: HTMLElement;
  scroller: HTMLElement | null;
  touchId: number;
  startX: number;
  startY: number;
  lastY: number;
  lastTime: number;
  offset: number;
  velocity: number;
  dragging: boolean;
  horizontal: boolean;
  frame: number | null;
};

type PeerRecord = {
  id: string;
  pc: RTCPeerConnection;
  queuedCandidates: RTCIceCandidateInit[];
  callAudioSender: RTCRtpSender | null;
  screenVideoSender: RTCRtpSender | null;
  screenAudioSender: RTCRtpSender | null;
  callAudioReceiver: RTCRtpReceiver | null;
  screenVideoReceiver: RTCRtpReceiver | null;
  screenAudioReceiver: RTCRtpReceiver | null;
  chatChannel: RTCDataChannel | null;
  callAudio: HTMLAudioElement | null;
  screenAudio: HTMLAudioElement | null;
  screenStream: MediaStream;
  recoveryTimer: number | null;
  syncMediaTimer: number | null;
  recoveryAttempts: number;
  recoveryExhausted: boolean;
  replaceCurrentInstance: () => PeerRecord | null;
  offerTimer: number | null;
  offerSentAt: number | null;
  offerSocket: WebSocket | null;
  answerSentAt: number | null;
  everConnected: boolean;
  signalWork: Promise<void>;
  networkLevel: number;
  poorNetworkSamples: number;
  healthyNetworkSamples: number;
  lastNetworkSnapshot: PeerNetworkSnapshot | null;
  configuredPeerCount: number;
  polite: boolean;
};

type RoomMessage =
  | { type: 'room-ready'; roomId: string; joinCode: string; invite: Invite; peerId?: string; selfId: string; leaderId: string; resumeToken?: string; maxParticipants?: number; iceServers: IceServerConfig[]; participants: RoomParticipant[]; resumed?: boolean }
  | { type: 'participant-joined'; participant: RoomParticipant }
  | { type: 'participant-left'; peerId: string }
  | { type: 'participant-state'; participant: RoomParticipant }
  | { type: 'leader-changed'; leaderId: string; reclaimed?: boolean }
  | { type: 'peer-signal'; fromId: string; kind: 'offer'; sdp: SessionDescription }
  | { type: 'peer-signal'; fromId: string; kind: 'answer'; sdp: SessionDescription }
  | { type: 'peer-signal'; fromId: string; kind: 'ice-candidate'; candidate: RTCIceCandidateInit }
  | { type: 'chat-fallback'; message: ChatMessage }
  | { type: 'chat-ack'; fromId: string; messageId: string }
  | { type: 'room-closed' }
  | { type: 'pong'; at: number }
  | { type: 'error'; code: string; message: string };

const OWNER_ROOM_KEY = 'screenlink-owner-room-v2';
const PROFILE_KEY = 'screenlink-room-profile-v2';
const INTERFACE_SOUNDS_KEY = 'screenlink-interface-sounds-v1';
const INTERFACE_MOTION_KEY = 'screenlink-interface-motion-v1';
const VIDEO_SETTINGS_KEY = 'screenlink-video-settings-v1';
const AUDIO_SETTINGS_KEY = 'screenlink-audio-settings-v1';
const ONBOARDING_KEY = 'screenlink-onboarding-v1';
const CHAT_APPEARANCE_KEY = 'screenlink-chat-appearance-v2';
const CHAT_OWN_IDS_PREFIX = 'screenlink-chat-own:';
const PEER_KEY_PREFIX = 'screenlink-room-peer:';
const COMPACT_LAYOUT_QUERY = '(max-width: 900px)';
const SIDEBAR_DESKTOP_QUERY = '(min-width: 1024px)';
const WIDE_DESKTOP_QUERY = '(min-width: 1200px)';
const PHONE_LAYOUT_QUERY = '(max-width: 760px), (pointer: coarse) and (max-width: 980px)';
const MOBILE_DEVICE_QUERY = '(pointer: coarse) and (max-width: 980px)';
const WINDOWS_INSTALLER_URL = 'https://github.com/mqteuss/screenlink/releases/latest/download/ScreenLink-Setup-x64.exe';
const ANDROID_APK_URL = 'https://github.com/mqteuss/screenlink/releases/latest/download/ScreenLink-Android.apk';
const INVALID_ROOM_ENTRY_ERROR = 'Cole um código ou link de sala válido.';
const CHAT_LIMIT = 160;
const CHAT_CHANNEL_PAYLOAD_LIMIT = 64_000;
const CHAT_HISTORY_PAYLOAD_LIMIT = 48_000;
const CHAT_BUFFER_LIMIT = 512_000;
const MAX_PEER_ICE_RESTARTS = 3;
const INITIAL_RESPONDER_GRACE_MS = PEER_OFFER_ANSWER_MS + 1_000;
const PEER_RECOVERY_EXHAUSTED = 'A conexão P2P não foi retomada. Tente reconectar sem sair da sala.';
const CHAT_RETRY_INTERVAL_MS = 1_750;
const CHAT_FAILURE_TIMEOUT_MS = 12_000;

const DEFAULT_CHAT_APPEARANCE: ChatAppearance = { ownBubble: '#303030', otherBubble: '#212121', nameColor: '#ffffff' };
const RESOLUTIONS: Resolution[] = [360, 480, 720, 1080];
const FRAME_RATES: FrameRate[] = [15, 30, 45, 60];
const PARTICIPANT_LIMITS = [2, 3, 4, 5, 6, 7, 8];
const VOICE_SETTING_KEYS: VoiceSettingKey[] = ['noiseSuppression', 'echoCancellation', 'autoGainControl'];
const VOICE_SETTING_DETAILS: Record<VoiceSettingKey, { label: string; description: string }> = {
  noiseSuppression: { label: 'Isolamento de voz', description: 'Reduz ruídos ao redor' },
  echoCancellation: { label: 'Controle de eco', description: 'Evita retorno nos alto-falantes' },
  autoGainControl: { label: 'Ganho automático', description: 'Equilibra o volume da sua voz' }
};

type WebStorageName = 'localStorage' | 'sessionStorage';

function readStorage(storageName: WebStorageName, key: string) {
  try {
    return window[storageName].getItem(key);
  } catch {
    return null;
  }
}
function writeStorage(storageName: WebStorageName, key: string, value: string) {
  try {
    window[storageName].setItem(key, value);
    return true;
  } catch {
    return false;
  }
}

const EMPTY_DM_MESSAGES: LocalMessage[] = [];
const DM_PAGE_SIZE = 100;
const DM_AROUND_WINDOW = 40;

type ActiveDmState = {
  scopeKey: string | null;
  status: DmLoadStatus;
  error: string;
  messages: LocalMessage[];
  hasOlder: boolean;
  olderCursor: MessageCursor | null;
  hasNewer: boolean;
  newerCursor: MessageCursor | null;
  loadingOlder: boolean;
};

const EMPTY_ACTIVE_DM_STATE: ActiveDmState = {
  scopeKey: null,
  status: 'idle',
  error: '',
  messages: EMPTY_DM_MESSAGES,
  hasOlder: false,
  olderCursor: null,
  hasNewer: false,
  newerCursor: null,
  loadingOlder: false
};
const IDLE_SCREEN_DELIVERY: ScreenDeliveryState = evaluateScreenDeliveryState({
  capturing: false,
  hasSourceAudio: false,
  connectedPeerIds: [],
  failedVideoPeerIds: [],
  failedAudioPeerIds: []
});

function removeStorage(storageName: WebStorageName, key: string) {
  try {
    window[storageName].removeItem(key);
  } catch {
    // A chamada continua mesmo quando o navegador bloqueia armazenamento local.
  }
}

function loadPeerResumeCredential(identifier: string) {
  const stored = readStorage('sessionStorage', `${PEER_KEY_PREFIX}${identifier}`);
  if (!stored) return null;
  try {
    const parsed = JSON.parse(stored) as { participantId?: unknown; resumeToken?: unknown };
    const participantId = typeof parsed.participantId === 'string' ? parsed.participantId : '';
    const resumeToken = typeof parsed.resumeToken === 'string' ? parsed.resumeToken : '';
    return participantId ? { participantId, resumeToken } : null;
  } catch {
    // Compatibilidade com versões que armazenavam apenas o UUID do participante.
    return { participantId: stored, resumeToken: '' };
  }
}

function savePeerResumeCredential(roomId: string, participantId: string, resumeToken = '') {
  writeStorage('sessionStorage', `${PEER_KEY_PREFIX}${roomId}`, JSON.stringify({ participantId, resumeToken }));
}

function normalizeChatColor(value: unknown, fallback: string) {
  return typeof value === 'string' && /^#[0-9a-f]{6}$/i.test(value) ? value.toLowerCase() : fallback;
}

function loadChatAppearance(): ChatAppearance {
  try {
    const stored = JSON.parse(readStorage('localStorage', CHAT_APPEARANCE_KEY) || '{}') as Partial<ChatAppearance>;
    return {
      ownBubble: normalizeChatColor(stored.ownBubble, DEFAULT_CHAT_APPEARANCE.ownBubble),
      otherBubble: normalizeChatColor(stored.otherBubble, DEFAULT_CHAT_APPEARANCE.otherBubble),
      nameColor: normalizeChatColor(stored.nameColor, DEFAULT_CHAT_APPEARANCE.nameColor)
    };
  } catch {
    return DEFAULT_CHAT_APPEARANCE;
  }
}

function loadMotionPreference() {
  const stored = readStorage('localStorage', INTERFACE_MOTION_KEY);
  if (stored === 'true' || stored === 'false') return stored === 'true';
  return !window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

type StoredVideoSettings = {
  automaticQuality: boolean;
  resolution: Resolution;
  fps: FrameRate;
  adaptiveBitrate: boolean;
  bitrateMbps: number;
  maxParticipants: number;
};

function loadVideoSettings(): StoredVideoSettings {
  const defaults: StoredVideoSettings = {
    automaticQuality: true,
    resolution: 720,
    fps: 30,
    adaptiveBitrate: true,
    bitrateMbps: 4,
    maxParticipants: 8
  };
  try {
    const stored = JSON.parse(readStorage('localStorage', VIDEO_SETTINGS_KEY) || '{}') as Partial<StoredVideoSettings>;
    const resolution = RESOLUTIONS.includes(stored.resolution as Resolution) ? (stored.resolution as Resolution) : defaults.resolution;
    const fps = FRAME_RATES.includes(stored.fps as FrameRate) ? (stored.fps as FrameRate) : defaults.fps;
    const maxParticipants = PARTICIPANT_LIMITS.includes(Number(stored.maxParticipants))
      ? Number(stored.maxParticipants)
      : defaults.maxParticipants;
    const rawBitrate = Number(stored.bitrateMbps);
    const bitrateMbps = Number.isFinite(rawBitrate)
      ? Math.min(MAX_BITRATE_MBPS, Math.max(MIN_BITRATE_MBPS, Math.round(rawBitrate * 2) / 2))
      : defaults.bitrateMbps;
    return {
      automaticQuality: typeof stored.automaticQuality === 'boolean' ? stored.automaticQuality : defaults.automaticQuality,
      resolution,
      fps,
      adaptiveBitrate: typeof stored.adaptiveBitrate === 'boolean' ? stored.adaptiveBitrate : defaults.adaptiveBitrate,
      bitrateMbps,
      maxParticipants
    };
  } catch {
    return defaults;
  }
}

function loadAudioSettings(support: VoiceSettingSupport): AudioSettings {
  const defaults: AudioSettings = {
    inputDeviceId: '',
    outputDeviceId: '',
    inputVolume: 100,
    outputVolume: 100,
    echoCancellation: support.echoCancellation,
    noiseSuppression: support.noiseSuppression,
    autoGainControl: support.autoGainControl
  };
  try {
    const stored = JSON.parse(readStorage('localStorage', AUDIO_SETTINGS_KEY) || '{}') as Partial<AudioSettings>;
    const rawIn = Number(stored.inputVolume);
    const rawOut = Number(stored.outputVolume);
    return {
      inputDeviceId: typeof stored.inputDeviceId === 'string' ? stored.inputDeviceId.slice(0, 256) : '',
      outputDeviceId: typeof stored.outputDeviceId === 'string' ? stored.outputDeviceId.slice(0, 256) : '',
      inputVolume: Number.isFinite(rawIn) ? Math.min(150, Math.max(0, Math.round(rawIn))) : defaults.inputVolume,
      outputVolume: Number.isFinite(rawOut) ? Math.min(100, Math.max(0, Math.round(rawOut))) : defaults.outputVolume,
      echoCancellation: support.echoCancellation && typeof stored.echoCancellation === 'boolean' ? stored.echoCancellation : defaults.echoCancellation,
      noiseSuppression: support.noiseSuppression && typeof stored.noiseSuppression === 'boolean' ? stored.noiseSuppression : defaults.noiseSuppression,
      autoGainControl: support.autoGainControl && typeof stored.autoGainControl === 'boolean' ? stored.autoGainControl : defaults.autoGainControl
    };
  } catch {
    return defaults;
  }
}

const ChatDeliveryIndicator = memo(function ChatDeliveryIndicator({ delivery, onRetry }: { delivery: ChatDelivery; onRetry: () => void }) {
  if (delivery === 'failed') {
    return (
      <button className="chat-delivery is-failed" type="button" onClick={onRetry} aria-label="Falha no envio. Tentar novamente" title="Falha no envio · tentar novamente">
        <svg viewBox="0 0 16 16" aria-hidden="true"><circle cx="8" cy="8" r="6.25" /><path d="M8 4.5v4.25M8 11.35h.01" /></svg>
      </button>
    );
  }

  const label = delivery === 'pending' ? 'Enviando' : delivery === 'delivered' ? 'Entregue' : 'Enviada';
  return (
    <span className={`chat-delivery is-${delivery}`} role="status" aria-label={label} title={label}>
      {delivery === 'pending' ? (
        <svg className="chat-delivery-clock" viewBox="0 0 16 16" aria-hidden="true"><circle cx="8" cy="8" r="5.75" /><path d="M8 4.8v3.55l2.35 1.4" /></svg>
      ) : (
        <svg className="chat-delivery-ticks" viewBox="0 0 19 13" aria-hidden="true">
          {delivery === 'delivered' && <path d="m1.5 7 3 3L10.8 3.7" />}
          <path d={delivery === 'delivered' ? 'm6.3 7 3 3 7.2-7.2' : 'm2.2 7 3 3 7.2-7.2'} />
        </svg>
      )}
    </span>
  );
});

const ChatMessageItem = memo(function ChatMessageItem({
  message,
  own,
  onRetry
}: {
  message: ChatMessage;
  own: boolean;
  onRetry: (messageId: string) => void;
}) {
  if (message.system) return <p className="chat-system">{message.text}</p>;
  return (
    <article className={`chat-message ${own ? 'is-own' : ''}`}>
      <div className="chat-bubble">
        {!own && <strong className="chat-message-sender">{message.senderName}</strong>}
        <p>
          <span className="chat-message-copy">{renderChatText(message.text)}</span>
          <span className="chat-message-meta">
            <time dateTime={new Date(message.sentAt).toISOString()}>{CHAT_TIME_FORMAT.format(message.sentAt)}</time>
            {own && message.delivery && <ChatDeliveryIndicator delivery={message.delivery} onRetry={() => onRetry(message.id)} />}
          </span>
        </p>
      </div>
    </article>
  );
});

function normalizeName(value: string) {
  return value.replace(/[\u0000-\u001f\u007f]/g, '').trim().slice(0, 28) || 'Você';
}

function normalizeChatText(value: unknown) {
  return typeof value === 'string'
    ? value.replace(/\r\n?/g, '\n').replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/g, '').trim().slice(0, 1_000)
    : '';
}

function normalizeChatId(value: unknown) {
  const id = typeof value === 'string' ? value.slice(0, 200) : '';
  return /^[a-z0-9._:-]{1,200}$/i.test(id) ? id : '';
}

function loadOwnChatMessageIds(roomId: string) {
  try {
    const stored = JSON.parse(readStorage('sessionStorage', `${CHAT_OWN_IDS_PREFIX}${roomId}`) || '[]') as unknown;
    if (!Array.isArray(stored)) return new Set<string>();
    return new Set(stored.slice(-CHAT_LIMIT).map(normalizeChatId).filter(Boolean));
  } catch {
    return new Set<string>();
  }
}

function saveOwnChatMessageIds(roomId: string, ids: Set<string>) {
  writeStorage('sessionStorage', `${CHAT_OWN_IDS_PREFIX}${roomId}`, JSON.stringify([...ids].slice(-CHAT_LIMIT)));
}

function normalizeChatTimestamp(value: unknown) {
  const timestamp = Number(value);
  const now = Date.now();
  return Number.isFinite(timestamp) && timestamp > 0 && Math.abs(timestamp - now) <= 86_400_000 ? timestamp : now;
}

function normalizeChatWireMessage(value: unknown, sender?: { id: string; name: string }): ChatMessage | null {
  if (!value || typeof value !== 'object') return null;
  const incoming = value as Partial<ChatWireMessage>;
  const id = normalizeChatId(incoming.id);
  const text = normalizeChatText(incoming.text);
  const senderId = sender?.id || normalizeChatId(incoming.senderId);
  const senderName = sender?.name || normalizeName(String(incoming.senderName || 'Participante'));
  if (!id || !text || !senderId) return null;
  return { id, senderId, senderName, text, sentAt: normalizeChatTimestamp(incoming.sentAt) };
}

function chatWireMessage(message: ChatMessage): ChatWireMessage {
  return { id: message.id, senderId: message.senderId, senderName: message.senderName, text: message.text, sentAt: message.sentAt };
}

function chatPayloadSize(serialized: string) {
  return new TextEncoder().encode(serialized).byteLength;
}

function sendChatChannelPayload(channel: RTCDataChannel | null, payload: ChatChannelPayload | ChatWireMessage) {
  if (channel?.readyState !== 'open' || channel.bufferedAmount > CHAT_BUFFER_LIMIT) return false;
  try {
    const serialized = JSON.stringify(payload);
    if (chatPayloadSize(serialized) > CHAT_CHANNEL_PAYLOAD_LIMIT) return false;
    channel.send(serialized);
    return true;
  } catch {
    return false;
  }
}

function sendChatHistory(channel: RTCDataChannel, messages: ChatMessage[], senderId: string) {
  let history = messages
    .filter(message => message.senderId === senderId && !message.system && message.delivery !== 'pending' && message.delivery !== 'failed')
    .slice(-CHAT_LIMIT)
    .map(chatWireMessage);
  let serialized = JSON.stringify({ type: 'chat-history', messages: history } satisfies ChatChannelPayload);
  while (history.length > 1 && chatPayloadSize(serialized) > CHAT_HISTORY_PAYLOAD_LIMIT) {
    history = history.slice(1);
    serialized = JSON.stringify({ type: 'chat-history', messages: history } satisfies ChatChannelPayload);
  }
  if (!history.length || chatPayloadSize(serialized) > CHAT_HISTORY_PAYLOAD_LIMIT || channel.readyState !== 'open' || channel.bufferedAmount > CHAT_BUFFER_LIMIT) return false;
  try {
    channel.send(serialized);
    return true;
  } catch {
    return false;
  }
}

function renderChatText(text: string) {
  const sticker = roomStickerIndex(text);
  if (sticker >= 0) return <img width="150" height="150" src={`/chat/cat-${sticker}.webp`} alt={text} />;
  return text.split(/(https?:\/\/[^\s<>"']+)/gi).map((part, index) => /^https?:\/\//i.test(part)
    ? <a key={`${part}-${index}`} href={part} target="_blank" rel="noreferrer noopener">{part}</a>
    : part
  );
}

function closestVerticalScroller(target: EventTarget | null, sheet: HTMLElement) {
  let element = target instanceof HTMLElement ? target : target instanceof Element ? target.parentElement : null;
  while (element) {
    const overflowY = window.getComputedStyle(element).overflowY;
    if ((overflowY === 'auto' || overflowY === 'scroll') && element.scrollHeight > element.clientHeight + 1) return element;
    if (element === sheet) break;
    element = element.parentElement;
  }
  return null;
}

function touchById(touches: TouchList, touchId: number) {
  for (let index = 0; index < touches.length; index += 1) {
    if (touches[index].identifier === touchId) return touches[index];
  }
  return null;
}

function bottomSheetBackdrop(element: HTMLElement) {
  const sheetLayer = element.closest<HTMLElement>('.mobile-sheet-layer');
  if (sheetLayer) return sheetLayer.querySelector<HTMLElement>('.mobile-sheet-backdrop');
  const modalBackdrop = element.closest<HTMLElement>('.modal-backdrop');
  if (modalBackdrop) return modalBackdrop;
  return element.closest<HTMLElement>('.unified-room-app')?.querySelector<HTMLElement>('.mobile-overlay-backdrop') ?? null;
}

function useMotionPresence(open: boolean, closeDurationProperty: string, closeFallback: number, animated: boolean) {
  const [present, setPresent] = useState(open);
  const [phase, setPhase] = useState<'closed' | 'opening' | 'open' | 'closing'>(open ? 'open' : 'closed');

  useLayoutEffect(() => {
    let frame: number | null = null;
    let timer: number | null = null;
    const motionAllowed = animated && !reducedInterfaceMotion();

    if (open) {
      if (!present) {
        setPresent(true);
        setPhase('opening');
        return undefined;
      }
      if (!motionAllowed) {
        setPhase('open');
        return undefined;
      }
      setPhase(current => current === 'open' ? current : 'opening');
      const completeOpen = () => {
        if (frame !== null) {
          window.cancelAnimationFrame(frame);
          frame = null;
        }
        if (timer !== null) {
          window.clearTimeout(timer);
          timer = null;
        }
        setPhase('open');
      };
      frame = window.requestAnimationFrame(completeOpen);
      timer = window.setTimeout(completeOpen, 64);
    } else if (present) {
      if (!motionAllowed) {
        setPresent(false);
        setPhase('closed');
        return undefined;
      }
      setPhase('closing');
      timer = window.setTimeout(() => {
        setPresent(false);
        setPhase('closed');
      }, motionMilliseconds(closeDurationProperty, closeFallback));
    } else {
      setPhase('closed');
    }

    return () => {
      if (frame !== null) window.cancelAnimationFrame(frame);
      if (timer !== null) window.clearTimeout(timer);
    };
  }, [animated, closeDurationProperty, closeFallback, open, present]);

  return {
    present,
    className: phase === 'open' ? 'is-open' : phase === 'closing' ? 'is-closing' : ''
  };
}

function useBottomSheetGesture(enabled: boolean, onDismiss: () => void) {
  const dismissRef = useRef(onDismiss);
  const dragRef = useRef<SheetDragSession | null>(null);
  const removeNativeListenersRef = useRef<(() => void) | null>(null);
  const settleFrameRef = useRef<number | null>(null);
  const settleTimerRef = useRef<number | null>(null);
  const dismissFrameRef = useRef<number | null>(null);
  const dismissTimerRef = useRef<number | null>(null);
  const sheetElementRef = useRef<HTMLElement | null>(null);
  const motionElementRef = useRef<HTMLElement | null>(null);
  const motionBackdropRef = useRef<HTMLElement | null>(null);
  const closingRef = useRef(false);
  const sheetId = `mobile-sheet-${useId().replace(/[^a-zA-Z0-9_-]/g, '')}`;
  dismissRef.current = onDismiss;

  const removeNativeListeners = useCallback(() => {
    removeNativeListenersRef.current?.();
    removeNativeListenersRef.current = null;
  }, []);

  const resetMotion = useCallback(() => {
    if (settleFrameRef.current !== null) window.cancelAnimationFrame(settleFrameRef.current);
    if (dismissFrameRef.current !== null) window.cancelAnimationFrame(dismissFrameRef.current);
    if (settleTimerRef.current !== null) window.clearTimeout(settleTimerRef.current);
    if (dismissTimerRef.current !== null) window.clearTimeout(dismissTimerRef.current);
    settleFrameRef.current = null;
    dismissFrameRef.current = null;
    settleTimerRef.current = null;
    dismissTimerRef.current = null;
    sheetElementRef.current?.classList.remove('is-sheet-ready', 'is-sheet-dragging', 'is-sheet-settling', 'is-sheet-dismissing');
    sheetElementRef.current?.style.removeProperty('--sheet-drag-y');
    sheetElementRef.current?.style.removeProperty('animation');
    motionBackdropRef.current?.classList.remove('is-sheet-backdrop-dismissing');
    sheetElementRef.current = null;
    motionElementRef.current = null;
    motionBackdropRef.current = null;
    closingRef.current = false;
  }, []);

  const releaseSession = useCallback((settle = true) => {
    removeNativeListeners();
    const session = dragRef.current;
    dragRef.current = null;
    if (!session) return;
    if (session.frame !== null) {
      window.cancelAnimationFrame(session.frame);
      session.element.style.setProperty('--sheet-drag-y', `${session.offset}px`);
    }
    const { element } = session;
    const reducedMotion = element.closest<HTMLElement>('.unified-room-app')?.classList.contains('animations-disabled') || reducedInterfaceMotion();
    if (!settle || !session.dragging || reducedMotion) {
      element.classList.remove('is-sheet-settling', 'is-sheet-dismissing');
      element.classList.remove('is-sheet-dragging');
      element.style.removeProperty('--sheet-drag-y');
      return;
    }
    if (settleFrameRef.current !== null) window.cancelAnimationFrame(settleFrameRef.current);
    if (settleTimerRef.current !== null) window.clearTimeout(settleTimerRef.current);
    motionElementRef.current = element;
    sheetElementRef.current = element;
    element.style.setProperty('animation', 'none');
    element.classList.add('is-sheet-ready');
    element.classList.add('is-sheet-settling');
    element.classList.remove('is-sheet-dragging', 'is-sheet-dismissing');
    void element.offsetHeight;
    settleFrameRef.current = window.requestAnimationFrame(() => {
      settleFrameRef.current = null;
      element.style.setProperty('--sheet-drag-y', '0px');
    });
    settleTimerRef.current = window.setTimeout(() => {
      settleTimerRef.current = null;
      element.classList.remove('is-sheet-settling');
      element.style.removeProperty('--sheet-drag-y');
      if (motionElementRef.current === element) motionElementRef.current = null;
    }, motionMilliseconds('--sheet-settle-dur', 220) + 30);
  }, [removeNativeListeners]);

  const dismissSheet = useCallback((knownElement?: HTMLElement) => {
    if (closingRef.current) return;
    const element = knownElement ?? document.querySelector<HTMLElement>(`[data-mobile-sheet-id="${sheetId}"]`);
    if (!element) {
      dismissRef.current();
      return;
    }
    const app = element.closest<HTMLElement>('.unified-room-app');
    const reducedMotion = app?.classList.contains('animations-disabled') || window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    removeNativeListeners();
    const session = dragRef.current;
    dragRef.current = null;
    if (session && session.frame !== null) {
      window.cancelAnimationFrame(session.frame);
      session.element.style.setProperty('--sheet-drag-y', `${session.offset}px`);
    }
    if (reducedMotion) {
      resetMotion();
      dismissRef.current();
      return;
    }

    if (settleFrameRef.current !== null) window.cancelAnimationFrame(settleFrameRef.current);
    if (settleTimerRef.current !== null) window.clearTimeout(settleTimerRef.current);
    settleFrameRef.current = null;
    settleTimerRef.current = null;
    const backdrop = bottomSheetBackdrop(element);
    sheetElementRef.current = element;
    motionElementRef.current = element;
    motionBackdropRef.current = backdrop;
    closingRef.current = true;
    element.style.setProperty('animation', 'none');
    element.classList.add('is-sheet-ready', 'is-sheet-dismissing');
    element.classList.remove('is-sheet-dragging', 'is-sheet-settling');
    backdrop?.classList.add('is-sheet-backdrop-dismissing');
    void element.offsetHeight;
    dismissFrameRef.current = window.requestAnimationFrame(() => {
      dismissFrameRef.current = null;
      const viewportHeight = window.visualViewport?.height ?? window.innerHeight;
      element.style.setProperty('--sheet-drag-y', `${Math.max(viewportHeight, element.clientHeight + 64)}px`);
    });
    dismissTimerRef.current = window.setTimeout(() => {
      dismissTimerRef.current = null;
      closingRef.current = false;
      dismissRef.current();
    }, motionMilliseconds('--panel-close-dur', 350) + 30);
  }, [removeNativeListeners, resetMotion, sheetId]);

  useEffect(() => {
    if (!enabled) {
      releaseSession(false);
      resetMotion();
    }
    return () => {
      releaseSession(false);
      resetMotion();
    };
  }, [enabled, releaseSession, resetMotion]);

  const onNativeTouchMove = useCallback((event: TouchEvent) => {
    const session = dragRef.current;
    if (!session) return;
    const touch = touchById(event.touches, session.touchId);
    if (!touch) return;
    const deltaX = touch.clientX - session.startX;
    let deltaY = touch.clientY - session.startY;
    if (!session.dragging && Math.abs(deltaX) > Math.abs(deltaY) && Math.abs(deltaX) > 8) {
      session.horizontal = true;
      return;
    }
    if (session.horizontal) return;

    if (!session.dragging && session.scroller && session.scroller.scrollTop > .5) {
      session.startY = touch.clientY;
      session.lastY = touch.clientY;
      session.lastTime = event.timeStamp;
      return;
    }
    deltaY = touch.clientY - session.startY;
    if (!session.dragging && deltaY <= 5) return;
    if (!session.dragging) {
      session.dragging = true;
      session.element.classList.add('is-sheet-dragging');
    }

    if (event.cancelable) event.preventDefault();
    const elapsed = Math.max(1, event.timeStamp - session.lastTime);
    const instantVelocity = (touch.clientY - session.lastY) / elapsed;
    session.velocity = session.velocity && Math.sign(session.velocity) !== Math.sign(instantVelocity)
      ? instantVelocity
      : session.velocity * .62 + instantVelocity * .38;
    session.lastY = touch.clientY;
    session.lastTime = event.timeStamp;
    const height = Math.max(1, session.element.clientHeight);
    const positiveOffset = Math.max(0, deltaY);
    session.offset = positiveOffset > height * .72
      ? height * .72 + (positiveOffset - height * .72) * .18
      : positiveOffset;
    if (session.frame !== null) return;
    session.frame = window.requestAnimationFrame(() => {
      session.frame = null;
      session.element.style.setProperty('--sheet-drag-y', `${session.offset}px`);
    });
  }, []);

  const finishGesture = useCallback((event: TouchEvent, cancelled = false) => {
    const session = dragRef.current;
    if (!session) return;
    if (session.frame !== null) {
      window.cancelAnimationFrame(session.frame);
      session.frame = null;
      session.element.style.setProperty('--sheet-drag-y', `${session.offset}px`);
    }
    const dismiss = !cancelled && session.dragging && (
      session.offset >= Math.min(120, session.element.clientHeight * .22)
      || (session.offset >= Math.min(36, session.element.clientHeight * .08) && session.velocity > .72)
    );
    if (session.dragging && event.cancelable) event.preventDefault();
    if (!dismiss) {
      releaseSession(true);
      return;
    }
    dismissSheet(session.element);
  }, [dismissSheet, releaseSession]);

  const onNativeTouchEnd = useCallback((event: TouchEvent) => finishGesture(event), [finishGesture]);
  const onNativeTouchCancel = useCallback((event: TouchEvent) => finishGesture(event, true), [finishGesture]);

  const onTouchStart = useCallback((event: ReactTouchEvent<HTMLElement>) => {
    if (!enabled || event.touches.length !== 1) return;
    const target = event.target instanceof Element ? event.target : null;
    if (target?.closest('input, textarea, select, [contenteditable="true"]')) return;
    removeNativeListeners();
    const touch = event.touches[0];
    const element = event.currentTarget;
    if (closingRef.current || element.classList.contains('is-sheet-settling')) return;
    sheetElementRef.current = element;
    element.style.setProperty('animation', 'none');
    element.classList.add('is-sheet-ready');
    element.classList.remove('is-sheet-settling', 'is-sheet-dismissing');
    element.style.removeProperty('--sheet-drag-y');
    dragRef.current = {
      element,
      scroller: closestVerticalScroller(event.target, element),
      touchId: touch.identifier,
      startX: touch.clientX,
      startY: touch.clientY,
      lastY: touch.clientY,
      lastTime: event.timeStamp,
      offset: 0,
      velocity: 0,
      dragging: false,
      horizontal: false,
      frame: null
    };
    window.addEventListener('touchmove', onNativeTouchMove, { passive: false });
    window.addEventListener('touchend', onNativeTouchEnd, { passive: false });
    window.addEventListener('touchcancel', onNativeTouchCancel, { passive: false });
    removeNativeListenersRef.current = () => {
      window.removeEventListener('touchmove', onNativeTouchMove);
      window.removeEventListener('touchend', onNativeTouchEnd);
      window.removeEventListener('touchcancel', onNativeTouchCancel);
    };
  }, [enabled, onNativeTouchCancel, onNativeTouchEnd, onNativeTouchMove, removeNativeListeners]);

  const onAnimationEnd = useCallback((event: ReactAnimationEvent<HTMLElement>) => {
    if (
      event.target !== event.currentTarget
      || (event.animationName !== 'mobile-sheet-enter' && event.animationName !== 'mobile-controls-enter')
    ) return;
    sheetElementRef.current = event.currentTarget;
    event.currentTarget.style.setProperty('animation', 'none');
  }, []);

  return [{
    'data-mobile-sheet': enabled ? 'true' : undefined,
    'data-mobile-sheet-id': enabled ? sheetId : undefined,
    onTouchStart,
    onAnimationEnd
  }, dismissSheet] as const;
}

function normalizeStatus(value: string) {
  return value.replace(/[\u0000-\u001f\u007f]/g, '').trim().slice(0, 64) || 'Disponível';
}

function isMobileDevice() {
  return window.matchMedia(MOBILE_DEVICE_QUERY).matches;
}

function usesCompactLayout() {
  return window.matchMedia(COMPACT_LAYOUT_QUERY).matches;
}

function usesWideDesktop() {
  return window.matchMedia(WIDE_DESKTOP_QUERY).matches;
}

function usesPhoneLayout() {
  return window.matchMedia(PHONE_LAYOUT_QUERY).matches;
}

function detectVoiceSettingSupport(): VoiceSettingSupport {
  const supported = navigator.mediaDevices?.getSupportedConstraints?.();
  return {
    noiseSuppression: supported?.noiseSuppression === true,
    echoCancellation: supported?.echoCancellation === true,
    autoGainControl: supported?.autoGainControl === true
  };
}

function voiceProcessingConstraints(settings: AudioSettings, support: VoiceSettingSupport, exactSetting?: VoiceSettingKey): MediaTrackConstraints {
  const constraints: MediaTrackConstraints = {};
  for (const key of VOICE_SETTING_KEYS) {
    if (support[key]) constraints[key] = exactSetting === key ? { exact: settings[key] } : settings[key];
  }
  return constraints;
}

function microphoneConstraints(settings: AudioSettings, support: VoiceSettingSupport, exactSetting?: VoiceSettingKey): MediaTrackConstraints {
  const processing = voiceProcessingConstraints(settings, support, exactSetting);
  return {
    ...(settings.inputDeviceId ? { deviceId: { exact: settings.inputDeviceId } } : {}),
    channelCount: { ideal: 1 },
    sampleRate: { ideal: 48_000 },
    ...processing
  };
}

function createMicrophoneAudioContext() {
  try {
    return new AudioContext({ latencyHint: 'interactive', sampleRate: 48_000 });
  } catch {
    return new AudioContext({ latencyHint: 'interactive' });
  }
}

function readVoiceTrackSettings(track: MediaStreamTrack): Partial<Record<VoiceSettingKey, boolean>> {
  const settings = track.getSettings() as MediaTrackSettings & Partial<Record<VoiceSettingKey, boolean>>;
  const result: Partial<Record<VoiceSettingKey, boolean>> = {};
  for (const key of VOICE_SETTING_KEYS) {
    if (typeof settings[key] === 'boolean') result[key] = settings[key];
  }
  return result;
}

function detectVoiceTrackSupport(track: MediaStreamTrack, fallback: VoiceSettingSupport): VoiceSettingSupport {
  const result = { ...fallback };
  let capabilities: (MediaTrackCapabilities & Partial<Record<VoiceSettingKey, boolean[]>>) | undefined;
  try {
    capabilities = track.getCapabilities?.() as MediaTrackCapabilities & Partial<Record<VoiceSettingKey, boolean[]>>;
  } catch {
    return result;
  }
  for (const key of VOICE_SETTING_KEYS) {
    const values = capabilities?.[key];
    if (Array.isArray(values)) result[key] = values.includes(true) && values.includes(false);
  }
  return result;
}

/**
 * Chromium's "detail" screen-content encoder becomes disproportionately
 * expensive and aggressively drops framerate (down to 5–10 FPS) during motion.
 * Reserve it for explicit 15 FPS static-content sharing and favour the real-time
 * motion encoder for 30/45/60 FPS, multi-peer fan-out, or constrained links.
 */
function preferredScreenContentHint(fps: FrameRate, peerCount: number, networkLevel = 0): 'detail' | 'motion' {
  return fps >= 30 || peerCount > 1 || networkLevel > 0 ? 'motion' : 'detail';
}

function setScreenContentHint(track: MediaStreamTrack | null | undefined, fps: FrameRate, peerCount: number, networkLevel = 0) {
  if (!track) return;
  try {
    track.contentHint = preferredScreenContentHint(fps, peerCount, networkLevel);
  } catch {
    // contentHint is advisory and is not implemented by every WebRTC engine.
  }
}

function preferScreenVideoCodecs(transceiver: RTCRtpTransceiver | null | undefined) {
  if (!transceiver || typeof transceiver.setCodecPreferences !== 'function') return;
  const senderCodecs = RTCRtpSender.getCapabilities?.('video')?.codecs;
  if (!senderCodecs?.length) return;
  const receiverCodecs = RTCRtpReceiver.getCapabilities?.('video')?.codecs;
  const codecKey = (codec: RTCRtpCodec) => `${codec.mimeType.toLowerCase()}|${codec.clockRate}|${codec.sdpFmtpLine ?? ''}`;
  const receiverSet = receiverCodecs?.length ? new Set(receiverCodecs.map(codecKey)) : null;
  const compatible = receiverSet ? senderCodecs.filter(codec => receiverSet.has(codecKey(codec))) : senderCodecs;
  const pool = compatible.length ? compatible : senderCodecs;

  const h264: RTCRtpCodec[] = [];
  const rtx: RTCRtpCodec[] = [];
  const other: RTCRtpCodec[] = [];
  for (const codec of pool) {
    const mime = codec.mimeType.toLowerCase();
    if (mime === 'video/h264') h264.push(codec);
    else if (mime === 'video/rtx') rtx.push(codec);
    else other.push(codec);
  }
  if (!h264.length) return;
  h264.sort((left, right) => {
    const leftMode1 = left.sdpFmtpLine?.includes('packetization-mode=1') ? 0 : 1;
    const rightMode1 = right.sdpFmtpLine?.includes('packetization-mode=1') ? 0 : 1;
    return leftMode1 - rightMode1;
  });
  try {
    transceiver.setCodecPreferences([...h264, ...rtx, ...other]);
  } catch {
    // Alguns navegadores rejeitam preferências específicas de codec; mantém a ordem padrão.
  }
}

function formatBitrate(value: number) {
  const formatted = value < 10 && value % 1 ? value.toFixed(1).replace('.', ',') : String(Math.round(value));
  return `${formatted} Mb/s`;
}

async function configureScreenSender(sender: RTCRtpSender | null, resolution: Resolution, fps: FrameRate, adaptive: boolean, manualMbps: number, peerCount = 1, networkLevel = 0) {
  if (!sender?.track) return;
  const parameters = sender.getParameters();
  parameters.encodings = parameters.encodings?.length ? parameters.encodings : [{}];
  const profile = ADAPTIVE_NETWORK_PROFILES[Math.max(0, Math.min(ADAPTIVE_NETWORK_PROFILES.length - 1, networkLevel))];
  parameters.encodings[0]!.maxBitrate = Math.round((adaptive ? adaptiveTargetBitrateMbps(resolution, fps, peerCount, networkLevel) : manualMbps) * 1_000_000);
  parameters.encodings[0]!.maxFramerate = adaptive ? Math.max(12, Math.round(fps * profile.frameRateFactor)) : fps;
  parameters.encodings[0]!.scaleResolutionDownBy = adaptive ? profile.scaleResolutionDownBy : 1;
  // Em chamadas 1-para-1 com alta fluidez (45/60 FPS), prioriza manter o FPS liso; com vários
  // espectadores, mantém a resolução da trilha compartilhada e delega redução a scaleResolutionDownBy.
  parameters.degradationPreference = peerCount === 1 && fps >= 45 ? 'maintain-framerate' : 'maintain-resolution';
  try {
    await sender.setParameters(parameters);
  } catch {
    // Alguns motores não aceitam escala por encoding para captura de tela. O limite
    // de bitrate e FPS ainda é útil nesses casos.
    delete parameters.encodings[0]!.scaleResolutionDownBy;
    parameters.degradationPreference = peerCount === 1 ? (fps >= 45 ? 'maintain-framerate' : adaptive ? 'balanced' : 'maintain-resolution') : 'maintain-resolution';
    await sender.setParameters(parameters).catch(() => undefined);
  }
}

async function configureScreenAudioSender(sender: RTCRtpSender | null) {
  if (!sender?.track) return;
  const parameters = sender.getParameters();
  parameters.encodings = parameters.encodings?.length ? parameters.encodings : [{}];
  parameters.encodings[0]!.maxBitrate = SCREEN_AUDIO_BITRATE_BPS;
  await sender.setParameters(parameters).catch(() => undefined);
}

async function setEnhancedLocalDescription(pc: RTCPeerConnection, description: RTCSessionDescriptionInit) {
  if (description.sdp) {
    const enhanced = enhanceScreenMediaSdp(description.sdp);
    if (enhanced !== description.sdp) {
      try {
        await pc.setLocalDescription({ type: description.type, sdp: enhanced });
        return;
      } catch {
        // Fallback seguro para o SDP original se o navegador rejeitar o ajuste de fmtp.
      }
    }
  }
  await pc.setLocalDescription(description);
}

async function setEnhancedRemoteDescription(pc: RTCPeerConnection, description: RTCSessionDescriptionInit) {
  if (description.sdp) {
    const enhanced = enhanceScreenMediaSdp(description.sdp);
    if (enhanced !== description.sdp) {
      try {
        await pc.setRemoteDescription({ type: description.type, sdp: enhanced });
        return;
      } catch {
        // Fallback seguro para o SDP original se o navegador rejeitar o ajuste de fmtp.
      }
    }
  }
  await pc.setRemoteDescription(description);
}

function loadProfile(): RoomProfile {
  try {
    const stored = JSON.parse(readStorage('localStorage', PROFILE_KEY) || '{}') as Partial<RoomProfile>;
    return {
      name: normalizeName(String(stored.name || 'Você')),
      avatar: normalizeAvatar(stored.avatar),
      status: normalizeStatus(String(stored.status || 'Disponível')),
      device: isMobileDevice() ? 'mobile' : 'desktop'
    };
  } catch {
    return { name: 'Você', avatar: 'orbit', status: 'Disponível', device: isMobileDevice() ? 'mobile' : 'desktop' };
  }
}

function loadOwnerSession(): Session | null {
  try {
    const stored = JSON.parse(readStorage('localStorage', OWNER_ROOM_KEY) || 'null') as Session | null;
    return stored?.invite?.roomId && stored.invite.token && stored.ownerKey ? stored : null;
  } catch {
    return null;
  }
}

function randomSecret(length = 32) {
  const bytes = new Uint8Array(length);
  crypto.getRandomValues(bytes);
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function groupInviteUrl(invite: Invite, origin = window.location.origin) {
  const url = new URL(origin);
  url.hash = new URLSearchParams({ room: invite.roomId, key: invite.token }).toString();
  return url.toString();
}

function normalizedShareOrigin(value: unknown) {
  try {
    const url = new URL(String(value || ''));
    return url.protocol === 'http:' || url.protocol === 'https:' ? url.origin : window.location.origin;
  } catch {
    return window.location.origin;
  }
}

function hasTurnServer(servers: IceServerConfig[]) {
  return servers.some(server => (Array.isArray(server.urls) ? server.urls : [server.urls]).some(url => /^turns?:/i.test(url)));
}

function parseRoomEntry(value: string): RoomEntry | null {
  const trimmed = value.trim();
  try {
    if (/^https?:\/\//i.test(trimmed)) {
      const invite = parseInvite(new URL(trimmed).hash);
      return invite ? { kind: 'invite', invite } : null;
    }
  } catch {
    return null;
  }
  const shortCode = trimmed.toUpperCase().replace(/\s+/g, '');
  if (/^[A-Z2-9]{6,8}$/.test(shortCode)) return { kind: 'code', code: shortCode };
  const [roomId, token, extra] = trimmed.split('.');
  if (extra || !/^[A-Za-z0-9_-]{12,64}$/.test(roomId || '') || !/^[A-Za-z0-9_-]{32,128}$/.test(token || '')) return null;
  return { kind: 'invite', invite: { roomId, token } };
}

function send(socket: WebSocket | null, payload: object) {
  if (socket?.readyState !== WebSocket.OPEN) return false;
  try {
    socket.send(JSON.stringify(payload));
    return true;
  } catch {
    return false;
  }
}

function mediaStreamWith(...tracks: Array<MediaStreamTrack | null | undefined>) {
  return new MediaStream(tracks.filter((track): track is MediaStreamTrack => Boolean(track)));
}

function hasRenderableVideo(stream: MediaStream | null | undefined) {
  return Boolean(stream?.getVideoTracks().some(track => track.readyState === 'live' && !track.muted));
}

type FullscreenDocument = Document & {
  webkitFullscreenElement?: Element | null;
  webkitExitFullscreen?: () => Promise<void> | void;
};

type FullscreenElement = HTMLElement & {
  webkitRequestFullscreen?: () => Promise<void> | void;
};

function getNativeFullscreenElement(): Element | null {
  const doc = document as FullscreenDocument;
  return doc.fullscreenElement ?? doc.webkitFullscreenElement ?? null;
}

async function requestElementFullscreen(element: HTMLElement | null): Promise<boolean> {
  if (!element) return false;
  const target = element as FullscreenElement;
  try {
    if (typeof target.requestFullscreen === 'function') {
      await target.requestFullscreen();
      return true;
    }
    if (typeof target.webkitRequestFullscreen === 'function') {
      await target.webkitRequestFullscreen();
      return Boolean(getNativeFullscreenElement());
    }
  } catch {
    return false;
  }
  return false;
}

async function exitNativeFullscreen(): Promise<void> {
  const doc = document as FullscreenDocument;
  if (!getNativeFullscreenElement()) return;
  if (typeof doc.exitFullscreen === 'function') {
    await doc.exitFullscreen();
    return;
  }
  if (typeof doc.webkitExitFullscreen === 'function') {
    await doc.webkitExitFullscreen();
  }
}

async function readPeerNetworkMetrics(record: PeerRecord): Promise<PeerNetworkMetrics> {
  const report = await record.pc.getStats();
  const { metrics, snapshot } = extractPeerNetworkMetrics(report, record.lastNetworkSnapshot);
  record.lastNetworkSnapshot = snapshot;
  return metrics;
}

const ScreenTile = memo(function ScreenTile({ tileId, stream, name, local, focused, thumbnail, focusable, onFocus }: { tileId: string; stream: MediaStream; name: string; local?: boolean; focused?: boolean; thumbnail?: boolean; focusable?: boolean; onFocus?: (id: string | null) => void }) {
  const ref = useRef<HTMLVideoElement>(null);
  useEffect(() => {
    const video = ref.current;
    if (!video) return;
    video.srcObject = stream;
    video.muted = true;
    void video.play().catch(() => undefined);
    return () => { if (video.srcObject === stream) video.srcObject = null; };
  }, [stream]);
  const handleFocus = useCallback(() => {
    onFocus?.(focused ? null : tileId);
  }, [focused, onFocus, tileId]);
  return <article className={`screen-tile ${focused ? 'is-focused' : ''} ${thumbnail ? 'is-thumbnail' : ''}`} onDoubleClick={focusable ? handleFocus : undefined}>
    <video ref={ref} autoPlay muted playsInline/>
    <span className="screen-tile-label">{local ? 'Sua tela' : `Tela de ${name}`}</span>
    {focusable && <button className="screen-tile-focus" type="button" onClick={handleFocus} aria-label={focused ? 'Voltar para todas as telas' : `Destacar a tela de ${local ? 'você' : name}`} title={focused ? 'Ver todas as telas' : 'Destacar esta tela'}><MotionIcon active={Boolean(focused)} activeIcon="grid" inactiveIcon="expand"/><span>{focused ? 'Ver todas' : 'Destacar'}</span></button>}
  </article>;
});

export default function RoomApp() {
  const initialInvite = useMemo(() => parseInvite(), []);
  const initialOwner = useMemo(() => initialInvite ? null : loadOwnerSession(), [initialInvite]);
  const mobileOverlayMarker = useMemo(() => `screenlink-${randomSecret(8)}`, []);
  const [profile, setProfile] = useState<RoomProfile>(() => loadProfile());
  const [onboardingOpen, setOnboardingOpen] = useState(() => !initialInvite && !initialOwner && readStorage('localStorage', ONBOARDING_KEY) !== 'complete');
  const [onboardingStep, setOnboardingStep] = useState(0);
  const [focusedScreenId, setFocusedScreenId] = useState<string | null>(null);
  const [desktopUpdate, setDesktopUpdate] = useState<DesktopUpdateState | null>(null);
  const [dismissedUpdateVersion, setDismissedUpdateVersion] = useState('');
  const profileRef = useRef(profile);
  const profileEditRevisionRef = useRef(0);
  const [profileNameDraft, setProfileNameDraft] = useState(profile.name);
  const [profileStatusDraft, setProfileStatusDraft] = useState(profile.status);
  const profileNameDraftRef = useRef(profile.name);
  const profileStatusDraftRef = useRef(profile.status);
  const [profileStorageReady, setProfileStorageReady] = useState(false);
  const [profileSaveState, setProfileSaveState] = useState<'idle' | 'saving' | 'saved' | 'error'>('idle');
  const [avatarUploading, setAvatarUploading] = useState(false);
  const [session, setSession] = useState<Session | null>(() => initialInvite ? { invite: initialInvite } : initialOwner);
  const sessionRef = useRef(session);
  const desktopRoomActive = Boolean(session);
  useEffect(() => { void window.screenLinkTray?.setRoomActive?.(desktopRoomActive)?.catch(() => {}); }, [desktopRoomActive]);
  const roomGenerationRef = useRef(0);
  const [roomGeneration, setRoomGeneration] = useState(0);
  const [mode, setMode] = useState<RoomMode>(session ? 'connecting' : 'landing');
  const [error, setError] = useState('');
  const [joinValue, setJoinValue] = useState('');
  const [joinErrorRevision, setJoinErrorRevision] = useState(0);
  const [participants, setParticipants] = useState<Record<string, RoomParticipant>>({});
  const participantsRef = useRef(participants);
  const [selfId, setSelfId] = useState('');
  const selfIdRef = useRef('');
  const [leaderId, setLeaderId] = useState('');
  const initialVideoSettings = useMemo(() => loadVideoSettings(), []);
  const [resolution, setResolution] = useState<Resolution>(initialVideoSettings.resolution);
  const [fps, setFps] = useState<FrameRate>(initialVideoSettings.fps);
  const [automaticQuality, setAutomaticQuality] = useState(initialVideoSettings.automaticQuality);
  const [adaptiveBitrate, setAdaptiveBitrate] = useState(initialVideoSettings.adaptiveBitrate);
  const [bitrateMbps, setBitrateMbps] = useState(initialVideoSettings.bitrateMbps);
  const [maxParticipants, setMaxParticipants] = useState(initialVideoSettings.maxParticipants);
  const [microphoneEnabled, setMicrophoneEnabled] = useState(false);
  const microphoneEnabledRef = useRef(false);
  const [sharing, setSharing] = useState(false);
  const sharingRef = useRef(false);
  const [playbackEnabled, setPlaybackEnabled] = useState(true);
  const playbackEnabledRef = useRef(true);
  const [speakingIds, setSpeakingIds] = useState<Set<string>>(() => new Set());
  const [drawerTab, setDrawerTab] = useState<DrawerTab | null>(() => {
    if (usesCompactLayout()) return null;
    if (initialInvite || initialOwner) return usesWideDesktop() ? 'chat' : null;
    return null;
  });
  const [activeView, setActiveView] = useState<ActiveAppView>(() => (initialInvite || initialOwner ? 'room' : 'lobby'));
  const [activeDmId, setActiveDmId] = useState<string | null>(null);
  // Keep the selected Home section on resize; preserve the desktop's initial Calls view.
  const [mobileCallsOpen, setMobileCallsOpen] = useState(() => window.matchMedia('(min-width: 769px)').matches);
  const [sidebarOpenInRoom, setSidebarOpenInRoom] = useState<boolean>(() => window.matchMedia(SIDEBAR_DESKTOP_QUERY).matches);
  const [localConversations, setLocalConversations] = useState<LocalConversation[]>([]);
  const [activeDmState, setActiveDmState] = useState<ActiveDmState>(EMPTY_ACTIVE_DM_STATE);
  const [shortcutsOpen, setShortcutsOpen] = useState(false);
  const [sidebarSearchFocusTrigger, setSidebarSearchFocusTrigger] = useState(0);
  const sidebarSearchRef = useRef<HTMLInputElement>(null);
  useLayoutEffect(() => {
    if (!sidebarSearchFocusTrigger) return;
    sidebarSearchRef.current?.focus();
    sidebarSearchRef.current?.select();
  }, [sidebarSearchFocusTrigger]);
  const [dmSearchTrigger, setDmSearchTrigger] = useState(0);
  const [dmComposerFocusTrigger, setDmComposerFocusTrigger] = useState(0);
  const [clearingHistoryScopes, setClearingHistoryScopes] = useState<Set<string>>(() => new Set());
  const [clearingMediaScopes, setClearingMediaScopes] = useState<Set<string>>(() => new Set());
  const [screenDeliveryInfo, setScreenDeliveryInfo] = useState<ScreenDeliveryState>(IDLE_SCREEN_DELIVERY);
  const [peerActivities, setPeerActivities] = useState<Record<string, EphemeralDmActivity>>({});
  const [mutedConversationIds, setMutedConversationIds] = useState<Set<string>>(() => {
    try {
      const raw = window.localStorage.getItem('screenlink:muted-conversations:v1');
      if (!raw) return new Set();
      const parsed = JSON.parse(raw);
      return Array.isArray(parsed) ? new Set(parsed.filter((item): item is string => typeof item === 'string')) : new Set();
    } catch {
      return new Set();
    }
  });
  const mutedConversationIdsRef = useRef<Set<string>>(mutedConversationIds);
  const [mediaTransferProgress, setMediaTransferProgress] = useState<Record<string, number>>({});
  const [dmNotice, setDmNotice] = useState<{ id: number; scopeKey: string; text: string } | null>(null);
  const chatOpen = drawerTab === 'chat';
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [settingsTab, setSettingsTab] = useState<SettingsTab>('profile');
  const [chatMessages, setChatMessages] = useState<ChatMessage[]>([]);
  const chatMessagesRef = useRef<ChatMessage[]>([]);
  const seenMessageIdsRef = useRef(new Set<string>());
  const ownChatMessageIdsRef = useRef(new Set<string>());
  const pendingChatMessagesRef = useRef(new Map<string, PendingChatMessage>());
  const chatOpenRef = useRef(chatOpen);
  const chatStickToBottomRef = useRef(true);
  const [unreadMessages, setUnreadMessages] = useState(0);
  const [newMessagesBelow, setNewMessagesBelow] = useState(0);
  const [chatInputFocused, setChatInputFocused] = useState(false);
  const [emojiOpen, setEmojiOpen] = useState(false);
  const [chatSettingsOpen, setChatSettingsOpen] = useState(false);
  const [chatAppearance, setChatAppearance] = useState<ChatAppearance>(loadChatAppearance);
  const [qrOpen, setQrOpen] = useState(false);
  const [qrCode, setQrCode] = useState('');
  const [copied, setCopied] = useState<'code' | 'link' | ''>('');
  const [shareOrigin, setShareOrigin] = useState(window.location.origin);
  const [turnAvailable, setTurnAvailable] = useState(false);
  const [mediaLatency, setMediaLatency] = useState<number | null>(null);
  const [mediaPacketLoss, setMediaPacketLoss] = useState<number | null>(null);
  const [adaptiveNetworkLevel, setAdaptiveNetworkLevel] = useState(0);
  const [signalingConnected, setSignalingConnected] = useState(false);
  const [peerVersion, setPeerVersion] = useState(0);
  const [mobile, setMobile] = useState(usesCompactLayout);
  const [phone, setPhone] = useState(usesPhoneLayout);
  const [audioMenuOpen, setAudioMenuOpen] = useState(false);
  const [screenMenuOpen, setScreenMenuOpen] = useState(false);
  const [moreMenuOpen, setMoreMenuOpen] = useState(false);
  const [leaveMenuOpen, setLeaveMenuOpen] = useState(false);
  const [isFullscreen, setIsFullscreen] = useState(() => Boolean(getNativeFullscreenElement()));
  const [pseudoFullscreen, setPseudoFullscreen] = useState(false);
  const effectiveFullscreen = isFullscreen || pseudoFullscreen;
  const [fullscreenControlsVisible, setFullscreenControlsVisible] = useState(true);
  const [keepAwake, setKeepAwake] = useState(() => readStorage('localStorage', 'screenlink-keep-awake-v1') === 'true');
  const [wakeLockActive, setWakeLockActive] = useState(false);
  const [audioDevices, setAudioDevices] = useState<MediaDeviceInfo[]>([]);
  const [voiceSettingSupport, setVoiceSettingSupport] = useState(detectVoiceSettingSupport);
  const [voiceSettingPending, setVoiceSettingPending] = useState<VoiceSettingKey | null>(null);
  const [voiceSettingFeedback, setVoiceSettingFeedback] = useState('');
  const [verifiedVoiceSettings, setVerifiedVoiceSettings] = useState<Partial<Record<VoiceSettingKey, boolean>>>({});
  const [interfaceSoundsEnabled, setInterfaceSoundsEnabled] = useState(() => readStorage('localStorage', INTERFACE_SOUNDS_KEY) !== 'false');
  const [interfaceSoundFeedback, setInterfaceSoundFeedback] = useState('');
  const [animationsEnabled, setAnimationsEnabled] = useState(loadMotionPreference);
  const [microphonePending, setMicrophonePending] = useState(false);
  const [screenSharePending, setScreenSharePending] = useState(false);
  const [desktopDisplayPickerOpen, setDesktopDisplayPickerOpen] = useState(false);
  const [desktopDisplaySources, setDesktopDisplaySources] = useState<DesktopDisplaySource[]>([]);
  const [desktopDisplayFilter, setDesktopDisplayFilter] = useState<'screen' | 'window'>('screen');
  const [desktopDisplaySelectionPending, setDesktopDisplaySelectionPending] = useState(false);
  const [desktopSystemAudioAvailable, setDesktopSystemAudioAvailable] = useState(false);
  const [audioSettings, setAudioSettings] = useState<AudioSettings>(() => loadAudioSettings(voiceSettingSupport));
  const [participantVolumes, setParticipantVolumes] = useState<Record<string, number>>({});
  const [screenVolumes, setScreenVolumes] = useState<Record<string, number>>({});
  const [authUserId, setAuthUserId] = useState<string | null>(null);
  const dmComposerStore = useMemo(() => createDmComposerStore(), [authUserId]);
  useEffect(() => () => dmComposerStore.clear(), [dmComposerStore]);
  const [cloudProfile, setCloudProfile] = useState<CloudProfile | null>(null);
  const [friendsSnapshot, setFriendsSnapshot] = useState<FriendsSnapshot>({
    friends: [],
    incomingRequests: [],
    outgoingRequests: [],
    incomingInvites: []
  });
  const [invitedFriendIds, setInvitedFriendIds] = useState<Set<string>>(() => new Set());
  const [authBusy, setAuthBusy] = useState(false);
  const [authError, setAuthError] = useState('');
  const [authNotice, setAuthNotice] = useState('');
  const [copiedUsername, setCopiedUsername] = useState(false);

  const authUserIdRef = useRef<string | null>(null);
  const cloudProfileRef = useRef<CloudProfile | null>(null);
  const activeViewRef = useRef<ActiveAppView>(activeView);
  const activeDmIdRef = useRef<string | null>(activeDmId);
  const currentDmScopeKey = activeDmId ? makeDmScopeKey(authUserId, activeDmId) : null;
  const activeDmMessages = currentDmScopeKey && activeDmState.scopeKey === currentDmScopeKey
    ? activeDmState.messages
    : EMPTY_DM_MESSAGES;
  const activeDmHistoryStatus: DmLoadStatus = currentDmScopeKey && activeDmState.scopeKey === currentDmScopeKey
    ? activeDmState.status
    : (currentDmScopeKey ? 'loading' : 'idle');
  const activeDmHistoryError = currentDmScopeKey && activeDmState.scopeKey === currentDmScopeKey
    ? activeDmState.error
    : '';
  const activeDmHasOlder = Boolean(currentDmScopeKey && activeDmState.scopeKey === currentDmScopeKey && activeDmState.hasOlder);
  const activeDmLoadingOlder = Boolean(currentDmScopeKey && activeDmState.scopeKey === currentDmScopeKey && activeDmState.loadingOlder);
  const activeDmHasNewer = Boolean(currentDmScopeKey && activeDmState.scopeKey === currentDmScopeKey && activeDmState.hasNewer);
  const activeDmScopeKeyRef = useRef<string | null>(currentDmScopeKey);
  const activeDmStateRef = useRef<ActiveDmState>(activeDmState);
  const orderedSidebarItemsRef = useRef<MergedConversationItem[]>([]);
  const dmLoadGuardRef = useRef(createAsyncRequestGuard());
  const clearingHistoryScopesRef = useRef<Set<string>>(clearingHistoryScopes);
  const clearingMediaScopesRef = useRef<Set<string>>(clearingMediaScopes);
  const failedScreenVideoPeersRef = useRef<Set<string>>(new Set());
  const failedScreenAudioPeersRef = useRef<Set<string>>(new Set());
  const screenSourceAudioLiveRef = useRef(false);
  const friendsSnapshotRef = useRef<FriendsSnapshot>(friendsSnapshot);
  const localConversationsRef = useRef<LocalConversation[]>(localConversations);
  const activeDmMessagesRef = useRef<LocalMessage[]>(activeDmMessages);
  const onlinePresenceIdsRef = useRef<Set<string>>(new Set());
  const seenRoomInviteIdsRef = useRef<Set<string>>(new Set());
  const pendingFriendInvitesRef = useRef<{ ownerId: string; generation: number; recipients: Set<string> } | null>(null);
  const pendingInviteJoinRef = useRef<IncomingInviteJoin | null>(null);
  const answeringInviteIdsRef = useRef(new Set<string>());
  const sendingFriendInvitesRef = useRef(new Set<string>());
  const answeredIncomingInvitesRef = useRef(new Set<string>());
  const typingTimersRef = useRef<Map<string, number>>(new Map());
  const e2eeDeviceRef = useRef<E2eeLocalDevice | null>(null);
  const e2eeRecipientCacheRef = useRef<Map<string, { fetchedAt: number; devices: Array<{ device_id: string; public_key_spki: string }> }>>(new Map());
  const drainingRelayRef = useRef(false);
  const drainQueuedAgainRef = useRef(false);
  const mediaRequestTimersRef = useRef<Map<string, number>>(new Map());
  const sentAvatarPeersRef = useRef<Set<string>>(new Set());
  const requestedAvatarPeersRef = useRef<Set<string>>(new Set());
  const dmNoticeSeqRef = useRef(0);
  const incomingMediaChunksRef = useRef<Map<string, {
    messageId: string;
    senderId: string;
    total: number;
    received: number;
    chunks: Array<string | undefined>;
    mime?: string;
    finalizing?: boolean;
  }>>(new Map());

  const socketRef = useRef<WebSocket | null>(null);
  const iceServersRef = useRef<IceServerConfig[]>([]);
  const peersRef = useRef(new Map<string, PeerRecord>());
  const readySignalSocketRef = useRef<WebSocket | null>(null);
  const localMicrophoneStreamRef = useRef<MediaStream | null>(null);
  const localMicrophoneTrackRef = useRef<MediaStreamTrack | null>(null);
  const localScreenStreamRef = useRef<MediaStream | null>(null);
  const analyserRef = useRef<AnalyserNode | null>(null);
  const audioContextRef = useRef<AudioContext | null>(null);
  const microphoneGainRef = useRef<GainNode | null>(null);
  const microphoneNoiseSuppressorRef = useRef<NoiseSuppressorPipeline | null>(null);
  const microphoneSourceStreamRef = useRef<MediaStream | null>(null);
  const audioSettingsRef = useRef(audioSettings);
  const verifiedVoiceSettingsRef = useRef<Partial<Record<VoiceSettingKey, boolean>>>({});
  const resolutionRef = useRef(resolution);
  const fpsRef = useRef(fps);
  const automaticQualityRef = useRef(automaticQuality);
  const adaptiveBitrateRef = useRef(adaptiveBitrate);
  const bitrateMbpsRef = useRef(bitrateMbps);
  const participantVolumesRef = useRef(participantVolumes);
  const screenVolumesRef = useRef(screenVolumes);
  const interfaceSoundsEnabledRef = useRef(interfaceSoundsEnabled);
  const callSoundConnectedRef = useRef(false);
  const endingCallRef = useRef(false);
  const dockRef = useRef<HTMLDivElement>(null);
  const mobileSheetRef = useRef<HTMLDivElement>(null);
  const stageRef = useRef<HTMLElement>(null);
  const roomAppRef = useRef<HTMLDivElement>(null);
  const chatLogRef = useRef<HTMLDivElement>(null);
  const chatComposerRef = useRef<ChatComposerHandle>(null);
  const emojiPickerRef = useRef<HTMLDivElement>(null);
  const emojiPanelRef = useRef<HTMLElement>(null);
  const chatSettingsRef = useRef<HTMLDivElement>(null);
  const chatSettingsPopoverRef = useRef<HTMLElement>(null);
  const desktopDisplayDialogRef = useRef<HTMLElement>(null);
  const qrDialogRef = useRef<HTMLElement>(null);
  const qrOriginRef = useRef<HTMLElement | null>(null);
  const joinInputShellRef = useRef<HTMLDivElement>(null);
  const callErrorTextRef = useRef('');
  const reconnectTimerRef = useRef<number | null>(null);
  const reconnectNowRef = useRef<((force?: boolean) => void) | null>(null);
  const hasJoinedRoomRef = useRef(false);
  const wakeLockRef = useRef<ScreenWakeLock | null>(null);
  const screenSharePendingRef = useRef(false);
  const microphonePendingRef = useRef(false);
  const mediaRequestEpochRef = useRef(0);
  const microphoneRequestIdRef = useRef(0);
  const microphoneRecoveryRequestedRef = useRef(false);
  const microphoneRecoveryTimerRef = useRef<number | null>(null);
  const acquireMicrophoneRef = useRef<(force?: boolean, exactSetting?: VoiceSettingKey) => Promise<boolean>>(async () => false);
  const screenShareRequestIdRef = useRef(0);
  const mobileOverlayHistoryActiveRef = useRef(false);
  const dismissMobileOverlayRef = useRef<() => void>(() => undefined);
  const staleMobileOverlayCleanedRef = useRef(false);
  const fullscreenHideTimerRef = useRef<number | null>(null);
  const fullscreenLastPointerRef = useRef<{ x: number; y: number } | null>(null);
  const fullscreenSuppressMoveUntilRef = useRef(0);
  const fullscreenTouchDraggedRef = useRef(false);
  const fullscreenTouchStartRef = useRef<{ x: number; y: number } | null>(null);
  const skipOverlayHistoryBackRef = useRef(false);

  useEffect(() => {
    if (!joinErrorRevision) return undefined;
    const shell = joinInputShellRef.current;
    if (!shell) return undefined;
    shell.classList.remove('is-shaking');
    void shell.offsetWidth;
    shell.classList.add('is-shaking');
    const shakeDuration = motionMilliseconds('--shake-dur', 400);
    const timer = window.setTimeout(() => shell.classList.remove('is-shaking'), shakeDuration + 20);
    return () => window.clearTimeout(timer);
  }, [joinErrorRevision]);

  useEffect(() => {
    if (staleMobileOverlayCleanedRef.current) return;
    staleMobileOverlayCleanedRef.current = true;
    const historyState = window.history.state;
    if (!historyState || typeof historyState !== 'object' || !('__screenlinkMobileOverlay' in historyState)) return;
    if (window.history.length > 1) {
      window.history.back();
      return;
    }
    const cleanedState = { ...historyState };
    delete cleanedState.__screenlinkMobileOverlay;
    window.history.replaceState(cleanedState, '', window.location.href);
  }, []);

  useEffect(() => {
    profileRef.current = profile;
    const localAvatar = AVATARS.some(item => item.id === profile.avatar) ? profile.avatar : 'orbit';
    writeStorage('localStorage', PROFILE_KEY, JSON.stringify({ ...profile, avatar: localAvatar }));
  }, [profile]);
  useEffect(() => { sessionRef.current = session; }, [session]);
  useEffect(() => { participantsRef.current = participants; }, [participants]);
  useEffect(() => { microphoneEnabledRef.current = microphoneEnabled; }, [microphoneEnabled]);
  useEffect(() => { sharingRef.current = sharing; }, [sharing]);
  useEffect(() => { playbackEnabledRef.current = playbackEnabled; }, [playbackEnabled]);
  useEffect(() => { chatMessagesRef.current = chatMessages; }, [chatMessages]);
  useEffect(() => {
    writeStorage('localStorage', CHAT_APPEARANCE_KEY, JSON.stringify(chatAppearance));
  }, [chatAppearance]);
  useEffect(() => {
    audioSettingsRef.current = audioSettings;
    writeStorage('localStorage', AUDIO_SETTINGS_KEY, JSON.stringify(audioSettings));
  }, [audioSettings]);
  useEffect(() => {
    if (audioSettings.outputDeviceId) void setInterfaceSoundOutputDevice(audioSettings.outputDeviceId);
  }, []);
  useEffect(() => { resolutionRef.current = resolution; }, [resolution]);
  useEffect(() => { fpsRef.current = fps; }, [fps]);
  useEffect(() => { automaticQualityRef.current = automaticQuality; }, [automaticQuality]);
  useEffect(() => { adaptiveBitrateRef.current = adaptiveBitrate; }, [adaptiveBitrate]);
  useEffect(() => { bitrateMbpsRef.current = bitrateMbps; }, [bitrateMbps]);
  useEffect(() => {
    writeStorage('localStorage', VIDEO_SETTINGS_KEY, JSON.stringify({
      automaticQuality,
      resolution,
      fps,
      adaptiveBitrate,
      bitrateMbps,
      maxParticipants
    } satisfies StoredVideoSettings));
  }, [adaptiveBitrate, automaticQuality, bitrateMbps, fps, maxParticipants, resolution]);
  useEffect(() => { participantVolumesRef.current = participantVolumes; }, [participantVolumes]);
  useEffect(() => { screenVolumesRef.current = screenVolumes; }, [screenVolumes]);
  useEffect(() => {
    interfaceSoundsEnabledRef.current = interfaceSoundsEnabled;
    writeStorage('localStorage', INTERFACE_SOUNDS_KEY, String(interfaceSoundsEnabled));
  }, [interfaceSoundsEnabled]);
  useEffect(() => {
    const unlock = () => {
      if (interfaceSoundsEnabledRef.current) void unlockInterfaceSounds();
    };
    const resumeWhenVisible = () => {
      if (document.visibilityState === 'visible') unlock();
    };
    document.addEventListener('pointerdown', unlock, { capture: true, passive: true });
    document.addEventListener('pointerup', unlock, { capture: true, passive: true });
    document.addEventListener('touchend', unlock, { capture: true, passive: true });
    document.addEventListener('click', unlock, { capture: true, passive: true });
    document.addEventListener('keydown', unlock, { capture: true });
    document.addEventListener('visibilitychange', resumeWhenVisible);
    return () => {
      document.removeEventListener('pointerdown', unlock, { capture: true });
      document.removeEventListener('pointerup', unlock, { capture: true });
      document.removeEventListener('touchend', unlock, { capture: true });
      document.removeEventListener('click', unlock, { capture: true });
      document.removeEventListener('keydown', unlock, { capture: true });
      document.removeEventListener('visibilitychange', resumeWhenVisible);
    };
  }, []);
  useEffect(() => {
    writeStorage('localStorage', INTERFACE_MOTION_KEY, String(animationsEnabled));
  }, [animationsEnabled]);
  useEffect(() => {
    const bridge = window.screenLinkDesktop;
    if (!bridge?.getUpdateState || !bridge.onUpdateState) return;
    let active = true;
    void bridge.getUpdateState().then(state => {
      if (active) setDesktopUpdate(state);
    }).catch(() => undefined);
    const unsubscribe = bridge.onUpdateState(state => {
      if (active) setDesktopUpdate(state);
    });
    return () => {
      active = false;
      unsubscribe?.();
    };
  }, []);
  useEffect(() => {
    const bridge = window.screenLinkDesktop;
    if (!bridge?.onDisplayPickerState) return;
    return bridge.onDisplayPickerState(state => {
      setDesktopDisplaySelectionPending(false);
      if (!state.open) {
        setDesktopDisplayPickerOpen(false);
        return;
      }
      const sources = Array.isArray(state.sources) ? state.sources : [];
      setDesktopDisplaySources(sources);
      setDesktopSystemAudioAvailable(Boolean(state.systemAudioAvailable));
      setDesktopDisplayFilter(sources.some(source => source.kind === 'screen') ? 'screen' : 'window');
      setDesktopDisplayPickerOpen(true);
    });
  }, []);
  useEffect(() => {
    setFocusedScreenId(current => {
      if (!current) return null;
      const activeShares = Object.values(participants).filter(participant => participant.connected && participant.sharing);
      return activeShares.length > 1 && activeShares.some(participant => participant.id === current) ? current : null;
    });
  }, [participants]);
  useEffect(() => { profileNameDraftRef.current = profileNameDraft; }, [profileNameDraft]);
  useEffect(() => { profileStatusDraftRef.current = profileStatusDraft; }, [profileStatusDraft]);
  useLayoutEffect(() => {
    chatOpenRef.current = chatOpen;
    if (!chatOpen) return;
    chatStickToBottomRef.current = true;
    setUnreadMessages(0);
    setNewMessagesBelow(0);
    const log = chatLogRef.current;
    if (log) log.scrollTop = log.scrollHeight;
  }, [chatOpen]);

  useEffect(() => {
    let cancelled = false;
    void fetch('/runtime-config', { cache: 'no-store' })
      .then(response => response.ok ? response.json() as Promise<RuntimeConfig> : Promise.reject(new Error('runtime config unavailable')))
      .then(config => {
        if (cancelled) return;
        setShareOrigin(normalizedShareOrigin(config.viewerOrigin));
        setTurnAvailable(Boolean(config.turnEnabled));
      })
      .catch(() => undefined);
    return () => { cancelled = true; };
  }, []);

  useEffect(() => {
    const query = window.matchMedia(COMPACT_LAYOUT_QUERY);
    const syncViewport = () => setMobile(query.matches);
    syncViewport();
    query.addEventListener('change', syncViewport);
    return () => query.removeEventListener('change', syncViewport);
  }, []);

  useEffect(() => {
    const query = window.matchMedia(PHONE_LAYOUT_QUERY);
    const syncViewport = () => setPhone(query.matches);
    syncViewport();
    query.addEventListener('change', syncViewport);
    return () => query.removeEventListener('change', syncViewport);
  }, []);

  useEffect(() => {
    const app = roomAppRef.current;
    if (!phone || !app) {
      setChatInputFocused(false);
      return;
    }
    const viewport = window.visualViewport;
    const syncVisualViewport = () => {
      const height = Math.max(1, Math.round(viewport?.height ?? window.innerHeight));
      const offsetTop = Math.max(0, Math.round(viewport?.offsetTop ?? 0));
      app.style.setProperty('--room-visual-viewport-height', `${height}px`);
      app.style.setProperty('--room-visual-viewport-top', `${offsetTop}px`);
    };
    syncVisualViewport();
    viewport?.addEventListener('resize', syncVisualViewport);
    viewport?.addEventListener('scroll', syncVisualViewport);
    window.addEventListener('resize', syncVisualViewport);
    return () => {
      viewport?.removeEventListener('resize', syncVisualViewport);
      viewport?.removeEventListener('scroll', syncVisualViewport);
      window.removeEventListener('resize', syncVisualViewport);
      app.style.removeProperty('--room-visual-viewport-height');
      app.style.removeProperty('--room-visual-viewport-top');
    };
  }, [phone]);

  useLayoutEffect(() => {
    if (!chatOpen) return;
    const syncInputHeight = () => chatComposerRef.current?.resize();
    syncInputHeight();
    window.addEventListener('resize', syncInputHeight);
    return () => {
      window.removeEventListener('resize', syncInputHeight);
    };
  }, [chatOpen, phone]);

  useEffect(() => {
    if (!session && (drawerTab === 'chat' || drawerTab === 'room')) {
      setDrawerTab(null);
    }
  }, [drawerTab, session]);

  useEffect(() => {
    if ((!audioMenuOpen && !settingsOpen) || !navigator.mediaDevices?.enumerateDevices) return;
    void navigator.mediaDevices.enumerateDevices().then(setAudioDevices).catch(() => setAudioDevices([]));
  }, [audioMenuOpen, microphoneEnabled, settingsOpen]);

  useEffect(() => {
    if (!audioMenuOpen && !screenMenuOpen && !moreMenuOpen && !leaveMenuOpen) return;
    const dismiss = (event: PointerEvent) => {
      const target = event.target as Node;
      if (!dockRef.current?.contains(target) && !mobileSheetRef.current?.contains(target)) {
        if (phone) dismissMobileOverlayRef.current();
        else {
          setAudioMenuOpen(false);
          setScreenMenuOpen(false);
          setMoreMenuOpen(false);
          setLeaveMenuOpen(false);
        }
      }
    };
    document.addEventListener('pointerdown', dismiss);
    return () => document.removeEventListener('pointerdown', dismiss);
  }, [audioMenuOpen, leaveMenuOpen, moreMenuOpen, phone, screenMenuOpen]);

  useEffect(() => {
    if (!emojiOpen) return;
    const dismiss = (event: PointerEvent) => {
      const target = event.target as Node;
      if (!emojiPickerRef.current?.contains(target) && !emojiPanelRef.current?.contains(target)) {
        if (phone) dismissMobileOverlayRef.current();
        else setEmojiOpen(false);
      }
    };
    document.addEventListener('pointerdown', dismiss);
    return () => document.removeEventListener('pointerdown', dismiss);
  }, [emojiOpen, phone]);

  useEffect(() => {
    if (!chatSettingsOpen || phone) return;
    const dismiss = (event: PointerEvent) => {
      const target = event.target as Node;
      if (!chatSettingsRef.current?.contains(target) && !chatSettingsPopoverRef.current?.contains(target)) {
        setChatSettingsOpen(false);
      }
    };
    document.addEventListener('pointerdown', dismiss);
    return () => document.removeEventListener('pointerdown', dismiss);
  }, [chatSettingsOpen, phone]);

  useEffect(() => {
    if (!session?.invite.token) {
      setQrCode('');
      setQrOpen(false);
      return;
    }
    if (!qrOpen) return;
    let cancelled = false;
    void import('qrcode')
      .then(({ default: QRCode }) => QRCode.toDataURL(groupInviteUrl(session.invite, shareOrigin), {
        width: 720,
        margin: 2,
        color: { dark: '#0d0d0d', light: '#ffffff' },
        errorCorrectionLevel: 'M'
      }))
      .then(value => { if (!cancelled) setQrCode(value); })
      .catch(() => { if (!cancelled) setQrCode(''); });
    return () => { cancelled = true; };
  }, [qrOpen, session?.invite.roomId, session?.invite.token, shareOrigin]);

  useEffect(() => {
    let cancelled = false;
    const revisionAtLoad = profileEditRevisionRef.current;
    void loadStoredProfile().then(stored => {
      if (cancelled || !stored || profileEditRevisionRef.current !== revisionAtLoad) return;
      const restored = {
        ...profileRef.current,
        name: normalizeName(stored.name),
        avatar: normalizeAvatar(stored.avatar),
        status: normalizeStatus(stored.status)
      };
      profileRef.current = restored;
      profileNameDraftRef.current = restored.name;
      profileStatusDraftRef.current = restored.status;
      setProfile(restored);
      setProfileNameDraft(restored.name);
      setProfileStatusDraft(restored.status);
    }).catch(() => undefined).finally(() => {
      if (!cancelled) setProfileStorageReady(true);
    });
    return () => { cancelled = true; };
  }, []);

  useEffect(() => {
    if (!profileStorageReady) return;
    setProfileSaveState('saving');
    const timer = window.setTimeout(() => {
      void saveStoredProfile({ name: profile.name, avatar: profile.avatar, status: profile.status })
        .then(() => setProfileSaveState('saved'))
        .catch(() => setProfileSaveState('error'));
    }, 350);
    return () => window.clearTimeout(timer);
  }, [profile, profileStorageReady]);

  useEffect(() => {
    const dismissOverlays = (event: KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && event.key === ',' && !event.altKey) {
        if (event.defaultPrevented || document.querySelector('.sl-shortcuts-modal:not([inert]), .qr-modal:not([inert]), .desktop-display-picker:not([inert])')) return;
        event.preventDefault();
        setSettingsOpen(open => !open);
        return;
      }
      if (event.key !== 'Escape' || event.defaultPrevented) return;
      if (settingsOpen) {
        commitProfileName();
        commitProfileStatus();
        setSettingsOpen(false);
        return;
      }
      if (phone && (qrOpen || emojiOpen || chatSettingsOpen || audioMenuOpen || screenMenuOpen || moreMenuOpen || leaveMenuOpen || drawerTab !== null)) {
        dismissMobileOverlayRef.current();
        return;
      }
      if (qrOpen) {
        setQrOpen(false);
        return;
      }
      if (emojiOpen) {
        setEmojiOpen(false);
        return;
      }
      if (chatSettingsOpen) {
        setChatSettingsOpen(false);
        return;
      }
      if (audioMenuOpen || screenMenuOpen || moreMenuOpen || leaveMenuOpen) {
        setAudioMenuOpen(false);
        setScreenMenuOpen(false);
        setMoreMenuOpen(false);
        setLeaveMenuOpen(false);
        return;
      }
      if (pseudoFullscreen) {
        setPseudoFullscreen(false);
        return;
      }
      if (drawerTab !== null && mobile) setDrawerTab(null);
    };
    document.addEventListener('keydown', dismissOverlays);
    return () => document.removeEventListener('keydown', dismissOverlays);
  }, [audioMenuOpen, chatSettingsOpen, drawerTab, emojiOpen, leaveMenuOpen, mobile, moreMenuOpen, phone, pseudoFullscreen, qrOpen, screenMenuOpen, settingsOpen]);

  const scrollChatToLatest = useCallback((smooth = false) => {
    const log = chatLogRef.current;
    if (!log) return;
    chatStickToBottomRef.current = true;
    log.scrollTo({ top: log.scrollHeight, behavior: smooth ? preferredScroll(log) : 'instant' });
    setNewMessagesBelow(0);
  }, []);

  const isOwnChatMessage = useCallback((message: ChatMessage) => (
    message.senderId === selfIdRef.current || ownChatMessageIdsRef.current.has(message.id)
  ), []);

  const rememberOwnChatMessage = useCallback((messageId: string) => {
    const ids = ownChatMessageIdsRef.current;
    ids.add(messageId);
    while (ids.size > CHAT_LIMIT) {
      const oldest = ids.values().next().value;
      if (!oldest) break;
      ids.delete(oldest);
    }
    const roomId = sessionRef.current?.invite.roomId;
    if (roomId) saveOwnChatMessageIds(roomId, ids);
  }, []);

  useLayoutEffect(() => {
    if (!chatOpen || !chatStickToBottomRef.current) return;
    scrollChatToLatest(false);
  }, [chatMessages.length, chatOpen, scrollChatToLatest]);

  const appendMessage = useCallback((message: ChatMessage, options?: { persist?: boolean }) => {
    if (seenMessageIdsRef.current.has(message.id)) return;
    seenMessageIdsRef.current.add(message.id);
    const own = isOwnChatMessage(message);
    if (!own && !message.system) {
      if (!chatOpenRef.current) setUnreadMessages(current => Math.min(99, current + 1));
      else if (!chatStickToBottomRef.current) setNewMessagesBelow(current => Math.min(99, current + 1));
    }
    setChatMessages(current => {
      const next = [...current, message].slice(-CHAT_LIMIT);
      chatMessagesRef.current = next;
      if (seenMessageIdsRef.current.size > CHAT_LIMIT * 2) {
        const retained = new Set(next.map(item => item.id));
        for (const id of seenMessageIdsRef.current) if (!retained.has(id)) seenMessageIdsRef.current.delete(id);
      }
      return next;
    });
    const roomId = sessionRef.current?.invite.roomId;
    if (options?.persist !== false && !message.system && roomId) {
      const code = sessionRef.current?.joinCode;
      const generation = roomGenerationRef.current;
      const account = authUserIdRef.current;
      void saveMessage(
        {
          id: message.id,
          conversationId: roomConversationId(roomId),
          senderId: message.senderId,
          senderName: message.senderName || 'Participante',
          text: message.text,
          sentAt: message.sentAt,
          system: false,
          delivery: message.delivery ?? null
        },
        {
          conversationMeta: {
            kind: 'room',
            title: code ? `Sala ${code}` : 'Sala'
          }
        }
      ).then(async result => {
        // History sync and our own echoed messages are never alerts.
        const eligible = () => !own && result.inserted && freshIncoming(message.sentAt) && !appIsForeground() &&
          roomGenerationRef.current === generation && sessionRef.current?.invite.roomId === roomId &&
          authUserIdRef.current === account && !mutedConversationIdsRef.current.has(roomConversationId(roomId));
        if (!eligible() || !await claimIncomingAlert('room:' + message.id) || !eligible()) return;
        if (interfaceSoundsEnabledRef.current && playbackEnabledRef.current && audioSettingsRef.current.outputVolume > 0)
          void playCallSound('messageReceived', audioSettingsRef.current.outputVolume / 100);
        showSystemAlert('message');
      }).catch(() => undefined);
    }
  }, [isOwnChatMessage]);

  const mergeChatHistory = useCallback((history: ChatMessage[]) => {
    const incoming = history.filter(message => !seenMessageIdsRef.current.has(message.id));
    if (!incoming.length) return;
    for (const message of incoming) seenMessageIdsRef.current.add(message.id);
    setChatMessages(current => {
      const merged = [...current, ...incoming.map(message => isOwnChatMessage(message) ? { ...message, delivery: message.delivery ?? ('delivered' as const) } : message)]
        .sort((left, right) => left.sentAt - right.sentAt || left.id.localeCompare(right.id))
        .slice(-CHAT_LIMIT);
      chatMessagesRef.current = merged;
      const retained = new Set(merged.map(message => message.id));
      for (const id of seenMessageIdsRef.current) if (!retained.has(id)) seenMessageIdsRef.current.delete(id);
      return merged;
    });
  }, [isOwnChatMessage]);

  const updateChatDelivery = useCallback((messageId: string, delivery: ChatDelivery) => {
    setChatMessages(current => {
      let changed = false;
      const next = current.map(message => {
        if (message.id !== messageId || message.delivery === delivery) return message;
        changed = true;
        return { ...message, delivery };
      });
      if (changed) chatMessagesRef.current = next;
      return changed ? next : current;
    });
    void updateDelivery(messageId, delivery).catch(() => undefined);
  }, []);

  const acknowledgeChatDelivery = useCallback((messageId: string, peerId: string) => {
    const pending = pendingChatMessagesRef.current.get(messageId);
    if (!pending || !pending.awaiting.delete(peerId)) return;
    if (pending.awaiting.size) return;
    pendingChatMessagesRef.current.delete(messageId);
    updateChatDelivery(messageId, 'delivered');
  }, [updateChatDelivery]);

  const settleDepartedChatRecipient = useCallback((peerId: string) => {
    for (const [messageId, pending] of pendingChatMessagesRef.current) {
      if (!pending.awaiting.delete(peerId) || pending.awaiting.size) continue;
      pendingChatMessagesRef.current.delete(messageId);
      updateChatDelivery(messageId, 'sent');
    }
  }, [updateChatDelivery]);

  const failPendingChat = useCallback(() => {
    const messageIds = [...pendingChatMessagesRef.current.keys()];
    pendingChatMessagesRef.current.clear();
    for (const messageId of messageIds) updateChatDelivery(messageId, 'failed');
  }, [updateChatDelivery]);

  const transmitPendingChat = useCallback((messageId: string, force = false) => {
    const pending = pendingChatMessagesRef.current.get(messageId);
    if (!pending) return;
    const now = Date.now();
    if (!force && now - pending.lastAttemptAt < CHAT_RETRY_INTERVAL_MS) return;

    const connectedIds = new Set(Object.values(participantsRef.current)
      .filter(participant => participant.connected && participant.id !== selfIdRef.current)
      .map(participant => participant.id));
    for (const peerId of pending.awaiting) if (!connectedIds.has(peerId)) pending.awaiting.delete(peerId);
    if (!pending.awaiting.size) {
      pendingChatMessagesRef.current.delete(messageId);
      updateChatDelivery(messageId, 'sent');
      return;
    }

    pending.attempts += 1;
    pending.lastAttemptAt = now;
    let transportAccepted = false;
    let missingDirectChannel = false;
    // O formato cru mantém compatibilidade durante deploys em que uma aba ainda roda a versão anterior.
    const payload = chatWireMessage(pending.message);
    for (const peerId of pending.awaiting) {
      const channel = peersRef.current.get(peerId)?.chatChannel ?? null;
      if (sendChatChannelPayload(channel, payload)) transportAccepted = true;
      else missingDirectChannel = true;
    }
    if (missingDirectChannel && !pending.fallbackAccepted) {
      pending.fallbackAccepted = send(socketRef.current, { type: 'chat-fallback', message: chatWireMessage(pending.message) });
      transportAccepted ||= pending.fallbackAccepted;
    }
    if (transportAccepted || pending.fallbackAccepted) updateChatDelivery(messageId, 'sent');
    if (now - pending.firstAttemptAt >= CHAT_FAILURE_TIMEOUT_MS) {
      pendingChatMessagesRef.current.delete(messageId);
      updateChatDelivery(messageId, 'failed');
    }
  }, [updateChatDelivery]);

  const flushPendingChat = useCallback(() => {
    for (const messageId of pendingChatMessagesRef.current.keys()) transmitPendingChat(messageId, true);
  }, [transmitPendingChat]);

  useEffect(() => {
    if (!session) return;
    const timer = window.setInterval(() => flushPendingChat(), CHAT_RETRY_INTERVAL_MS);
    return () => window.clearInterval(timer);
  }, [flushPendingChat, session]);

  const systemMessage = useCallback((text: string) => {
    appendMessage({ id: `system-${Date.now()}-${randomSecret(4)}`, senderId: 'system', senderName: '', text, sentAt: Date.now(), system: true });
  }, [appendMessage]);

  const updateParticipant = useCallback((participant: RoomParticipant) => {
    const next = { ...participantsRef.current, [participant.id]: participant };
    participantsRef.current = next;
    setParticipants(next);
  }, []);

  const updateSelfMediaState = useCallback((next: { sharing?: boolean; microphoneEnabled?: boolean } = {}) => {
    const id = selfIdRef.current;
    if (id) {
      const self = participantsRef.current[id];
      if (self) {
        const updated = { ...participantsRef.current, [id]: { ...self, sharing: next.sharing ?? sharingRef.current, microphoneEnabled: next.microphoneEnabled ?? microphoneEnabledRef.current } };
        participantsRef.current = updated;
        setParticipants(updated);
      }
    }
    send(socketRef.current, {
      type: 'participant-state',
      profile: profileRef.current,
      sharing: next.sharing ?? sharingRef.current,
      microphoneEnabled: next.microphoneEnabled ?? microphoneEnabledRef.current
    });
  }, []);

  useEffect(() => {
    const id = selfIdRef.current;
    if (!profileStorageReady || !id || !participantsRef.current[id]) return;
    updateParticipant({ ...participantsRef.current[id], ...profileRef.current });
    updateSelfMediaState();
  }, [profile, profileStorageReady, updateParticipant, updateSelfMediaState]);

  const playSound = useCallback((name: InterfaceSoundName) => {
    if (!interfaceSoundsEnabledRef.current) return;
    void playCallSound(name, audioSettingsRef.current.outputVolume / 100);
  }, []);

  useEffect(() => {
    const device: RoomProfile['device'] = isMobileDevice() ? 'mobile' : 'desktop';
    if (profileRef.current.device === device) return;
    const updated = { ...profileRef.current, device };
    profileRef.current = updated;
    setProfile(updated);
    const id = selfIdRef.current;
    if (id && participantsRef.current[id]) updateParticipant({ ...participantsRef.current[id], ...updated });
    updateSelfMediaState();
  }, [mobile, updateParticipant, updateSelfMediaState]);

  const incomingAlert = useCallback(async (kind: IncomingAlertKind, owner: string, eventId: string, convId: string) => {
    const eligible = () => authUserIdRef.current === owner && !mutedConversationIdsRef.current.has(convId) &&
      !(kind === 'message' && activeViewRef.current === 'dm' &&
        activeDmScopeKeyRef.current === makeDmScopeKey(owner, convId) && appIsForeground());
    if (!eligible() || !await claimIncomingAlert(owner + ':' + kind + ':' + eventId) || !eligible()) return;
    if (playbackEnabledRef.current && audioSettingsRef.current.outputVolume > 0) playSound(kind === 'message' ? 'messageReceived' : 'incomingInvite');
    showSystemAlert(kind);
  }, [playSound]);

  const attachChatChannel = useCallback((record: PeerRecord, channel: RTCDataChannel) => {
    record.chatChannel = channel;
    let receivedWindowStartedAt = Date.now();
    let receivedInWindow = 0;
    const opened = () => {
      sendChatHistory(channel, chatMessagesRef.current, selfIdRef.current);
      flushPendingChat();
    };
    channel.onopen = opened;
    channel.onmessage = event => {
      if (typeof event.data !== 'string' || chatPayloadSize(event.data) > CHAT_CHANNEL_PAYLOAD_LIMIT) return;
      const now = Date.now();
      if (now - receivedWindowStartedAt >= 10_000) {
        receivedWindowStartedAt = now;
        receivedInWindow = 0;
      }
      receivedInWindow += 1;
      if (receivedInWindow > 60) return;
      try {
        const incoming = JSON.parse(event.data) as Partial<ChatChannelPayload> & Partial<ChatWireMessage>;
        if (incoming.type === 'chat-ack') {
          const messageId = normalizeChatId(incoming.messageId);
          if (messageId) acknowledgeChatDelivery(messageId, record.id);
          return;
        }
        if (incoming.type === 'chat-history') {
          if (!Array.isArray(incoming.messages)) return;
          const participant = participantsRef.current[record.id];
          const history = incoming.messages.slice(-CHAT_LIMIT)
            .filter(message => normalizeChatId(message?.senderId) === record.id)
            .map(message => normalizeChatWireMessage(message, { id: record.id, name: participant?.name || 'Participante' }))
            .filter((message): message is ChatMessage => Boolean(message));
          mergeChatHistory(history);
          return;
        }
        const participant = participantsRef.current[record.id];
        const message = normalizeChatWireMessage(incoming.type === 'chat-message' ? incoming.message : incoming, {
          id: record.id,
          name: participant?.name || 'Participante'
        });
        if (!message) return;
        appendMessage(message);
        if (!sendChatChannelPayload(channel, { type: 'chat-ack', messageId: message.id })) {
          send(socketRef.current, { type: 'chat-ack', targetId: record.id, messageId: message.id });
        }
      } catch {
        // Mensagens inválidas não afetam a chamada.
      }
    };
    channel.onclose = () => { if (record.chatChannel === channel) record.chatChannel = null; };
    if (channel.readyState === 'open') queueMicrotask(opened);
  }, [acknowledgeChatDelivery, appendMessage, flushPendingChat, mergeChatHistory]);

  const refreshScreenDeliveryState = useCallback((overrideHasSourceAudio?: boolean) => {
    const stream = localScreenStreamRef.current;
    if (!sharingRef.current || !stream) {
      failedScreenVideoPeersRef.current.clear();
      failedScreenAudioPeersRef.current.clear();
      screenSourceAudioLiveRef.current = false;
      setScreenDeliveryInfo(prev => (prev.status === 'idle' ? prev : IDLE_SCREEN_DELIVERY));
      return;
    }
    const connectedPeerIds = [...peersRef.current.values()]
      .filter(peer => peer.pc.connectionState !== 'closed' && peer.pc.connectionState !== 'failed')
      .map(peer => peer.id);
    const connectedSet = new Set(connectedPeerIds);
    for (const id of [...failedScreenVideoPeersRef.current]) {
      if (!connectedSet.has(id)) failedScreenVideoPeersRef.current.delete(id);
    }
    for (const id of [...failedScreenAudioPeersRef.current]) {
      if (!connectedSet.has(id)) failedScreenAudioPeersRef.current.delete(id);
    }
    const audioTrack = stream.getAudioTracks()[0] ?? null;
    const hasSourceAudio = overrideHasSourceAudio !== undefined
      ? overrideHasSourceAudio
      : Boolean(audioTrack && audioTrack.readyState === 'live');
    screenSourceAudioLiveRef.current = hasSourceAudio;
    const next = evaluateScreenDeliveryState({
      capturing: true,
      hasSourceAudio,
      connectedPeerIds,
      failedVideoPeerIds: [...failedScreenVideoPeersRef.current],
      failedAudioPeerIds: [...failedScreenAudioPeersRef.current]
    });
    setScreenDeliveryInfo(prev => (
      prev.status === next.status &&
      prev.sourceAudioActive === next.sourceAudioActive &&
      prev.failedVideoCount === next.failedVideoCount &&
      prev.failedAudioCount === next.failedAudioCount &&
      prev.summaryLabel === next.summaryLabel
        ? prev
        : next
    ));
  }, []);

  const destroyPeer = useCallback((peerId: string) => {
    const record = peersRef.current.get(peerId);
    if (!record) return;
    peersRef.current.delete(peerId);
    failedScreenVideoPeersRef.current.delete(peerId);
    failedScreenAudioPeersRef.current.delete(peerId);
    if (record.recoveryTimer !== null) window.clearTimeout(record.recoveryTimer);
    if (record.offerTimer !== null) window.clearTimeout(record.offerTimer);
    if (record.syncMediaTimer !== null) window.clearTimeout(record.syncMediaTimer);
    record.syncMediaTimer = null;
    record.chatChannel?.close();
    record.callAudio?.remove();
    record.screenAudio?.remove();
    record.pc.ontrack = null;
    record.pc.onicecandidate = null;
    record.pc.onconnectionstatechange = null;
    record.pc.ondatachannel = null;
    if (record.screenVideoReceiver) {
      record.screenVideoReceiver.track.onmute = null;
      record.screenVideoReceiver.track.onunmute = null;
    }
    record.pc.close();
    const remainingActivePeers = [...peersRef.current.values()].filter(peer => peer.pc.connectionState !== 'closed' && peer.pc.connectionState !== 'failed');
    const remainingPeerCount = Math.max(1, remainingActivePeers.length);
    const activeResolution = automaticQualityRef.current ? 720 : resolutionRef.current;
    const activeFps = automaticQualityRef.current ? 30 : fpsRef.current;
    const worstNetworkLevel = Math.max(0, ...remainingActivePeers.map(peer => peer.networkLevel));
    setScreenContentHint(localScreenStreamRef.current?.getVideoTracks()[0], activeFps, remainingPeerCount, adaptiveBitrateRef.current ? worstNetworkLevel : 0);
    if (sharingRef.current && remainingActivePeers.length > 0) {
      for (const peer of remainingActivePeers) {
        if (!peer.screenVideoSender?.track || peer.configuredPeerCount === remainingPeerCount) continue;
        void configureScreenSender(peer.screenVideoSender, activeResolution, activeFps, adaptiveBitrateRef.current, bitrateMbpsRef.current, remainingPeerCount, adaptiveBitrateRef.current ? peer.networkLevel : 0)
          .then(() => { peer.configuredPeerCount = remainingPeerCount; });
      }
    }
    if (sharingRef.current) refreshScreenDeliveryState();
    setPeerVersion(version => version + 1);
  }, [refreshScreenDeliveryState]);

  const markPlaybackBlocked = useCallback(() => {
    if (!playbackEnabledRef.current) return;
    playbackEnabledRef.current = false;
    setPlaybackEnabled(false);
    for (const peer of peersRef.current.values()) {
      if (peer.callAudio) peer.callAudio.muted = true;
      if (peer.screenAudio) peer.screenAudio.muted = true;
    }
    setError('O navegador bloqueou o áudio automático. Clique em Áudio para ouvir a chamada.');
  }, []);

  const isCurrentPeer = useCallback((record: PeerRecord) =>
    peersRef.current.get(record.id) === record && !!sessionRef.current &&
    hasJoinedRoomRef.current && !endingCallRef.current && record.pc.signalingState !== 'closed', []);

  const readySocket = useCallback(() => {
    const socket = socketRef.current;
    return socket === readySignalSocketRef.current && socket?.readyState === WebSocket.OPEN ? socket : null;
  }, []);

  const clearPeerOffer = useCallback((record: PeerRecord) => {
    if (record.offerTimer !== null) window.clearTimeout(record.offerTimer);
    record.offerTimer = null;
    record.offerSentAt = null;
    record.offerSocket = null;
  }, []);

  const withPeerSignal = useCallback((record: PeerRecord, work: () => Promise<void>) => {
    // Only the same remote's SDP operations are serialized; other peers/media keep running.
    const next = record.signalWork.then(() => isCurrentPeer(record) ? work() : undefined);
    record.signalWork = next.catch(() => undefined);
    return next;
  }, [isCurrentPeer]);

  const requestPeerOffer = useCallback(function requestOffer(record: PeerRecord, restart: boolean): Promise<void> {
    const socket = readySocket();
    if (!socket || !isCurrentPeer(record)) return Promise.resolve();
    const current = () => isCurrentPeer(record) && readySocket() === socket;
    return withPeerSignal(record, async () => {
      if (!current()) return;
      if (restart && record.recoveryAttempts >= MAX_PEER_ICE_RESTARTS) {
        if (record.pc.connectionState !== 'connected' && !record.recoveryExhausted) {
          record.recoveryExhausted = true;
          setError(PEER_RECOVERY_EXHAUSTED);
        }
        return;
      }
      const pc = record.pc;
      if (pc.signalingState === 'have-local-offer') {
        // A new socket cannot receive the previous socket's lost answer. On the same
        // socket let a live offer complete instead of rolling it back on roster updates.
        if (shouldWaitForPeerAnswer(record.offerSocket, socket, record.offerSentAt, performance.now())) return;
        await pc.setLocalDescription({ type: 'rollback' });
        clearPeerOffer(record);
      }
      if (!current() || pc.signalingState !== 'stable') return;
      if (!pc.getTransceivers().length) {
        const call = pc.addTransceiver(localMicrophoneTrackRef.current ?? 'audio', { direction: 'sendrecv' });
        const video = pc.addTransceiver(localScreenStreamRef.current?.getVideoTracks()[0] ?? 'video', { direction: 'sendrecv' });
        const audio = pc.addTransceiver(localScreenStreamRef.current?.getAudioTracks()[0] ?? 'audio', { direction: 'sendrecv' });
        preferScreenVideoCodecs(video);
        record.callAudioSender = call.sender;
        record.callAudioReceiver = call.receiver;
        record.screenVideoSender = video.sender;
        record.screenVideoReceiver = video.receiver;
        record.screenAudioSender = audio.sender;
        record.screenAudioReceiver = audio.receiver;
      }
      if (!record.chatChannel) attachChatChannel(record, pc.createDataChannel('room-chat', { ordered: true }));
      if (restart) record.recoveryAttempts += 1;
      // A replacement peer already has fresh ICE credentials. Restarting its first
      // offer can make pooled candidates refer to a different ICE generation.
      const restartExistingIce = restart && pc.currentLocalDescription !== null;
      const offer = await pc.createOffer(restartExistingIce ? { iceRestart: true } : undefined);
      if (!current()) return;
      await setEnhancedLocalDescription(pc, offer);
      if (!current() || !send(socket, {
        type: 'peer-signal', targetId: record.id, kind: 'offer', sdp: pc.localDescription ?? offer
      })) {
        if (isCurrentPeer(record) && pc.localDescription?.type === 'offer') await pc.setLocalDescription({ type: 'rollback' });
        return;
      }
      record.offerSocket = socket;
      const sentAt = performance.now();
      record.offerSentAt = sentAt;
      record.offerTimer = window.setTimeout(() => {
        record.offerTimer = null;
        // Let an answer already queued on this socket settle before expiring it.
        void withPeerSignal(record, async () => {
          if (!current() || record.offerSocket !== socket || record.offerSentAt !== sentAt) return;
          // If initial negotiation never finished, start a clean peer. Once a
          // connection has been live, keep the peer and restart only ICE.
          const target = !record.everConnected && record.recoveryAttempts < MAX_PEER_ICE_RESTARTS
            ? record.replaceCurrentInstance()
            : record;
          if (target) void requestOffer(target, true).catch(() => undefined);
        }).catch(() => undefined);
      }, PEER_OFFER_ANSWER_MS + 25);
    });
  }, [attachChatChannel, clearPeerOffer, isCurrentPeer, readySocket, withPeerSignal]);

  const syncPeerMedia = useCallback(async (record: PeerRecord) => {
    if (!isCurrentPeer(record)) return;
    if (record.syncMediaTimer !== null) {
      window.clearTimeout(record.syncMediaTimer);
      record.syncMediaTimer = null;
    }
    const transceivers = record.pc.getTransceivers();
    const audio = transceivers.filter(item => item.receiver.track.kind === 'audio');
    const video = transceivers.filter(item => item.receiver.track.kind === 'video');
    const call = audio[0];
    const screenAudio = audio[1];
    const screenVideo = video[0];
    if (!call || !screenAudio || !screenVideo) return;
    // Transceivers criados implicitamente ao receber uma oferta começam como recvonly.
    // A direção precisa ser corrigida antes do createAnswer para permitir envio nos dois sentidos.
    call.direction = 'sendrecv';
    screenVideo.direction = 'sendrecv';
    screenAudio.direction = 'sendrecv';
    if (record.pc.signalingState === 'have-remote-offer') {
      preferScreenVideoCodecs(screenVideo);
    }
    record.callAudioSender = call.sender;
    record.screenAudioSender = screenAudio.sender;
    record.screenVideoSender = screenVideo.sender;
    record.callAudioReceiver = call.receiver;
    record.screenAudioReceiver = screenAudio.receiver;
    record.screenVideoReceiver = screenVideo.receiver;
    const desiredCallTrack = localMicrophoneTrackRef.current;
    const desiredScreenVideoTrack = localScreenStreamRef.current?.getVideoTracks()[0] ?? null;
    const desiredScreenAudioTrack = localScreenStreamRef.current?.getAudioTracks()[0] ?? null;
    const replaceTrackIfChanged = (sender: RTCRtpSender, nextTrack: MediaStreamTrack | null, failureSet?: Set<string>) => {
      if (sender.track === nextTrack) return Promise.resolve();
      return sender.replaceTrack(nextTrack)
        .then(() => { failureSet?.delete(record.id); })
        .catch(() => { if (sharingRef.current && nextTrack) failureSet?.add(record.id); });
    };
    await Promise.all([
      replaceTrackIfChanged(call.sender, desiredCallTrack),
      replaceTrackIfChanged(screenVideo.sender, desiredScreenVideoTrack, failedScreenVideoPeersRef.current),
      replaceTrackIfChanged(screenAudio.sender, desiredScreenAudioTrack, failedScreenAudioPeersRef.current)
    ]);
    if (!isCurrentPeer(record)) return;
    if (sharingRef.current) refreshScreenDeliveryState();
    await configureScreenAudioSender(screenAudio.sender);
    if (!isCurrentPeer(record)) return;
    const activeResolution = automaticQualityRef.current ? 720 : resolutionRef.current;
    const activeFps = automaticQualityRef.current ? 30 : fpsRef.current;
    const activePeers = [...peersRef.current.values()].filter(peer => peer.pc.connectionState !== 'closed' && peer.pc.connectionState !== 'failed');
    const peerCount = Math.max(1, activePeers.length);
    const worstNetworkLevel = Math.max(0, ...activePeers.map(peer => peer.networkLevel));
    setScreenContentHint(desiredScreenVideoTrack ?? undefined, activeFps, peerCount, adaptiveBitrateRef.current ? worstNetworkLevel : 0);
    const peersToConfigure = activePeers.filter(peer => peer === record || (sharingRef.current && peer.configuredPeerCount !== peerCount && Boolean(peer.screenVideoSender?.track)));
    await Promise.all(peersToConfigure.map(async peer => {
      await configureScreenSender(peer.screenVideoSender, activeResolution, activeFps, adaptiveBitrateRef.current, bitrateMbpsRef.current, peerCount, adaptiveBitrateRef.current ? peer.networkLevel : 0);
      peer.configuredPeerCount = peerCount;
    }));
    if (!isCurrentPeer(record)) return;
    const callTrack = call.receiver.track;
    if (!record.callAudio || !(record.callAudio.srcObject instanceof MediaStream) || record.callAudio.srcObject.getAudioTracks()[0]?.id !== callTrack.id) {
      record.callAudio?.remove();
      const audioElement = document.createElement('audio');
      audioElement.autoplay = true;
      audioElement.muted = !playbackEnabledRef.current;
      audioElement.volume = (audioSettingsRef.current.outputVolume / 100) * ((participantVolumesRef.current[record.id] ?? 100) / 100);
      const sinkable = audioElement as HTMLAudioElement & { setSinkId?: (deviceId: string) => Promise<void> };
      if (audioSettingsRef.current.outputDeviceId && sinkable.setSinkId) void sinkable.setSinkId(audioSettingsRef.current.outputDeviceId).catch(() => undefined);
      audioElement.srcObject = mediaStreamWith(callTrack);
      audioElement.dataset.roomPeer = record.id;
      document.body.append(audioElement);
      record.callAudio = audioElement;
      if (playbackEnabledRef.current) void audioElement.play().catch(markPlaybackBlocked);
    }
    const screenAudioTrack = screenAudio.receiver.track;
    if (!record.screenAudio || !(record.screenAudio.srcObject instanceof MediaStream) || record.screenAudio.srcObject.getAudioTracks()[0]?.id !== screenAudioTrack.id) {
      record.screenAudio?.remove();
      const audioElement = document.createElement('audio');
      audioElement.autoplay = true;
      audioElement.muted = !playbackEnabledRef.current;
      audioElement.volume = (audioSettingsRef.current.outputVolume / 100) * ((screenVolumesRef.current[record.id] ?? 100) / 100);
      const sinkable = audioElement as HTMLAudioElement & { setSinkId?: (deviceId: string) => Promise<void> };
      if (audioSettingsRef.current.outputDeviceId && sinkable.setSinkId) void sinkable.setSinkId(audioSettingsRef.current.outputDeviceId).catch(() => undefined);
      audioElement.srcObject = mediaStreamWith(screenAudioTrack);
      audioElement.dataset.roomScreenAudioPeer = record.id;
      document.body.append(audioElement);
      record.screenAudio = audioElement;
      if (playbackEnabledRef.current) void audioElement.play().catch(markPlaybackBlocked);
    }
    const screenVideoTrack = screenVideo.receiver.track;
    for (const track of record.screenStream.getTracks()) record.screenStream.removeTrack(track);
    record.screenStream.addTrack(screenVideoTrack);
    screenVideoTrack.onunmute = () => setPeerVersion(version => version + 1);
    screenVideoTrack.onmute = () => setPeerVersion(version => version + 1);
    setPeerVersion(version => version + 1);
  }, [isCurrentPeer, markPlaybackBlocked, refreshScreenDeliveryState]);

  const scheduleSyncPeerMedia = useCallback((record: PeerRecord) => {
    if (record.syncMediaTimer !== null) return;
    record.syncMediaTimer = window.setTimeout(() => {
      record.syncMediaTimer = null;
      void syncPeerMedia(record).catch(() => undefined);
    }, 0);
  }, [syncPeerMedia]);

  const createPeer = useCallback(function makePeer(peerId: string, replaceExisting = false): PeerRecord {
    const existing = peersRef.current.get(peerId);
    if (existing && existing.pc.connectionState !== 'closed' && !replaceExisting) return existing;
    if (existing) destroyPeer(peerId);
    const pc = new RTCPeerConnection({ iceServers: iceServersRef.current as RTCIceServer[], bundlePolicy: 'max-bundle', iceCandidatePoolSize: 2 });
    const record: PeerRecord = {
      id: peerId,
      pc,
      queuedCandidates: [],
      callAudioSender: null,
      screenVideoSender: null,
      screenAudioSender: null,
      callAudioReceiver: null,
      screenVideoReceiver: null,
      screenAudioReceiver: null,
      chatChannel: null,
      callAudio: null,
      screenAudio: null,
      screenStream: new MediaStream(),
      recoveryTimer: null,
      syncMediaTimer: null,
      recoveryAttempts: 0,
      recoveryExhausted: false,
      replaceCurrentInstance: () => {
        if (!isCurrentPeer(record)) return null;
        const replacement = makePeer(peerId, true);
        replacement.recoveryAttempts = record.recoveryAttempts;
        return replacement;
      },
      offerTimer: null,
      offerSentAt: null,
      offerSocket: null,
      answerSentAt: null,
      everConnected: false,
      signalWork: Promise.resolve(),
      networkLevel: 0,
      poorNetworkSamples: 0,
      healthyNetworkSamples: 0,
      lastNetworkSnapshot: null,
      configuredPeerCount: 0,
      polite: selfIdRef.current.localeCompare(peerId) > 0
    };
    peersRef.current.set(peerId, record);
    pc.onicecandidate = event => {
      if (event.candidate && isCurrentPeer(record)) send(readySocket(), { type: 'peer-signal', targetId: peerId, kind: 'ice-candidate', candidate: event.candidate.toJSON() });
    };
    pc.ontrack = () => { scheduleSyncPeerMedia(record); };
    pc.ondatachannel = event => { if (event.channel.label === 'room-chat') attachChatChannel(record, event.channel); };
    pc.onconnectionstatechange = () => {
      if (pc.connectionState === 'connected') {
        record.everConnected = true;
        if (record.recoveryTimer !== null) window.clearTimeout(record.recoveryTimer);
        record.recoveryTimer = null;
        record.recoveryAttempts = 0;
        record.recoveryExhausted = false;
        setError(error => error === PEER_RECOVERY_EXHAUSTED || error === 'O outro participante está temporariamente offline.' ? '' : error);
      } else if (pc.connectionState === 'disconnected' || pc.connectionState === 'failed') {
        if (record.recoveryTimer !== null) window.clearTimeout(record.recoveryTimer);
        const preferredInitiator = selfIdRef.current.localeCompare(peerId) < 0;
        const delay = pc.connectionState === 'failed'
          ? (preferredInitiator ? 0 : 1_400)
          : (preferredInitiator ? 2_200 : 4_200);
        const retry = () => {
          record.recoveryTimer = null;
          if (!isCurrentPeer(record) || pc.connectionState === 'connected') return;
          // The initial answer may have been lost. Give the offerer time to replace
          // its own pending offer before an unseen answer turns into a second offer.
          const responderWait = !record.everConnected && record.answerSentAt !== null
            ? INITIAL_RESPONDER_GRACE_MS - (performance.now() - record.answerSentAt)
            : 0;
          if (responderWait > 0) {
            record.recoveryTimer = window.setTimeout(retry, responderWait);
            return;
          }
          void requestPeerOffer(record, true).catch(() => undefined);
        };
        record.recoveryTimer = window.setTimeout(retry, delay);
      } else if (pc.connectionState === 'closed') {
        destroyPeer(peerId);
      }
      if (sharingRef.current) refreshScreenDeliveryState();
      setPeerVersion(version => version + 1);
    };
    setPeerVersion(version => version + 1);
    return record;
  }, [attachChatChannel, destroyPeer, isCurrentPeer, readySocket, refreshScreenDeliveryState, requestPeerOffer, scheduleSyncPeerMedia]);

  const repairPeer = useCallback((peerId: string, localResume = false) => {
    if (!readySocket() || peerId === selfIdRef.current || !participantsRef.current[peerId]?.connected) return;
    const existing = peersRef.current.get(peerId);
    if (!existing || existing.pc.connectionState === 'closed') {
      // The endpoint that received room-ready opens new pairs; state updates alone do
      // not proactively offer to a new participant that is already making an offer.
      if (localResume) void requestPeerOffer(createPeer(peerId), false).catch(() => undefined);
      return;
    }
    if (existing.pc.connectionState === 'connected') return;
    if (!localResume && !existing.everConnected && existing.answerSentAt !== null &&
        performance.now() - existing.answerSentAt < INITIAL_RESPONDER_GRACE_MS) return;
    const unhealthy = existing.pc.connectionState === 'failed' || existing.pc.connectionState === 'disconnected';
    const unanswered = existing.offerSentAt !== null &&
      (existing.offerSocket !== readySocket() || performance.now() - existing.offerSentAt >= PEER_OFFER_ANSWER_MS);
    if (localResume) {
      existing.recoveryAttempts = 0;
      existing.recoveryExhausted = false;
    }
    if (unhealthy || unanswered || localResume) void requestPeerOffer(existing, true).catch(() => undefined);
  }, [createPeer, readySocket, requestPeerOffer]);

  const sendConfirmedFriendRoomInvite = useCallback(async (
    ownerId: string,
    recipientId: string,
    generation: number,
    invite: Invite,
    joinCode: string
  ) => {
    const key = ownerId + '/' + recipientId;
    const stillCurrent = () => authUserIdRef.current === ownerId &&
      roomGenerationRef.current === generation && sessionRef.current?.invite.roomId === invite.roomId &&
      hasJoinedRoomRef.current && !endingCallRef.current;
    if (!stillCurrent() || sendingFriendInvitesRef.current.has(key)) return;
    sendingFriendInvitesRef.current.add(key);
    try {
      const result = await sendDirectRoomInvite({
        senderId: ownerId, recipientId, roomId: invite.roomId, roomToken: invite.token, joinCode
      });
      if (!stillCurrent()) return;
      if (!result.ok) {
        setError(result.error ? 'Não foi possível enviar o convite: ' + result.error : 'Não foi possível enviar o convite. Tente novamente.');
        return;
      }
      setInvitedFriendIds(prev => new Set(prev).add(recipientId));
      window.setTimeout(() => {
        if (!stillCurrent()) return;
        setInvitedFriendIds(prev => {
          const next = new Set(prev);
          next.delete(recipientId);
          return next;
        });
      }, 3_500);
    } catch {
      if (stillCurrent()) setError('Não foi possível enviar o convite. Tente novamente.');
    } finally {
      sendingFriendInvitesRef.current.delete(key);
    }
  }, []);

  const handleRoomMessage = useCallback(async (message: RoomMessage, source: WebSocket, generation: number) => {
    const isCurrent = () => socketRef.current === source && roomGenerationRef.current === generation && !!sessionRef.current && !endingCallRef.current;
    if (!isCurrent()) return;
    if (message.type === 'room-ready') {
      readySignalSocketRef.current = source;
      iceServersRef.current = message.iceServers;
      setTurnAvailable(hasTurnServer(message.iceServers));
      if (message.resumed) {
        const currentPeerIds = new Set(message.participants.filter(participant => participant.id !== message.selfId && participant.connected).map(participant => participant.id));
        for (const peerId of [...peersRef.current.keys()]) if (!currentPeerIds.has(peerId)) destroyPeer(peerId);
      }
      selfIdRef.current = message.selfId;
      setSelfId(message.selfId);
      hasJoinedRoomRef.current = true;
      setSignalingConnected(true);
      ownChatMessageIdsRef.current = new Set([
        ...ownChatMessageIdsRef.current,
        ...loadOwnChatMessageIds(message.roomId)
      ]);
      void getMessages(roomConversationId(message.roomId), CHAT_LIMIT)
        .then(stored => {
          if (!stored.length || sessionRef.current?.invite.roomId !== message.roomId) return;
          const hydrated: ChatMessage[] = stored
            .filter(item => !item.system && item.text.trim())
            .map(item => ({
              id: item.id,
              senderId: item.senderId,
              senderName: item.senderName,
              text: item.text,
              sentAt: item.sentAt,
              delivery: item.delivery === 'read' ? 'delivered' : item.delivery ?? undefined
            }));
          if (hydrated.length) mergeChatHistory(hydrated);
        })
        .catch(() => undefined);
      setLeaderId(message.leaderId);
      if (message.maxParticipants) setMaxParticipants(message.maxParticipants);
      const next = Object.fromEntries(message.participants.map(participant => [participant.id, participant]));
      const localParticipant = next[message.selfId];
      if (localParticipant) next[message.selfId] = { ...localParticipant, ...profileRef.current };
      participantsRef.current = next;
      setParticipants(next);
      setMode('connected');
      setError('');
      if (!callSoundConnectedRef.current) {
        callSoundConnectedRef.current = true;
        playSound('callConnected');
      }
      const activeSession = sessionRef.current;
      if (activeSession) {
        const nextSession = { ...activeSession, invite: message.invite, joinCode: message.joinCode, joinByCode: false, participantId: message.selfId, resumeToken: message.resumeToken };
        sessionRef.current = nextSession;
        setSession(nextSession);
        if (nextSession.ownerKey) writeStorage('localStorage', OWNER_ROOM_KEY, JSON.stringify(nextSession));
        else {
          savePeerResumeCredential(message.roomId, message.selfId, message.resumeToken);
          const currentHistoryState = history.state && typeof history.state === 'object' ? history.state : {};
          history.replaceState(currentHistoryState, '', `${location.pathname}#${new URLSearchParams({ room: message.invite.roomId, key: message.invite.token })}`);
        }
      }
      const ownerId = authUserIdRef.current;
      const pendingJoin = pendingInviteJoinRef.current;
      if (isConfirmedInviteJoin(pendingJoin, ownerId, generation, message.roomId)) {
        pendingInviteJoinRef.current = null;
        answeredIncomingInvitesRef.current.add(pendingJoin.id);
        setFriendsSnapshot(prev => ({ ...prev, incomingInvites: prev.incomingInvites.filter(item => item.id !== pendingJoin.id) }));
        void respondToRoomInvite(pendingJoin.id, 'accepted').then(ok => {
          if (!ok && authUserIdRef.current === ownerId && roomGenerationRef.current === generation) {
            setError('Você entrou na sala, mas a resposta ao convite não foi sincronizada.');
          }
        }).catch(() => {
          if (authUserIdRef.current === ownerId && roomGenerationRef.current === generation) {
            setError('Você entrou na sala, mas a resposta ao convite não foi sincronizada.');
          }
        });
      }
      const queued = pendingFriendInvitesRef.current;
      if (queued?.generation === generation && queued.ownerId === ownerId && message.invite.token) {
        pendingFriendInvitesRef.current = null;
        for (const recipientId of queued.recipients) {
          void sendConfirmedFriendRoomInvite(queued.ownerId, recipientId, generation, message.invite, message.joinCode);
        }
      }
      for (const participant of message.participants) {
        if (participant.id !== message.selfId && participant.connected) repairPeer(participant.id, true);
      }
      if (!isCurrent()) return;
      updateSelfMediaState();
      flushPendingChat();
      return;
    }
    if (message.type === 'participant-joined') {
      updateParticipant(message.participant);
      systemMessage(`${message.participant.name} entrou na chamada.`);
      playSound('participantJoined');
      return;
    }
    if (message.type === 'participant-left') {
      const name = participantsRef.current[message.peerId]?.name || 'Um participante';
      settleDepartedChatRecipient(message.peerId);
      destroyPeer(message.peerId);
      const nextParticipants = { ...participantsRef.current };
      delete nextParticipants[message.peerId];
      participantsRef.current = nextParticipants;
      setParticipants(nextParticipants);
      setScreenVolumes(current => {
        if (!(message.peerId in current)) return current;
        const next = { ...current };
        delete next[message.peerId];
        screenVolumesRef.current = next;
        return next;
      });
      setParticipantVolumes(current => {
        if (!(message.peerId in current)) return current;
        const next = { ...current };
        delete next[message.peerId];
        participantVolumesRef.current = next;
        return next;
      });
      systemMessage(`${name} saiu da chamada.`);
      playSound('participantLeft');
      return;
    }
    if (message.type === 'participant-state') {
      const previous = participantsRef.current[message.participant.id];
      updateParticipant(message.participant);
      if (message.participant.id !== selfIdRef.current && previous && previous.sharing !== message.participant.sharing) {
        playSound(message.participant.sharing ? 'screenStarted' : 'screenStopped');
      }
      repairPeer(message.participant.id);
      return;
    }
    if (message.type === 'leader-changed') {
      setLeaderId(message.leaderId);
      const name = participantsRef.current[message.leaderId]?.name || 'Outro participante';
      systemMessage(message.reclaimed ? `${name} retomou a liderança da sala.` : `${name} assumiu a liderança da sala.`);
      return;
    }
    if (message.type === 'peer-signal') {
      if (readySocket() !== source) return;
      const existing = peersRef.current.get(message.fromId);
      if (message.kind === 'answer' && !existing) return;
      const replaceExisting = !!existing && message.kind === 'offer' &&
        (existing.pc.connectionState === 'failed' || (
          existing.pc.signalingState === 'stable' &&
          remotePeerInstanceChanged(existing.pc.remoteDescription?.sdp, message.sdp.sdp)
        ));
      const record = replaceExisting || !existing ? createPeer(message.fromId, replaceExisting) : existing;
      await withPeerSignal(record, async () => {
        const current = () => isCurrent() && readySocket() === source && isCurrentPeer(record);
        if (!current()) return;
        const pc = record.pc;
        if (message.kind === 'offer') {
          const collision = pc.signalingState === 'have-local-offer';
          // A current offer respects the existing role; an offer from a lost socket
          // cannot safely wait for an answer, so even the non-yielding side rolls it back.
          const orphaned = collision && record.offerSocket !== source;
          if (collision && !orphaned && !record.polite) return;
          if (collision) {
            await pc.setLocalDescription({ type: 'rollback' });
            clearPeerOffer(record);
          }
          if (!current() || pc.signalingState !== 'stable') return;
          await setEnhancedRemoteDescription(pc, message.sdp);
          if (!current()) {
            if (isCurrentPeer(record) && pc.remoteDescription?.type === 'offer') await pc.setRemoteDescription({ type: 'rollback' });
            return;
          }
          await syncPeerMedia(record);
          for (const candidate of record.queuedCandidates.splice(0)) {
            if (!current()) break;
            await pc.addIceCandidate(candidate).catch(() => undefined);
          }
          // Complete the local answer even if the wire died mid-operation, so the next
          // room-ready is not forever blocked in HAVE_REMOTE_OFFER on this connection.
          if (!isCurrentPeer(record) || pc.remoteDescription?.type !== 'offer') return;
          const answer = await pc.createAnswer();
          if (!isCurrentPeer(record)) return;
          await setEnhancedLocalDescription(pc, answer);
          if (current() && send(source, { type: 'peer-signal', targetId: record.id, kind: 'answer', sdp: pc.localDescription ?? answer })) {
            record.answerSentAt = performance.now();
          }
          return;
        }
        if (message.kind === 'answer') {
          if (!isCurrentPeerAnswer(pc.signalingState, record.offerSocket, source)) return;
          await setEnhancedRemoteDescription(pc, message.sdp);
          clearPeerOffer(record);
          if (!current()) return;
          await syncPeerMedia(record);
          for (const candidate of record.queuedCandidates.splice(0)) {
            if (!current()) break;
            await pc.addIceCandidate(candidate).catch(() => undefined);
          }
          return;
        }
        if (pc.remoteDescription && pc.signalingState !== 'have-local-offer') {
          await pc.addIceCandidate(message.candidate).catch(() => undefined);
        } else if (record.queuedCandidates.length < 128) {
          record.queuedCandidates.push(message.candidate);
        }
      }).catch(() => {
        if (isCurrent() && isCurrentPeer(record)) void requestPeerOffer(record, true).catch(() => undefined);
      });
      return;
    }
    if (message.type === 'chat-fallback') {
      const normalized = normalizeChatWireMessage(message.message);
      if (!normalized) return;
      appendMessage(normalized);
      const channel = peersRef.current.get(normalized.senderId)?.chatChannel ?? null;
      if (!sendChatChannelPayload(channel, { type: 'chat-ack', messageId: normalized.id })) {
        send(socketRef.current, { type: 'chat-ack', targetId: normalized.senderId, messageId: normalized.id });
      }
      return;
    }
    if (message.type === 'chat-ack') {
      const messageId = normalizeChatId(message.messageId);
      if (messageId) acknowledgeChatDelivery(messageId, message.fromId);
      return;
    }
    if (message.type === 'pong') return;
    if (message.type === 'room-closed') {
      setSignalingConnected(false);
      hasJoinedRoomRef.current = false;
      if (sessionRef.current?.ownerKey) removeStorage('localStorage', OWNER_ROOM_KEY);
      if (sessionRef.current?.invite.roomId) removeStorage('sessionStorage', `${CHAT_OWN_IDS_PREFIX}${sessionRef.current.invite.roomId}`);
      failPendingChat();
      if (callSoundConnectedRef.current) playSound('callDisconnected');
      callSoundConnectedRef.current = false;
      setError('O criador encerrou a sala.');
      setMode('error');
      return;
    }
    if (message.type === 'error') {
      const joined = hasJoinedRoomRef.current;
      const owner = Boolean(sessionRef.current?.ownerKey);
      if (message.code === 'ROOM_NOT_FOUND' && joined && !owner) {
        setSignalingConnected(false);
        setError('');
        if (source.readyState === WebSocket.OPEN) source.close(4103, 'Waiting for room recovery');
        return;
      }
      setError(message.message);
      if (isTerminalRoomFailure(message.code, joined, owner)) {
        setSignalingConnected(false);
        hasJoinedRoomRef.current = false;
        setMode('error');
        if (sessionRef.current?.ownerKey) removeStorage('localStorage', OWNER_ROOM_KEY);
        if (message.code === 'ROOM_NOT_FOUND' && sessionRef.current?.invite.roomId) {
          removeStorage('sessionStorage', `${CHAT_OWN_IDS_PREFIX}${sessionRef.current.invite.roomId}`);
        }
      }
    }
  }, [acknowledgeChatDelivery, appendMessage, createPeer, destroyPeer, clearPeerOffer, failPendingChat, flushPendingChat, isCurrentPeer, playSound, readySocket, repairPeer, requestPeerOffer, sendConfirmedFriendRoomInvite, settleDepartedChatRecipient, syncPeerMedia, systemMessage, updateParticipant, updateSelfMediaState, withPeerSignal]);

  const handleRoomMessageRef = useRef(handleRoomMessage);
  useEffect(() => { handleRoomMessageRef.current = handleRoomMessage; }, [handleRoomMessage]);

  useEffect(() => {
    if (!session || !profileStorageReady) return;
    const generation = roomGenerationRef.current;
    const windowForRoom = new RoomConnectionWindow();
    let disposed = false;
    let paused = false;
    let currentSocket: WebSocket | null = null;
    let attempts = 0;
    let pingTimer: number | null = null;
    let deadlineTimer: number | null = null;

    const isCurrent = () => !disposed && roomGenerationRef.current === generation && !!sessionRef.current && !endingCallRef.current;
    const clearTimers = () => {
      if (pingTimer !== null) window.clearInterval(pingTimer);
      if (deadlineTimer !== null) window.clearTimeout(deadlineTimer);
      if (reconnectTimerRef.current !== null) window.clearTimeout(reconnectTimerRef.current);
      pingTimer = deadlineTimer = reconnectTimerRef.current = null;
    };
    const pauseConnection = () => {
      paused = true;
      clearTimers();
      currentSocket?.close(1000, 'Room attempt stopped');
    };
    const allowAttemptTime = () => {
      const joined = hasJoinedRoomRef.current;
      const remaining = windowForRoom.begin(joined ? 'recovering' : 'joining');
      if (deadlineTimer !== null) window.clearTimeout(deadlineTimer);
      deadlineTimer = window.setTimeout(() => {
        if (!isCurrent() || paused) return;
        if ((windowForRoom.remaining() ?? 0) > 0) {
          allowAttemptTime();
          return;
        }
        pauseConnection();
        pendingFriendInvitesRef.current = null;
        setSignalingConnected(false);
        if (!hasJoinedRoomRef.current) {
          setMode('error');
          setError('O servidor não confirmou a entrada na sala a tempo. Tente novamente ou saia.');
        } else {
          setError('O servidor não retomou a sinalização a tempo. Tente reconectar ou saia da sala.');
        }
      }, remaining);
    };

    const connect = () => {
      if (!isCurrent() || paused) return;
      if (currentSocket && (currentSocket.readyState === WebSocket.OPEN || currentSocket.readyState === WebSocket.CONNECTING || currentSocket.readyState === WebSocket.CLOSING)) return;
      allowAttemptTime();
      setMode(current => current === 'connected' ? current : 'connecting');
      let socket: WebSocket;
      try {
        socket = new WebSocket(signalUrl());
      } catch {
        setSignalingConnected(false);
        setError('Não foi possível abrir a conexão com o servidor.');
        reconnectTimerRef.current = window.setTimeout(connect, 1_200);
        return;
      }
      currentSocket = socket;
      socketRef.current = socket;
      let lastSignalAt = performance.now();
      socket.onopen = () => {
        if (!isCurrent() || paused || currentSocket !== socket) {
          socket.close(1000, 'Stale session');
          return;
        }
        setSignalingConnected(false);
        const current = sessionRef.current;
        if (!current) return;
        if (current.ownerKey) {
          send(socket, { type: 'create-group-room', ...current.invite, ownerKey: current.ownerKey, participantId: current.participantId, profile: profileRef.current, maxParticipants: current.maxParticipants ?? maxParticipants });
        } else if (current.joinByCode && current.joinCode) {
          const stored = loadPeerResumeCredential(current.joinCode);
          const participantId = current.participantId || stored?.participantId || undefined;
          const resumeToken = current.resumeToken || (stored?.participantId === participantId ? stored?.resumeToken : '') || undefined;
          send(socket, { type: 'join-group-room-code', code: current.joinCode, participantId, resumeToken, profile: profileRef.current });
        } else {
          const stored = loadPeerResumeCredential(current.invite.roomId);
          const participantId = current.participantId || stored?.participantId || undefined;
          const resumeToken = current.resumeToken || (stored?.participantId === participantId ? stored?.resumeToken : '') || undefined;
          send(socket, { type: 'join-group-room', ...current.invite, participantId, resumeToken, profile: profileRef.current });
        }
        if (pingTimer !== null) window.clearInterval(pingTimer);
        pingTimer = window.setInterval(() => {
          if (document.visibilityState === 'hidden') lastSignalAt = performance.now();
          if (hasJoinedRoomRef.current && performance.now() - lastSignalAt > 12_000) {
            socket.close(4104, 'Signaling heartbeat expired');
            return;
          }
          send(socket, { type: 'ping', at: Date.now() });
        }, 3_000);
      };
      socket.onmessage = event => {
        if (!isCurrent() || paused || currentSocket !== socket) return;
        let message: RoomMessage;
        try {
          message = JSON.parse(String(event.data)) as RoomMessage;
          if (!message || typeof message.type !== 'string') throw new Error('Invalid server message');
        } catch {
          setError('A sala enviou uma resposta inválida.');
          return;
        }
        lastSignalAt = performance.now();
        if (message.type === 'room-ready') {
          attempts = 0;
          windowForRoom.reset();
          if (deadlineTimer !== null) window.clearTimeout(deadlineTimer);
          deadlineTimer = null;
        }
        const terminal = message.type === 'room-closed' || (message.type === 'error' &&
          isTerminalRoomFailure(message.code, hasJoinedRoomRef.current, Boolean(sessionRef.current?.ownerKey)));
        void handleRoomMessageRef.current(message, socket, generation).catch(() => {
          if (!isCurrent() || paused || currentSocket !== socket) return;
          setError('Não foi possível sincronizar a chamada. A conexão será refeita automaticamente.');
          if (socket.readyState === WebSocket.OPEN) socket.close(4102, 'Room synchronization failed');
        });
        if (terminal) {
          pendingFriendInvitesRef.current = null;
          pauseConnection();
        }
      };
      socket.onerror = () => {
        if (!isCurrent() || paused || currentSocket !== socket) return;
        setSignalingConnected(false);
        if (!hasJoinedRoomRef.current) setError('O servidor está demorando para responder.');
      };
      socket.onclose = () => {
        if (socketRef.current === socket) socketRef.current = null;
        if (readySignalSocketRef.current === socket) readySignalSocketRef.current = null;
        if (currentSocket !== socket) return;
        currentSocket = null;
        if (pingTimer !== null) window.clearInterval(pingTimer);
        pingTimer = null;
        if (!isCurrent() || paused) return;
        setSignalingConnected(false);
        setMode(current => current === 'connected' && hasJoinedRoomRef.current ? current : 'connecting');
        allowAttemptTime();
        reconnectTimerRef.current = window.setTimeout(connect, Math.min(7_000, 600 * 2 ** Math.min(attempts++, 4)));
      };
    };
    reconnectNowRef.current = (force = false) => {
      if (!isCurrent() || (paused && !force)) return;
      if (force) {
        paused = false;
        windowForRoom.reset();
        attempts = 0;
        // Replace a hung/old socket immediately. Its delayed onclose cannot cancel the new timers.
        const stale = currentSocket;
        currentSocket = null;
        if (socketRef.current === stale) socketRef.current = null;
        clearTimers();
        stale?.close(1000, 'Manual retry');
      } else if (reconnectTimerRef.current !== null) {
        window.clearTimeout(reconnectTimerRef.current);
        reconnectTimerRef.current = null;
      }
      connect();
    };
    connect();
    return () => {
      disposed = true;
      reconnectNowRef.current = null;
      clearTimers();
      currentSocket?.close(1000, 'Session changed');
      if (socketRef.current === currentSocket) socketRef.current = null;
      if (readySignalSocketRef.current === currentSocket) readySignalSocketRef.current = null;
    };
  // A room-ready can enrich the invitation with a token/participant ID without replacing the socket.
  }, [Boolean(session), roomGeneration, profileStorageReady]);

  useEffect(() => {
    if (!session) return;
    const recover = () => {
      reconnectNowRef.current?.();
      for (const peer of peersRef.current.values()) {
        repairPeer(peer.id);
      }
    };
    const recoverWhenVisible = () => { if (document.visibilityState === 'visible') recover(); };
    window.addEventListener('online', recover);
    document.addEventListener('visibilitychange', recoverWhenVisible);
    return () => {
      window.removeEventListener('online', recover);
      document.removeEventListener('visibilitychange', recoverWhenVisible);
    };
  }, [repairPeer, session]);

  useEffect(() => {
    if (!session || mode !== 'connected') {
      setMediaLatency(null);
      setMediaPacketLoss(null);
      setAdaptiveNetworkLevel(0);
      return;
    }
    let cancelled = false;
    const sample = async () => {
      if (!peersRef.current.size) {
        if (!cancelled) {
          setMediaLatency(null);
          setMediaPacketLoss(null);
          setAdaptiveNetworkLevel(0);
        }
        return;
      }
      const connected: PeerRecord[] = [];
      for (const peer of peersRef.current.values()) {
        if (peer.pc.connectionState === 'connected') connected.push(peer);
      }
      if (!connected.length) {
        if (!cancelled) {
          setMediaLatency(null);
          setMediaPacketLoss(null);
          setAdaptiveNetworkLevel(0);
        }
        return;
      }
      const samples = await Promise.all(connected.map(async record => ({
        record,
        metrics: await readPeerNetworkMetrics(record).catch(() => null)
      })));
      if (cancelled) return;
      const metrics = samples.map(sampleEntry => sampleEntry.metrics).filter((value): value is PeerNetworkMetrics => Boolean(value));
      const latencies = metrics.map(value => value.rttMs).filter((value): value is number => value !== null);
      const losses = metrics.map(value => value.packetLoss).filter((value): value is number => value !== null);
      setMediaLatency(latencies.length ? Math.max(...latencies) : null);
      setMediaPacketLoss(losses.length ? Math.max(...losses) : null);

      if (!adaptiveBitrateRef.current || !sharingRef.current) {
        setAdaptiveNetworkLevel(0);
        return;
      }
      const activeResolution = automaticQualityRef.current ? 720 : resolutionRef.current;
      const activeFps = automaticQualityRef.current ? 30 : fpsRef.current;
      const peerCount = Math.max(1, connected.length);
      await Promise.all(samples.map(async ({ record, metrics: peerMetrics }) => {
        if (!peerMetrics || !record.screenVideoSender?.track) return;
        const currentTarget = adaptiveTargetBitrateMbps(activeResolution, activeFps, peerCount, record.networkLevel);
        const recoveryTarget = adaptiveTargetBitrateMbps(activeResolution, activeFps, peerCount, Math.max(0, record.networkLevel - 1));
        const changed = updateAdaptiveNetworkLevel(record, peerMetrics, currentTarget, recoveryTarget);
        if (!changed && record.configuredPeerCount === peerCount) return;
        await configureScreenSender(record.screenVideoSender, activeResolution, activeFps, true, bitrateMbpsRef.current, peerCount, record.networkLevel);
        record.configuredPeerCount = peerCount;
      }));
      const worstNetworkLevel = Math.max(0, ...connected.map(record => record.networkLevel));
      setScreenContentHint(localScreenStreamRef.current?.getVideoTracks()[0], activeFps, peerCount, worstNetworkLevel);
      setAdaptiveNetworkLevel(worstNetworkLevel);
    };
    void sample();
    const timer = window.setInterval(() => void sample(), 2_000);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
    };
  }, [mode, session?.invite.roomId]);

  const disposeMicrophonePipeline = useCallback(() => {
    const outbound = localMicrophoneTrackRef.current;
    localMicrophoneTrackRef.current = null;
    if (outbound && !microphoneSourceStreamRef.current?.getTracks().includes(outbound)) outbound.stop();
    microphoneSourceStreamRef.current?.getTracks().forEach(track => track.stop());
    microphoneSourceStreamRef.current = null;
    localMicrophoneStreamRef.current = null;
    microphoneGainRef.current = null;
    microphoneNoiseSuppressorRef.current?.destroy();
    microphoneNoiseSuppressorRef.current = null;
    analyserRef.current = null;
    const context = audioContextRef.current;
    audioContextRef.current = null;
    if (context && context.state !== 'closed') void context.close().catch(() => undefined);
  }, []);

  const acquireMicrophone = useCallback(async (force = false, exactSetting?: VoiceSettingKey) => {
    const current = localMicrophoneTrackRef.current;
    if (!force && current?.readyState === 'live') {
      current.enabled = true;
      setMicrophoneEnabled(true);
      microphoneEnabledRef.current = true;
      updateSelfMediaState({ microphoneEnabled: true });
      return true;
    }
    if (microphonePendingRef.current) return false;
    microphonePendingRef.current = true;
    setMicrophonePending(true);
    const requestEpoch = mediaRequestEpochRef.current;
    const requestId = ++microphoneRequestIdRef.current;
    try {
      let settings = audioSettingsRef.current;
      let sourceStream: MediaStream;
      try {
        sourceStream = await navigator.mediaDevices.getUserMedia({
          video: false,
          audio: microphoneConstraints(settings, voiceSettingSupport, exactSetting)
        });
      } catch (deviceError) {
        const errorName = deviceError instanceof DOMException ? deviceError.name : '';
        if (settings.inputDeviceId && (errorName === 'OverconstrainedError' || errorName === 'NotFoundError')) {
          settings = { ...settings, inputDeviceId: '' };
          audioSettingsRef.current = settings;
          setAudioSettings(settings);
          sourceStream = await navigator.mediaDevices.getUserMedia({
            video: false,
            audio: microphoneConstraints(settings, voiceSettingSupport, exactSetting)
          });
        } else {
          throw deviceError;
        }
      }
      if (requestEpoch !== mediaRequestEpochRef.current || requestId !== microphoneRequestIdRef.current || !sessionRef.current) {
        sourceStream.getTracks().forEach(track => track.stop());
        return false;
      }
      const sourceTrack = sourceStream.getAudioTracks()[0];
      if (!sourceTrack) {
        sourceStream.getTracks().forEach(track => track.stop());
        return false;
      }
      setVoiceSettingSupport(detectVoiceTrackSupport(sourceTrack, voiceSettingSupport));
      const verifiedSettings = readVoiceTrackSettings(sourceTrack);
      verifiedVoiceSettingsRef.current = verifiedSettings;
      setVerifiedVoiceSettings(verifiedSettings);
      const effectiveSettings = { ...settings };
      let browserAdjustedSettings = false;
      for (const key of VOICE_SETTING_KEYS) {
        const verified = verifiedSettings[key];
        if (typeof verified !== 'boolean') continue;
        if (verified !== settings[key]) browserAdjustedSettings = true;
        effectiveSettings[key] = verified;
      }
      audioSettingsRef.current = effectiveSettings;
      setAudioSettings(effectiveSettings);
      const hasVerifiedSettings = VOICE_SETTING_KEYS.some(key => typeof verifiedSettings[key] === 'boolean');
      setVoiceSettingFeedback(browserAdjustedSettings
        ? 'O navegador ajustou os filtros; o estado exibido agora corresponde ao áudio enviado.'
        : hasVerifiedSettings
          ? 'Tratamentos confirmados no áudio enviado aos participantes.'
          : 'O navegador aceitou os tratamentos, mas este driver não expõe a confirmação.');
      disposeMicrophonePipeline();
      microphoneSourceStreamRef.current = sourceStream;
      localMicrophoneStreamRef.current = sourceStream;
      let outboundTrack = sourceTrack;
      try {
        const context = createMicrophoneAudioContext();
        const source = context.createMediaStreamSource(sourceStream);
        const gain = context.createGain();
        const limiter = context.createDynamicsCompressor();
        const destination = context.createMediaStreamDestination();
        const analyser = context.createAnalyser();
        const noiseSuppressor = await import('./audioNoiseSuppression')
          .then(({ createNoiseSuppressorPipeline }) => createNoiseSuppressorPipeline(context, effectiveSettings.noiseSuppression))
          .catch(() => null);
        analyser.fftSize = 256;
        gain.gain.value = settings.inputVolume / 100;
        limiter.threshold.value = -3;
        limiter.knee.value = 4;
        limiter.ratio.value = 12;
        limiter.attack.value = .003;
        limiter.release.value = .16;
        if (noiseSuppressor) {
          source.connect(noiseSuppressor.input);
          noiseSuppressor.output.connect(gain);
        } else {
          source.connect(gain);
        }
        gain.connect(limiter);
        limiter.connect(destination);
        limiter.connect(analyser);
        audioContextRef.current = context;
        microphoneGainRef.current = gain;
        microphoneNoiseSuppressorRef.current = noiseSuppressor;
        analyserRef.current = analyser;
        outboundTrack = destination.stream.getAudioTracks()[0] ?? sourceTrack;
        void context.resume().catch(() => undefined);
      } catch {
        analyserRef.current = null;
      }
      localMicrophoneTrackRef.current = outboundTrack;
      outboundTrack.enabled = true;
      microphoneRecoveryRequestedRef.current = false;
      setMicrophoneEnabled(true);
      microphoneEnabledRef.current = true;
      await Promise.all([...peersRef.current.values()].map(peer => peer.callAudioSender?.replaceTrack(outboundTrack).catch(() => undefined)));
      updateSelfMediaState({ microphoneEnabled: true });
      sourceTrack.addEventListener('ended', () => {
        if (microphoneSourceStreamRef.current !== sourceStream) return;
        const wasEnabled = microphoneEnabledRef.current;
        disposeMicrophonePipeline();
        verifiedVoiceSettingsRef.current = {};
        setVerifiedVoiceSettings({});
        microphoneEnabledRef.current = false;
        setMicrophoneEnabled(false);
        updateSelfMediaState({ microphoneEnabled: false });
        if (wasEnabled && !endingCallRef.current && sessionRef.current) {
          microphoneRecoveryRequestedRef.current = true;
          playSound('microphoneMuted');
          if (microphoneRecoveryTimerRef.current !== null) window.clearTimeout(microphoneRecoveryTimerRef.current);
          microphoneRecoveryTimerRef.current = window.setTimeout(() => {
            microphoneRecoveryTimerRef.current = null;
            if (!microphoneRecoveryRequestedRef.current || endingCallRef.current || !sessionRef.current) return;
            void navigator.mediaDevices.enumerateDevices().catch(() => [] as MediaDeviceInfo[]).then(devices => {
              if (!microphoneRecoveryRequestedRef.current || endingCallRef.current || !sessionRef.current) return;
              const settings = audioSettingsRef.current;
              const selectedInputMissing = Boolean(settings.inputDeviceId)
                && !devices.some(device => device.kind === 'audioinput' && device.deviceId === settings.inputDeviceId);
              if (selectedInputMissing) {
                const next = { ...settings, inputDeviceId: '' };
                audioSettingsRef.current = next;
                setAudioSettings(next);
              }
              microphoneRecoveryRequestedRef.current = false;
              void acquireMicrophoneRef.current(true).then(recovered => {
                setVoiceSettingFeedback(recovered
                  ? 'O microfone foi reconectado ao dispositivo de entrada disponível.'
                  : 'O microfone foi desconectado. Selecione um dispositivo de entrada para reativá-lo.');
              });
            });
          }, 400);
        }
      }, { once: true });
      return true;
    } catch {
      if (requestEpoch !== mediaRequestEpochRef.current || requestId !== microphoneRequestIdRef.current || !sessionRef.current) return false;
      if (exactSetting) return false;
      setVoiceSettingFeedback('Não foi possível acessar o microfone. Verifique a permissão e o dispositivo de entrada.');
      setError('Não foi possível abrir o microfone. Confira a permissão e o dispositivo de entrada.');
      return false;
    } finally {
      if (requestId === microphoneRequestIdRef.current) {
        microphonePendingRef.current = false;
        setMicrophonePending(false);
      }
    }
  }, [disposeMicrophonePipeline, playSound, updateSelfMediaState, voiceSettingSupport]);

  acquireMicrophoneRef.current = acquireMicrophone;

  useEffect(() => {
    const context = audioContextRef.current;
    if (!context) return;
    microphoneNoiseSuppressorRef.current?.setEnabled(audioSettings.noiseSuppression, context.currentTime);
  }, [audioSettings.noiseSuppression]);

  const toggleMicrophone = useCallback(async () => {
    if (!localMicrophoneTrackRef.current || localMicrophoneTrackRef.current.readyState !== 'live') {
      const enabled = await acquireMicrophone();
      if (enabled) playSound('microphoneEnabled');
      return;
    }
    const next = !microphoneEnabledRef.current;
    localMicrophoneTrackRef.current.enabled = next;
    microphoneEnabledRef.current = next;
    setMicrophoneEnabled(next);
    updateSelfMediaState({ microphoneEnabled: next });
    playSound(next ? 'microphoneEnabled' : 'microphoneMuted');
  }, [acquireMicrophone, playSound, updateSelfMediaState]);

  useEffect(() => {
    const mediaDevices = navigator.mediaDevices;
    if (!mediaDevices?.addEventListener || !mediaDevices.enumerateDevices) return undefined;
    let timer: number | null = null;
    let disposed = false;
    const synchronizeDevices = async () => {
      const recoverActiveMicrophone = (microphoneEnabledRef.current && Boolean(localMicrophoneTrackRef.current)) || microphoneRecoveryRequestedRef.current;
      const devices = await mediaDevices.enumerateDevices().catch(() => [] as MediaDeviceInfo[]);
      if (disposed) return;
      setAudioDevices(devices);
      const settings = audioSettingsRef.current;
      const inputMissing = Boolean(settings.inputDeviceId) && !devices.some(device => device.kind === 'audioinput' && device.deviceId === settings.inputDeviceId);
      const outputMissing = Boolean(settings.outputDeviceId) && !devices.some(device => device.kind === 'audiooutput' && device.deviceId === settings.outputDeviceId);
      const needsInputRecovery = inputMissing || microphoneRecoveryRequestedRef.current;
      if (!needsInputRecovery && !outputMissing) return;

      const next = {
        ...settings,
        inputDeviceId: inputMissing ? '' : settings.inputDeviceId,
        outputDeviceId: outputMissing ? '' : settings.outputDeviceId
      };
      audioSettingsRef.current = next;
      setAudioSettings(next);
      if (outputMissing) {
        void setInterfaceSoundOutputDevice('');
        for (const peer of peersRef.current.values()) {
          for (const audioElement of [peer.callAudio, peer.screenAudio]) {
            const sinkable = audioElement as (HTMLAudioElement & { setSinkId?: (deviceId: string) => Promise<void> }) | null;
            if (sinkable?.setSinkId) void sinkable.setSinkId('').catch(() => undefined);
          }
        }
      }
      if (needsInputRecovery && recoverActiveMicrophone) {
        microphoneRecoveryRequestedRef.current = false;
        if (microphoneRecoveryTimerRef.current !== null) {
          window.clearTimeout(microphoneRecoveryTimerRef.current);
          microphoneRecoveryTimerRef.current = null;
        }
        void acquireMicrophone(true).then(recovered => {
          if (recovered) setVoiceSettingFeedback('O microfone foi reconectado ao dispositivo de entrada disponível.');
        });
      }
      setVoiceSettingFeedback('Um dispositivo de áudio foi removido; o ScreenLink selecionou o dispositivo padrão disponível.');
    };
    const handleDeviceChange = () => {
      if (timer !== null) window.clearTimeout(timer);
      timer = window.setTimeout(() => {
        timer = null;
        void synchronizeDevices();
      }, 250);
    };
    mediaDevices.addEventListener('devicechange', handleDeviceChange);
    return () => {
      disposed = true;
      if (timer !== null) window.clearTimeout(timer);
      mediaDevices.removeEventListener('devicechange', handleDeviceChange);
    };
  }, [acquireMicrophone]);

  const applyScreenEncoding = useCallback(async (nextResolution: Resolution, nextFps: FrameRate, adaptive = adaptiveBitrateRef.current, manualMbps = bitrateMbpsRef.current) => {
    const peers = [...peersRef.current.values()];
    const peerCount = Math.max(1, peers.filter(peer => peer.pc.connectionState !== 'closed' && peer.pc.connectionState !== 'failed').length);
    const worstNetworkLevel = adaptive ? Math.max(0, ...peers.map(peer => peer.networkLevel)) : 0;
    setScreenContentHint(localScreenStreamRef.current?.getVideoTracks()[0], nextFps, peerCount, worstNetworkLevel);
    await Promise.all(peers.map(async peer => {
      await configureScreenSender(peer.screenVideoSender, nextResolution, nextFps, adaptive, manualMbps, peerCount, adaptive ? peer.networkLevel : 0);
      peer.configuredPeerCount = peerCount;
    }));
  }, []);

  const stopScreenShare = useCallback(() => {
    const wasSharing = sharingRef.current;
    const stream = localScreenStreamRef.current;
    localScreenStreamRef.current = null;
    stream?.getTracks().forEach(track => track.stop());
    sharingRef.current = false;
    setSharing(false);
    failedScreenVideoPeersRef.current.clear();
    failedScreenAudioPeersRef.current.clear();
    screenSourceAudioLiveRef.current = false;
    setScreenDeliveryInfo(IDLE_SCREEN_DELIVERY);
    for (const peer of peersRef.current.values()) {
      peer.networkLevel = 0;
      peer.poorNetworkSamples = 0;
      peer.healthyNetworkSamples = 0;
      peer.lastNetworkSnapshot = null;
      void peer.screenVideoSender?.replaceTrack(null);
      void peer.screenAudioSender?.replaceTrack(null);
    }
    setAdaptiveNetworkLevel(0);
    updateSelfMediaState({ sharing: false });
    if (wasSharing && !endingCallRef.current) playSound('screenStopped');
  }, [playSound, updateSelfMediaState]);

  useEffect(() => {
    if (mode !== 'error') return;
    mediaRequestEpochRef.current += 1;
    microphoneRecoveryRequestedRef.current = false;
    if (microphoneRecoveryTimerRef.current !== null) {
      window.clearTimeout(microphoneRecoveryTimerRef.current);
      microphoneRecoveryTimerRef.current = null;
    }
    microphoneRequestIdRef.current += 1;
    screenShareRequestIdRef.current += 1;
    microphonePendingRef.current = false;
    setMicrophonePending(false);
    screenSharePendingRef.current = false;
    setScreenSharePending(false);
    endingCallRef.current = true;
    socketRef.current?.close(1000, 'Room unavailable');
    for (const peerId of [...peersRef.current.keys()]) destroyPeer(peerId);
    stopScreenShare();
    disposeMicrophonePipeline();
    microphoneEnabledRef.current = false;
    setMicrophoneEnabled(false);
    verifiedVoiceSettingsRef.current = {};
    setVerifiedVoiceSettings({});
    setVoiceSettingFeedback('');
    sharingRef.current = false;
    setSharing(false);
    failedScreenVideoPeersRef.current.clear();
    failedScreenAudioPeersRef.current.clear();
    screenSourceAudioLiveRef.current = false;
    setScreenDeliveryInfo(IDLE_SCREEN_DELIVERY);
    setSpeakingIds(new Set());
    const releaseEndingState = window.setTimeout(() => { endingCallRef.current = false; }, 400);
    return () => window.clearTimeout(releaseEndingState);
  }, [destroyPeer, disposeMicrophonePipeline, mode, stopScreenShare]);

  const cancelDesktopDisplayPicker = useCallback(async () => {
    setDesktopDisplayPickerOpen(false);
    setDesktopDisplaySelectionPending(false);
    await window.screenLinkDesktop?.cancelDisplayPicker?.().catch(() => false);
  }, []);

  const chooseDesktopDisplaySource = useCallback(async (sourceId: string) => {
    if (desktopDisplaySelectionPending) return;
    setDesktopDisplaySelectionPending(true);
    const accepted = await window.screenLinkDesktop?.chooseDisplaySource?.(sourceId).catch(() => false);
    if (!accepted) {
      setDesktopDisplaySelectionPending(false);
      setError('Essa tela não está mais disponível. Abra o seletor novamente.');
    }
  }, [desktopDisplaySelectionPending]);

  const toggleScreenShare = useCallback(async () => {
    if (screenSharePendingRef.current) return;
    if (sharingRef.current) {
      stopScreenShare();
      return;
    }
    if (!navigator.mediaDevices?.getDisplayMedia) {
      setError('Este navegador não oferece compartilhamento de tela. No celular, use um navegador que disponibilize essa permissão.');
      return;
    }
    screenSharePendingRef.current = true;
    setScreenSharePending(true);
    const requestEpoch = mediaRequestEpochRef.current;
    const requestId = ++screenShareRequestIdRef.current;
    try {
      const activeResolution = automaticQuality ? 720 : resolution;
      const activeFps = automaticQuality ? 30 : fps;
      const preset = VIDEO_PRESETS[activeResolution];
      const videoConstraints: MediaTrackConstraints = {
        width: { ideal: preset.width, max: preset.width },
        height: { ideal: preset.height, max: preset.height },
        frameRate: { ideal: activeFps, max: activeFps }
      };
      let stream: MediaStream;
      try {
        stream = await navigator.mediaDevices.getDisplayMedia({ video: videoConstraints, audio: SCREEN_AUDIO_CONSTRAINTS });
      } catch (constraintError) {
        if (constraintError instanceof DOMException && constraintError.name === 'NotAllowedError') throw constraintError;
        stream = await navigator.mediaDevices.getDisplayMedia({ video: videoConstraints, audio: true });
      }
      if (requestEpoch !== mediaRequestEpochRef.current || requestId !== screenShareRequestIdRef.current || !sessionRef.current || mode === 'error') {
        stream.getTracks().forEach(track => track.stop());
        return;
      }
      const video = stream.getVideoTracks()[0];
      if (!video) {
        stream.getTracks().forEach(track => track.stop());
        setError('O navegador não forneceu uma trilha de vídeo para compartilhar.');
        return;
      }
      localScreenStreamRef.current = stream;
      const peerCount = Math.max(1, [...peersRef.current.values()].filter(peer => peer.pc.connectionState !== 'closed' && peer.pc.connectionState !== 'failed').length);
      const worstNetworkLevel = adaptiveBitrateRef.current ? Math.max(0, ...[...peersRef.current.values()].map(peer => peer.networkLevel)) : 0;
      setScreenContentHint(video, activeFps, peerCount, worstNetworkLevel);
      const screenAudio = stream.getAudioTracks()[0] ?? null;
      failedScreenVideoPeersRef.current.clear();
      failedScreenAudioPeersRef.current.clear();
      await Promise.all([...peersRef.current.values()].flatMap(peer => {
        const ops: Array<Promise<void>> = [];
        if (peer.screenVideoSender) {
          ops.push(
            peer.screenVideoSender.replaceTrack(video)
              .then(() => { failedScreenVideoPeersRef.current.delete(peer.id); })
              .catch(() => { failedScreenVideoPeersRef.current.add(peer.id); })
          );
        }
        if (peer.screenAudioSender && screenAudio) {
          ops.push(
            peer.screenAudioSender.replaceTrack(screenAudio)
              .then(() => { failedScreenAudioPeersRef.current.delete(peer.id); })
              .catch(() => { failedScreenAudioPeersRef.current.add(peer.id); })
          );
        } else if (peer.screenAudioSender) {
          ops.push(peer.screenAudioSender.replaceTrack(null).catch(() => undefined));
        }
        return ops;
      }));
      await Promise.all([...peersRef.current.values()].map(peer => configureScreenAudioSender(peer.screenAudioSender)));
      await applyScreenEncoding(activeResolution, activeFps);
      sharingRef.current = true;
      setSharing(true);
      refreshScreenDeliveryState(Boolean(screenAudio && screenAudio.readyState === 'live'));
      updateSelfMediaState({ sharing: true });
      playSound('screenStarted');
      video.addEventListener('ended', stopScreenShare, { once: true });
      screenAudio?.addEventListener('ended', () => {
        if (localScreenStreamRef.current !== stream) return;
        failedScreenAudioPeersRef.current.clear();
        screenSourceAudioLiveRef.current = false;
        refreshScreenDeliveryState(false);
        for (const peer of peersRef.current.values()) void peer.screenAudioSender?.replaceTrack(null).catch(() => undefined);
      }, { once: true });
    } catch (screenError) {
      if (screenError instanceof DOMException && screenError.name === 'NotAllowedError') return;
      console.error('Falha ao iniciar o compartilhamento de tela.', screenError);
      const unavailableSource = screenError instanceof DOMException && ['AbortError', 'NotFoundError', 'NotReadableError'].includes(screenError.name);
      setError(unavailableSource
        ? 'A tela escolhida não ficou disponível. Feche outros seletores de compartilhamento e tente novamente.'
        : 'Não foi possível iniciar o compartilhamento. Tente escolher novamente a tela, janela ou aba.');
    } finally {
      if (requestId === screenShareRequestIdRef.current) {
        screenSharePendingRef.current = false;
        setScreenSharePending(false);
      }
    }
  }, [applyScreenEncoding, automaticQuality, fps, mode, playSound, refreshScreenDeliveryState, resolution, stopScreenShare, updateSelfMediaState]);

  const applyLiveVideoProfile = useCallback(async (targetResolution: Resolution, targetFps: FrameRate) => {
    const track = localScreenStreamRef.current?.getVideoTracks()[0];
    if (!track) return;
    const preset = VIDEO_PRESETS[targetResolution];
    const activePeers = [...peersRef.current.values()].filter(peer => peer.pc.connectionState !== 'closed' && peer.pc.connectionState !== 'failed');
    const worstNetworkLevel = adaptiveBitrateRef.current ? Math.max(0, ...activePeers.map(peer => peer.networkLevel)) : 0;
    setScreenContentHint(track, targetFps, Math.max(1, activePeers.length), worstNetworkLevel);
    await track.applyConstraints({ width: { ideal: preset.width, max: preset.width }, height: { ideal: preset.height, max: preset.height }, frameRate: { ideal: targetFps, max: targetFps } }).catch(() => undefined);
    await applyScreenEncoding(targetResolution, targetFps);
  }, [applyScreenEncoding]);

  const applyVideoProfile = useCallback(async (nextResolution: Resolution, nextFps: FrameRate) => {
    resolutionRef.current = nextResolution;
    fpsRef.current = nextFps;
    setResolution(nextResolution);
    setFps(nextFps);
    await applyLiveVideoProfile(nextResolution, nextFps);
  }, [applyLiveVideoProfile]);

  function changeAutomaticQuality(enabled: boolean) {
    automaticQualityRef.current = enabled;
    setAutomaticQuality(enabled);
    if (enabled) void applyLiveVideoProfile(720, 30);
    else void applyLiveVideoProfile(resolutionRef.current, fpsRef.current);
  }

  useEffect(() => {
    if (!session) {
      setSpeakingIds(current => current.size ? new Set() : current);
      return undefined;
    }
    let sampleBuffer: Uint8Array<ArrayBuffer> | null = null;
    const timer = window.setInterval(() => {
      const analyser = analyserRef.current;
      const checkLocal = Boolean(selfIdRef.current && microphoneEnabledRef.current && analyser);
      if (!checkLocal && peersRef.current.size === 0) {
        setSpeakingIds(current => current.size ? new Set() : current);
        return;
      }
      const next = new Set<string>();
      if (checkLocal && analyser) {
        if (!sampleBuffer || sampleBuffer.length !== analyser.fftSize) {
          sampleBuffer = new Uint8Array(new ArrayBuffer(analyser.fftSize));
        }
        analyser.getByteTimeDomainData(sampleBuffer);
        let energy = 0;
        for (let i = 0; i < sampleBuffer.length; i += 1) {
          const centered = (sampleBuffer[i] - 128) / 128;
          energy += centered * centered;
        }
        if (Math.sqrt(energy / sampleBuffer.length) > .035) next.add(selfIdRef.current);
      }
      for (const peer of peersRef.current.values()) {
        const sources = peer.callAudioReceiver?.getSynchronizationSources?.() ?? [];
        if (sources.some(source => Number(source.audioLevel || 0) > .025)) next.add(peer.id);
      }
      setSpeakingIds(current => {
        if (current.size === next.size) {
          let identical = true;
          for (const id of current) {
            if (!next.has(id)) {
              identical = false;
              break;
            }
          }
          if (identical) return current;
        }
        return next;
      });
    }, 120);
    return () => window.clearInterval(timer);
  }, [session]);

  useEffect(() => () => {
    microphoneRecoveryRequestedRef.current = false;
    if (microphoneRecoveryTimerRef.current !== null) window.clearTimeout(microphoneRecoveryTimerRef.current);
    for (const peerId of [...peersRef.current.keys()]) destroyPeer(peerId);
    pendingChatMessagesRef.current.clear();
    localScreenStreamRef.current?.getTracks().forEach(track => track.stop());
    disposeMicrophonePipeline();
  }, [destroyPeer, disposeMicrophonePipeline]);

  useEffect(() => {
    authUserIdRef.current = authUserId;
  }, [authUserId]);

  useEffect(() => {
    cloudProfileRef.current = cloudProfile;
  }, [cloudProfile]);

  useEffect(() => {
    activeViewRef.current = activeView;
  }, [activeView]);

  useEffect(() => {
    activeDmIdRef.current = activeDmId;
    activeDmScopeKeyRef.current = activeDmId ? makeDmScopeKey(authUserId, activeDmId) : null;
  }, [activeDmId, authUserId]);

  useEffect(() => {
    clearingHistoryScopesRef.current = clearingHistoryScopes;
  }, [clearingHistoryScopes]);

  useEffect(() => {
    clearingMediaScopesRef.current = clearingMediaScopes;
  }, [clearingMediaScopes]);

  useEffect(() => {
    friendsSnapshotRef.current = friendsSnapshot;
  }, [friendsSnapshot]);

  useEffect(() => {
    localConversationsRef.current = localConversations;
  }, [localConversations]);

  useEffect(() => {
    activeDmMessagesRef.current = activeDmMessages;
  }, [activeDmMessages]);

  useEffect(() => {
    activeDmStateRef.current = activeDmState;
  }, [activeDmState]);

  useEffect(() => {
    mutedConversationIdsRef.current = mutedConversationIds;
    try {
      window.localStorage.setItem('screenlink:muted-conversations:v1', JSON.stringify([...mutedConversationIds]));
    } catch {
      // Ignora erro de cota ou modo privado no localStorage.
    }
  }, [mutedConversationIds]);

  const handleToggleMuteConversation = useCallback((conversationId: string) => {
    if (!conversationId) return;
    setMutedConversationIds(prev => {
      const next = new Set(prev);
      if (next.has(conversationId)) next.delete(conversationId);
      else next.add(conversationId);
      mutedConversationIdsRef.current = next;
      return next;
    });
  }, []);

  const inboxRevision = useRef(0);
  const refreshLocalConversations = useCallback(async () => {
    const revision = ++inboxRevision.current;
    try {
      const list = await listConversations();
      if (revision !== inboxRevision.current) return;
      localConversationsRef.current = list;
      setLocalConversations(list);
    } catch {
      // Storage indisponível não interrompe chamadas ou mensagens.
    }
  }, []);

  useEffect(() => {
    void refreshLocalConversations();
  }, [refreshLocalConversations]);

  useEffect(() => {
    if (!authUserId || friendsSnapshot.friends.length === 0) return;
    let cancelled = false;
    void (async () => {
      try {
        await Promise.all(
          friendsSnapshot.friends.map(friend =>
            upsertConversation({
              id: dmConversationId(friend.profile.id),
              kind: 'dm',
              peerUserId: friend.profile.id,
              title: friend.profile.display_name || friend.profile.username,
              handle: friend.profile.username,
              avatar: friend.profile.avatar || 'orbit'
            })
          )
        );
        if (!cancelled) await refreshLocalConversations();
      } catch {
        // Ignora erro silencioso de sincronização local.
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [authUserId, friendsSnapshot.friends, refreshLocalConversations]);

  useEffect(() => {
    if (!authUserId || friendsSnapshot.friends.length === 0) return;
    const ownAvatar = profile.avatar;
    const hasCustomOwnAvatar = ownAvatar.startsWith('data:image/');
    const ownKey = `${ownAvatar.length}:${ownAvatar.slice(-16)}`;

    for (const friend of friendsSnapshot.friends) {
      if (!friend.online) continue;
      const peerId = friend.profile.id;
      if (peerId === authUserId) continue;

      if (hasCustomOwnAvatar) {
        const sendKey = `${peerId}:${ownKey}`;
        if (!sentAvatarPeersRef.current.has(sendKey)) {
          sentAvatarPeersRef.current.add(sendKey);
          void sendDirectAvatarBroadcast({
            senderId: authUserId,
            recipientId: peerId,
            avatar: ownAvatar,
            updatedAt: Date.now()
          }).catch(() => undefined);
        }
      }

      const cachedPeerConv = localConversationsRef.current.find(c => c.id === dmConversationId(peerId));
      const hasCachedPeerPhoto = Boolean(cachedPeerConv?.avatar?.startsWith('data:image/'));
      if (!hasCachedPeerPhoto && !requestedAvatarPeersRef.current.has(peerId)) {
        requestedAvatarPeersRef.current.add(peerId);
        void sendDirectAvatarRequest({
          senderId: authUserId,
          recipientId: peerId
        }).catch(() => undefined);
      }
    }
  }, [authUserId, friendsSnapshot.friends, profile.avatar]);

  const updateScopedDmMessages = useCallback((
    expectedScopeKey: string | null,
    updater: (prev: LocalMessage[]) => LocalMessage[]
  ) => {
    if (!expectedScopeKey) return;
    setActiveDmState(prev => {
      if (prev.scopeKey !== expectedScopeKey) return prev;
      const nextMessages = updater(prev.messages);
      return nextMessages === prev.messages ? prev : { ...prev, messages: nextMessages };
    });
  }, []);

  const dmDeliveryWritesRef = useRef(new Map<string, Promise<boolean>>());
  const dmAckedIdsRef = useRef(new Set<string>());
  const writeDmDelivery = useCallback((owner: string, messageId: string, delivery: 'pending' | 'sent' | 'failed' | 'delivered') => {
    if (authUserIdRef.current !== owner) return Promise.resolve(false);
    const key = `${owner}|${messageId}`;
    if (delivery === 'delivered') {
      dmAckedIdsRef.current.add(key);
      if (dmAckedIdsRef.current.size > 2048) {
        const oldest = dmAckedIdsRef.current.values().next().value;
        if (oldest) dmAckedIdsRef.current.delete(oldest);
      }
    }
    const previous = dmDeliveryWritesRef.current.get(key) ?? Promise.resolve(true);
    const write = previous.then(() => {
      if (authUserIdRef.current !== owner || (delivery !== 'delivered' && dmAckedIdsRef.current.has(key))) return false;
      return updateDelivery(messageId, delivery);
    }).catch(() => false);
    dmDeliveryWritesRef.current.set(key, write);
    void write.then(() => {
      if (dmDeliveryWritesRef.current.get(key) === write) dmDeliveryWritesRef.current.delete(key);
    });
    return write;
  }, []);

  const showDmNotice = useCallback((text: string, scopeKey: string | null = activeDmScopeKeyRef.current) => {
    if (!scopeKey) return;
    dmNoticeSeqRef.current += 1;
    setDmNotice({ id: dmNoticeSeqRef.current, scopeKey, text });
  }, []);

  const clearMediaRequestTimer = useCallback((messageId: string) => {
    const existing = mediaRequestTimersRef.current.get(messageId);
    if (existing !== undefined) {
      window.clearTimeout(existing);
      mediaRequestTimersRef.current.delete(messageId);
    }
  }, []);

  const armMediaRequestTimer = useCallback((messageId: string, expectedScopeKey: string | null = activeDmScopeKeyRef.current) => {
    clearMediaRequestTimer(messageId);
    const timer = window.setTimeout(() => {
      mediaRequestTimersRef.current.delete(messageId);
      setMediaTransferProgress(prev => {
        if (!(messageId in prev)) return prev;
        const next = { ...prev };
        delete next[messageId];
        return next;
      });
      updateScopedDmMessages(expectedScopeKey, prev =>
        prev.map(m => (m.id === messageId && m.media && m.media.status === 'transferring'
          ? { ...m, media: { ...m.media, status: 'missing' } }
          : m))
      );
      void updateMessageMedia(messageId, { status: 'missing' }).catch(() => undefined);
      showDmNotice('Amigo offline — tente baixar quando ele estiver online.', expectedScopeKey);
    }, 12_000);
    mediaRequestTimersRef.current.set(messageId, timer);
  }, [clearMediaRequestTimer, showDmNotice, updateScopedDmMessages]);

  useEffect(() => {
    if (!authUserId) return undefined;

    const clearTypingTimer = (peerId: string) => {
      const existing = typingTimersRef.current.get(peerId);
      if (existing !== undefined) {
        window.clearTimeout(existing);
        typingTimersRef.current.delete(peerId);
      }
    };

    const setPeerActivity = (peerId: string, activity: EphemeralDmActivity | null) => {
      clearTypingTimer(peerId);
      if (activity) {
        setPeerActivities(prev => {
          if (prev[peerId] === activity) return prev;
          return { ...prev, [peerId]: activity };
        });
        const timer = window.setTimeout(() => {
          typingTimersRef.current.delete(peerId);
          setPeerActivities(prev => {
            if (!(peerId in prev)) return prev;
            const next = { ...prev };
            delete next[peerId];
            return next;
          });
        }, 3800);
        typingTimersRef.current.set(peerId, timer);
      } else {
        setPeerActivities(prev => {
          if (!(peerId in prev)) return prev;
          const next = { ...prev };
          delete next[peerId];
          return next;
        });
      }
    };

    const handleIncomingDm = async (payload: EphemeralDmPayload, fromLiveBroadcast: boolean): Promise<void> => {
      if (!payload.senderId || payload.senderId === authUserId) return;
      setPeerActivity(payload.senderId, null);
      const convId = dmConversationId(payload.senderId);
      const friendMatch = friendsSnapshotRef.current.friends.find(f => f.profile.id === payload.senderId);
      const cachedConvAvatar = localConversationsRef.current.find(c => c.id === convId)?.avatar || '';
      const title = friendMatch?.profile.display_name || payload.senderName || payload.senderHandle || 'Amigo';
      const handle = friendMatch?.profile.username || payload.senderHandle || '';
      const avatar = cachedConvAvatar.startsWith('data:image/')
        ? cachedConvAvatar
        : friendMatch?.profile.avatar || payload.senderAvatar || 'orbit';
      const expectedScopeKey = makeDmScopeKey(authUserId, convId);
      const isOpenHere = activeViewRef.current === 'dm' && activeDmScopeKeyRef.current === expectedScopeKey;

      const mediaAttachment: LocalMediaAttachment | undefined = payload.media
        ? {
            id: payload.media.id,
            kind: payload.media.kind,
            mime: payload.media.mime,
            name: payload.media.name,
            size: payload.media.size,
            width: payload.media.width,
            height: payload.media.height,
            durationMs: payload.media.durationMs,
            thumbBase64: payload.media.thumbBase64,
            totalChunks: payload.media.totalChunks,
            ...(payload.media.relayPath ? { relayPath: payload.media.relayPath } : {}),
            ...(payload.media.relayKeyB64 ? { relayKeyB64: payload.media.relayKeyB64 } : {}),
            ...(payload.media.relayIvB64 ? { relayIvB64: payload.media.relayIvB64 } : {}),
            status: 'missing'
          }
        : undefined;

      const msg: LocalMessage = {
        id: payload.id,
        conversationId: convId,
        senderId: payload.senderId,
        senderName: title,
        text: payload.text,
        sentAt: payload.sentAt,
        system: false,
        delivery: null,
        ...(payload.replyTo ? { replyTo: payload.replyTo } : {}),
        ...(mediaAttachment ? { media: mediaAttachment } : {})
      };

      try {
        const result = await saveMessage(msg, {
          // Opening or loading a conversation no longer clears its unread state.
          incrementUnread: true,
          conversationMeta: {
            kind: 'dm',
            peerUserId: payload.senderId,
            title,
            handle,
            avatar
          }
        });
        if (isOpenHere && result.inserted) {
          setActiveDmState(prev => {
            if (prev.scopeKey !== expectedScopeKey) return prev;
            if (prev.hasNewer) return prev;
            if (prev.messages.some(item => item.id === result.message.id)) return prev;
            return {
              ...prev,
              messages: [...prev.messages, result.message].sort(compareMessagesAsc)
            };
          });
        }
        if (result.inserted && authUserIdRef.current === authUserId && (fromLiveBroadcast || freshIncoming(payload.sentAt))) {
          void incomingAlert('message', authUserId, payload.id, convId);
        }
        void refreshLocalConversations();
      } catch {
        // A receipt must not discard a relay copy before the local message exists.
        return;
      }

      if (authUserIdRef.current !== authUserId) return;
      void sendDirectMessageAck({
        messageId: payload.id,
        senderId: authUserId,
        recipientId: payload.senderId
      }).catch(() => undefined);

      if (fromLiveBroadcast && e2eeDeviceRef.current) {
        void deleteRelayRowByMessageId(authUserId, e2eeDeviceRef.current.deviceId, payload.id);
      }
    };

    const handleIncomingReaction = async (react: EphemeralDmReactionPayload): Promise<void> => {
      if (!react.senderId || react.senderId === authUserId) return;
      const expectedScopeKey = makeDmScopeKey(authUserId, dmConversationId(react.senderId));
      try {
        const reactions: LocalReactionsMap = await toggleMessageReaction(react.messageId, react.emoji, react.senderId);
        updateScopedDmMessages(expectedScopeKey, prev =>
          prev.map(m => {
            if (m.id !== react.messageId) return m;
            const nextMsg = { ...m };
            if (Object.keys(reactions).length > 0) nextMsg.reactions = reactions;
            else delete nextMsg.reactions;
            return nextMsg;
          })
        );
      } catch {
        // Ignora erro local de reação.
      }
    };

    const handleIncomingAvatar = async (avatarPayload: EphemeralDmAvatarPayload): Promise<void> => {
      if (!avatarPayload.senderId || avatarPayload.senderId === authUserId) return;
      const friendMatch = friendsSnapshotRef.current.friends.find(f => f.profile.id === avatarPayload.senderId);
      try {
        await upsertConversation({
          id: dmConversationId(avatarPayload.senderId),
          kind: 'dm',
          peerUserId: avatarPayload.senderId,
          ...(friendMatch
            ? {
                title: friendMatch.profile.display_name || friendMatch.profile.username,
                handle: friendMatch.profile.username
              }
            : {}),
          avatar: avatarPayload.avatar,
          forceAvatar: true
        });
        void refreshLocalConversations();
      } catch {
        // Ignora erro local de avatar.
      }
    };

    const streamLocalMediaToPeer = async (
      messageId: string,
      mediaId: string,
      mediaPath: string,
      recipientId: string
    ) => {
      try {
        const bytes = await readLocalMediaBytes(mediaPath);
        if (!bytes || bytes.byteLength === 0) return;
        const chunks = sliceMediaIntoChunks(bytes);
        const total = chunks.length;
        for (let i = 0; i < total; i += 1) {
          await sendDirectMediaChunk({
            messageId,
            mediaId,
            senderId: authUserId,
            recipientId,
            index: i,
            total,
            dataBase64: chunks[i]!
          });
          if (i < total - 1) {
            await new Promise<void>(resolve => window.setTimeout(resolve, MEDIA_CHUNK_PACING_MS));
          }
        }
      } catch {
        // Ignora falha efêmera de retransmissão.
      }
    };

    const unsubscribeDm = subscribeDirectMessages(authUserId, {
      onMessage: payload => {
        void handleIncomingDm(payload, true);
      },
      onAck: ack => {
        if (!ack.messageId || ack.recipientId !== authUserId || !ack.senderId || authUserIdRef.current !== authUserId) return;
        const ackScopeKey = ack.senderId ? makeDmScopeKey(authUserId, dmConversationId(ack.senderId)) : null;
        if (ack.readIds?.length) {
          const ids = new Set(ack.readIds);
          void applyReadReceipt(dmConversationId(ack.senderId), authUserId, [...ids]).catch(() => undefined);
          updateScopedDmMessages(ackScopeKey, prev => prev.map(item =>
            item.senderId === authUserId && ids.has(item.id) ? { ...item, delivery: 'read' as const } : item));
          return;
        }
        void writeDmDelivery(authUserId, ack.messageId, 'delivered');
        updateScopedDmMessages(ackScopeKey, prev => {
          let changed = false;
          const next = prev.map(item => {
            if (item.id !== ack.messageId || item.delivery === 'delivered' || item.delivery === 'read') return item;
            changed = true;
            return { ...item, delivery: 'delivered' as LocalMessageDelivery };
          });
          return changed ? next : prev;
        });
      },
      onMediaChunk: chunk => {
        if (!chunk.senderId || chunk.senderId === authUserId) return;
        let entry = incomingMediaChunksRef.current.get(chunk.mediaId);
        if (!entry) {
          entry = {
            messageId: chunk.messageId,
            senderId: chunk.senderId,
            total: chunk.total,
            received: 0,
            chunks: new Array<string | undefined>(chunk.total)
          };
          incomingMediaChunksRef.current.set(chunk.mediaId, entry);
        }
        if (entry.finalizing || chunk.index < 0 || chunk.index >= entry.total) return;
        if (entry.chunks[chunk.index] === undefined) {
          entry.chunks[chunk.index] = chunk.dataBase64;
          entry.received += 1;
        }
        const progress = Math.min(1, entry.received / Math.max(1, entry.total));
        const chunkScopeKey = makeDmScopeKey(authUserId, dmConversationId(chunk.senderId));
        setMediaTransferProgress(prev => ({ ...prev, [chunk.messageId]: progress }));
        updateScopedDmMessages(chunkScopeKey, prev =>
          prev.map(m => (m.id === chunk.messageId && m.media && m.media.status !== 'transferring'
            ? { ...m, media: { ...m.media, status: 'transferring' } }
            : m))
        );
        if (entry.received < entry.total) {
          armMediaRequestTimer(chunk.messageId, chunkScopeKey);
        } else {
          clearMediaRequestTimer(chunk.messageId);
        }

        if (entry.received >= entry.total) {
          entry.finalizing = true;
          const completeChunks = entry.chunks.map(part => part ?? '');
          const resolvedMsgId = entry.messageId;
          const resolvedSenderId = entry.senderId;
          const knownMime = entry.mime;
          incomingMediaChunksRef.current.delete(chunk.mediaId);

          void (async () => {
            try {
              const bytes = assembleMediaChunks(completeChunks);
              if (bytes.byteLength === 0) return;

              let mime = knownMime;
              if (!mime) {
                const openMatch = activeDmMessagesRef.current.find(m => m.id === resolvedMsgId);
                mime = openMatch?.media?.mime;
              }
              if (!mime) {
                const convMsgs = await getMessages(dmConversationId(resolvedSenderId), 300).catch(() => []);
                mime = convMsgs.find(m => m.id === resolvedMsgId)?.media?.mime;
              }
              const finalMime = mime || 'application/octet-stream';
              const saved = await saveLocalMedia(chunk.mediaId, bytes, finalMime);
              if (!saved) return;

              await updateMessageMedia(resolvedMsgId, {
                path: saved.mediaPath,
                size: saved.size,
                status: 'ready',
                relayPath: '',
                relayKeyB64: '',
                relayIvB64: ''
              });

              updateScopedDmMessages(makeDmScopeKey(authUserId, dmConversationId(resolvedSenderId)), prev =>
                prev.map(m => {
                  if (m.id !== resolvedMsgId || !m.media) return m;
                  const nextMedia: LocalMediaAttachment = {
                    ...m.media,
                    path: saved.mediaPath,
                    size: saved.size,
                    status: 'ready'
                  };
                  delete nextMedia.relayPath;
                  delete nextMedia.relayKeyB64;
                  delete nextMedia.relayIvB64;
                  return { ...m, media: nextMedia };
                })
              );

              void sendDirectMessageAck({
                messageId: resolvedMsgId,
                senderId: authUserId,
                recipientId: resolvedSenderId
              }).catch(() => undefined);

              void refreshLocalConversations();
            } finally {
              setMediaTransferProgress(prev => {
                if (!(resolvedMsgId in prev)) return prev;
                const next = { ...prev };
                delete next[resolvedMsgId];
                return next;
              });
            }
          })();
        }
      },
      onMediaRequest: req => {
        if (!req.senderId || req.senderId === authUserId) return;
        void (async () => {
          let target = activeDmMessagesRef.current.find(m => m.id === req.messageId);
          if (!target) {
            const convMsgs = await getMessages(dmConversationId(req.senderId), 300).catch(() => []);
            target = convMsgs.find(m => m.id === req.messageId);
          }
          if (!target?.media?.path || target.media.id !== req.mediaId) return;
          await streamLocalMediaToPeer(req.messageId, req.mediaId, target.media.path, req.senderId);
        })();
      },
      onReaction: react => {
        void handleIncomingReaction(react);
      },
      onTyping: typing => {
        if (!typing.senderId || typing.senderId === authUserId) return;
        const nextActivity: EphemeralDmActivity | null = typing.typing
          ? (typing.activity === 'recording' ? 'recording' : 'typing')
          : null;
        setPeerActivity(typing.senderId, nextActivity);
      },
      onAvatar: avatarPayload => {
        void handleIncomingAvatar(avatarPayload);
      },
      onAvatarRequest: req => {
        if (!req.senderId || req.senderId === authUserId) return;
        const ownAvatar = profileRef.current.avatar;
        if (!ownAvatar.startsWith('data:image/')) return;
        void sendDirectAvatarBroadcast({
          senderId: authUserId,
          recipientId: req.senderId,
          avatar: ownAvatar,
          updatedAt: Date.now()
        }).catch(() => undefined);
      }
    });

    let cancelled = false;

    const drainPendingRelayQueue = async () => {
      if (cancelled || authUserIdRef.current !== authUserId) return;
      const device = e2eeDeviceRef.current;
      if (!device) return;
      if (drainingRelayRef.current) {
        drainQueuedAgainRef.current = true;
        return;
      }
      drainingRelayRef.current = true;
      try {
        do {
          drainQueuedAgainRef.current = false;
          const rows = await fetchPendingRelayRows(authUserId, device.deviceId);
          if (rows.length === 0 || cancelled) break;
          const idsToDelete: string[] = [];
          for (const row of rows) {
            if (cancelled) break;
            const envelope = await decryptRelayEnvelope({
              senderId: row.sender_id,
              recipientId: row.recipient_id,
              recipientDeviceId: row.recipient_device_id,
              messageId: row.message_id,
              epkSpki: row.epk_spki,
              ivB64: row.iv_b64,
              ciphertextB64: row.ciphertext_b64,
              privateKey: device.privateKey
            });
            if (envelope) {
              if (envelope.kind === 'dm') {
                const dm = sanitizeIncomingDmPayload(envelope.payload);
                if (dm && dm.senderId === row.sender_id && dm.recipientId === authUserId) {
                  await handleIncomingDm(dm, false);
                }
              } else if (envelope.kind === 'dm-react') {
                const react = sanitizeIncomingReactionPayload(envelope.payload);
                if (react && react.senderId === row.sender_id && react.recipientId === authUserId) {
                  await handleIncomingReaction(react);
                }
              } else if (envelope.kind === 'dm-avatar') {
                const av = sanitizeIncomingAvatarPayload(envelope.payload);
                if (av && av.senderId === row.sender_id && av.recipientId === authUserId) {
                  await handleIncomingAvatar(av);
                }
              }
            }
            idsToDelete.push(row.id);
          }
          if (idsToDelete.length > 0) {
            await deleteRelayRowsByIds(idsToDelete);
          }
        } while (drainQueuedAgainRef.current && !cancelled);
      } finally {
        drainingRelayRef.current = false;
      }
    };

    void getOrCreateLocalE2eeDevice()
      .then(async device => {
        if (cancelled || authUserIdRef.current !== authUserId) return;
        e2eeDeviceRef.current = device;
        const platform = window.screenLinkDesktop?.isDesktop ? 'desktop' : 'web';
        await registerE2eeDevice(authUserId, device.deviceId, device.publicKeySpki, platform);
        await drainPendingRelayQueue();
      })
      .catch(() => undefined);

    const unsubscribeRelay = subscribeRelayQueueInserts(authUserId, () => {
      void drainPendingRelayQueue();
    });

    const handleWakeDrain = () => {
      void drainPendingRelayQueue();
    };
    window.addEventListener('focus', handleWakeDrain);
    window.addEventListener('online', handleWakeDrain);
    const relayPollTimer = window.setInterval(handleWakeDrain, 30_000);

    return () => {
      cancelled = true;
      unsubscribeDm();
      unsubscribeRelay();
      window.removeEventListener('focus', handleWakeDrain);
      window.removeEventListener('online', handleWakeDrain);
      window.clearInterval(relayPollTimer);
      for (const timer of typingTimersRef.current.values()) {
        window.clearTimeout(timer);
      }
      typingTimersRef.current.clear();
      for (const timer of mediaRequestTimersRef.current.values()) {
        window.clearTimeout(timer);
      }
      mediaRequestTimersRef.current.clear();
      e2eeRecipientCacheRef.current.clear();
      setPeerActivities({});
    };
  }, [armMediaRequestTimer, authUserId, clearMediaRequestTimer, incomingAlert, refreshLocalConversations, updateScopedDmMessages, writeDmDelivery]);

  const loadDmHistory = useCallback(async (
    convId: string,
    options?: { syncItem?: MergedConversationItem }
  ) => {
    const scopeKey = makeDmScopeKey(authUserIdRef.current, convId);
    activeDmScopeKeyRef.current = scopeKey;
    const { token } = dmLoadGuardRef.current.begin(scopeKey);
    setActiveDmState({
      ...EMPTY_ACTIVE_DM_STATE,
      scopeKey,
      status: 'loading'
    });
    try {
      const page = await getMessagesPage(convId, { limit: DM_PAGE_SIZE });
      if (!dmLoadGuardRef.current.isCurrent(token, activeDmScopeKeyRef.current)) return;
      setActiveDmState({
        scopeKey,
        status: 'ready',
        error: '',
        messages: page.messages,
        hasOlder: page.hasMore,
        olderCursor: page.nextCursor,
        hasNewer: false,
        newerCursor: null,
        loadingOlder: false
      });
      if (options?.syncItem) {
        await upsertConversation({
          id: convId,
          kind: 'dm',
          peerUserId: options.syncItem.peerUserId,
          title: options.syncItem.title,
          handle: options.syncItem.handle,
          avatar: options.syncItem.avatar
        }).catch(() => undefined);
      }
    } catch {
      if (!dmLoadGuardRef.current.isCurrent(token, activeDmScopeKeyRef.current)) return;
      setActiveDmState({
        ...EMPTY_ACTIVE_DM_STATE,
        scopeKey,
        status: 'error',
        error: 'Não foi possível carregar o histórico local.'
      });
    }
  }, []);

  const dmReadRef = useRef(new Map<string, string>());
  const handleLatestVisibleDmMessage = useCallback(async (convId: string, messageId: string) => {
    const owner = authUserIdRef.current;
    const scope = makeDmScopeKey(owner, convId);
    const eligible = () => owner && authUserIdRef.current === owner && activeViewRef.current === 'dm'
      && activeDmScopeKeyRef.current === scope && document.visibilityState === 'visible' && document.hasFocus()
      && activeDmStateRef.current.status === 'ready' && !activeDmStateRef.current.hasNewer
      && activeDmStateRef.current.messages.at(-1)?.id === messageId;
    if (!eligible() || dmReadRef.current.get(scope) === messageId) return;
    dmReadRef.current.set(scope, messageId);
    try {
      // Compare and clear in one transaction, so a later arrival stays unread.
      if (await markRead(convId, messageId) && authUserIdRef.current === owner) await refreshLocalConversations();
    } catch {
      // A later viewport report can retry a failed write.
    } finally {
      if (dmReadRef.current.get(scope) === messageId) dmReadRef.current.delete(scope);
    }
  }, [refreshLocalConversations]);

  const handleLoadOlderDmMessages = useCallback(async () => {
    const convId = activeDmIdRef.current;
    const expectedScopeKey = activeDmScopeKeyRef.current;
    const curr = activeDmStateRef.current;
    if (!convId || !expectedScopeKey || curr.scopeKey !== expectedScopeKey) return;
    if (!curr.hasOlder || !curr.olderCursor || curr.loadingOlder) return;
    const cursor = curr.olderCursor;
    const { token } = dmLoadGuardRef.current.begin(expectedScopeKey);
    setActiveDmState(prev => (
      prev.scopeKey === expectedScopeKey ? { ...prev, loadingOlder: true } : prev
    ));
    try {
      const page = await getMessagesPage(convId, {
        limit: DM_PAGE_SIZE,
        beforeSentAt: cursor.sentAt,
        beforeId: cursor.id
      });
      if (!dmLoadGuardRef.current.isCurrent(token, activeDmScopeKeyRef.current)) return;
      setActiveDmState(prev => {
        if (prev.scopeKey !== expectedScopeKey) return prev;
        if (prev.olderCursor?.id !== cursor.id || prev.olderCursor?.sentAt !== cursor.sentAt) {
          return { ...prev, loadingOlder: false };
        }
        const existingIds = new Set(prev.messages.map(m => m.id));
        const olderUnique = page.messages.filter(m => !existingIds.has(m.id));
        const merged = [...olderUnique, ...prev.messages].sort(compareMessagesAsc);
        return {
          ...prev,
          messages: merged,
          hasOlder: page.hasMore,
          olderCursor: page.nextCursor,
          loadingOlder: false
        };
      });
    } catch {
      if (!dmLoadGuardRef.current.isCurrent(token, activeDmScopeKeyRef.current)) return;
      setActiveDmState(prev => (
        prev.scopeKey === expectedScopeKey ? { ...prev, loadingOlder: false } : prev
      ));
      showDmNotice('Não foi possível carregar mensagens anteriores.', expectedScopeKey);
    }
  }, [showDmNotice]);

  const handleJumpToLatestDmMessages = useCallback(async () => {
    const convId = activeDmIdRef.current;
    if (!convId) return;
    await loadDmHistory(convId);
  }, [loadDmHistory]);

  const handleJumpToDmMessage = useCallback(async (messageId: string): Promise<boolean> => {
    const convId = activeDmIdRef.current;
    const expectedScopeKey = activeDmScopeKeyRef.current;
    if (!convId || !expectedScopeKey || !messageId) return false;
    const { token } = dmLoadGuardRef.current.begin(expectedScopeKey);
    try {
      const res = await getMessagesAround(convId, messageId, {
        beforeLimit: DM_AROUND_WINDOW,
        afterLimit: DM_AROUND_WINDOW
      });
      if (!dmLoadGuardRef.current.isCurrent(token, activeDmScopeKeyRef.current)) return false;
      if (!res.found) return false;
      setActiveDmState({
        scopeKey: expectedScopeKey,
        status: 'ready',
        error: '',
        messages: res.messages,
        hasOlder: res.hasOlder,
        olderCursor: res.olderCursor,
        hasNewer: res.hasNewer,
        newerCursor: res.newerCursor,
        loadingOlder: false
      });
      return true;
    } catch {
      return false;
    }
  }, []);

  const handleSelectDm = useCallback((item: MergedConversationItem) => {
    const convId = item.conversationId;
    activeDmIdRef.current = convId;
    activeDmScopeKeyRef.current = makeDmScopeKey(authUserIdRef.current, convId);
    activeViewRef.current = 'dm';
    setActiveDmId(convId);
    setActiveView('dm');
    setMobileCallsOpen(false);
    void loadDmHistory(convId, { syncItem: item });
  }, [loadDmHistory]);

  const handleRetryLoadDmHistory = useCallback(() => {
    const convId = activeDmIdRef.current;
    if (!convId) return;
    void loadDmHistory(convId);
  }, [loadDmHistory]);

  const enqueueE2eeForRecipient = useCallback(async (
    recipientId: string,
    messageId: string,
    envelope: E2eeEnvelope
  ): Promise<boolean> => {
    const uid = authUserIdRef.current;
    if (!uid || !recipientId || !messageId) return false;
    try {
      const now = Date.now();
      const cached = e2eeRecipientCacheRef.current.get(recipientId);
      const ttl = cached && cached.devices.length > 0 ? 120_000 : 15_000;
      let devices: Array<{ device_id: string; public_key_spki: string }>;
      if (cached && now - cached.fetchedAt < ttl) {
        devices = cached.devices;
      } else {
        devices = await fetchRecipientE2eeDevices(recipientId);
        e2eeRecipientCacheRef.current.set(recipientId, { fetchedAt: now, devices });
      }
      const myDeviceId = e2eeDeviceRef.current?.deviceId;
      const targets = devices.filter(
        d => !(recipientId === uid && myDeviceId && d.device_id === myDeviceId)
      );
      if (targets.length === 0) return false;
      const rows = await Promise.all(
        targets.map(async target => {
          const encrypted = await encryptRelayEnvelope({
            senderId: uid,
            recipientId,
            recipientDeviceId: target.device_id,
            recipientPublicKeySpki: target.public_key_spki,
            messageId,
            envelope
          });
          return {
            sender_id: uid,
            recipient_id: recipientId,
            recipient_device_id: target.device_id,
            message_id: messageId,
            epk_spki: encrypted.epkSpki,
            iv_b64: encrypted.ivB64,
            ciphertext_b64: encrypted.ciphertextB64
          };
        })
      );
      return await enqueueEncryptedRelayRows(rows);
    } catch {
      return false;
    }
  }, []);

  const directDmDispatchLanesRef = useRef(new Map<string, Promise<void>>());
  const handleSendDm = useCallback(async (
    peerUserId: string,
    rawText: string,
    options?: SendDmOptions
  ): Promise<boolean> => {
    const uid = authUserIdRef.current;
    const text = rawText.replace(/\r\n?/g, '\n').trim().slice(0, 4_000);
    const mediaFile = options?.mediaFile;
    if (!uid || !peerUserId || (!text && !mediaFile)) return false;

    const convId = dmConversationId(peerUserId);
    const originScopeKey = makeDmScopeKey(uid, convId);
    const stillComposing = () => authUserIdRef.current === uid && activeViewRef.current === 'dm'
      && activeDmScopeKeyRef.current === originScopeKey;
    if (!stillComposing()) return false;
    const friend = friendsSnapshotRef.current.friends.find(f => f.profile.id === peerUserId);
    const existingConv = localConversationsRef.current.find(c => c.id === convId);
    const title = friend?.profile.display_name || existingConv?.title || 'Amigo';
    const handle = friend?.profile.username || existingConv?.handle || '';
    const avatar = friend?.profile.avatar || existingConv?.avatar || 'orbit';
    const id = typeof crypto.randomUUID === 'function'
      ? crypto.randomUUID()
      : `dm-${Date.now()}-${randomSecret(6)}`;
    const sentAt = options?.sentAt ?? Date.now();
    const senderName = profileRef.current.name;
    const senderHandle = cloudProfileRef.current?.username || '';
    const senderAvatar = AVATARS.some(item => item.id === profileRef.current.avatar) ? profileRef.current.avatar : 'orbit';
    const replyTo = options?.replyTo;

    let localMedia: LocalMediaAttachment | undefined;
    let ephemeralMedia: EphemeralMediaMeta | undefined;

    if (mediaFile) {
      const isVideo = mediaFile.type.startsWith('video/');
      const isAudio = mediaFile.type.startsWith('audio/');
      const prepared = isVideo
        ? await prepareVideoForSend(mediaFile)
        : isAudio
          ? options?.audioDurationMs === undefined
            ? await prepareAudioFileForSend(mediaFile)
            : await prepareAudioForSend(mediaFile, options.audioDurationMs)
          : options?.sticker
            ? await prepareSticker(mediaFile)
            : await preparePhotoForSend(mediaFile, mediaFile.name);
      const mediaKind: 'image' | 'video' | 'audio' = isVideo ? 'video' : isAudio ? 'audio' : 'image';
      const mediaId = `m_${Date.now()}_${randomSecret(6).replace(/[^a-zA-Z0-9_-]/g, '')}`;
      if (!stillComposing()) return false;
      const saved = await saveLocalMedia(mediaId, prepared.bytes, prepared.mime);
      if (!saved) {
        throw new Error('Não foi possível salvar a mídia neste dispositivo.');
      }
      const totalChunks = Math.max(1, Math.ceil(saved.size / MEDIA_CHUNK_BYTES));
      const durationMs = 'durationMs' in prepared ? prepared.durationMs : undefined;
      const width = 'width' in prepared ? prepared.width : undefined;
      const height = 'height' in prepared ? prepared.height : undefined;
      const thumbBase64 = 'thumbBase64' in prepared ? prepared.thumbBase64 : undefined;

      localMedia = {
        id: mediaId,
        kind: mediaKind,
        mime: prepared.mime,
        path: saved.mediaPath,
        name: prepared.name,
        size: saved.size,
        ...(width !== undefined ? { width } : {}),
        ...(height !== undefined ? { height } : {}),
        ...(durationMs !== undefined ? { durationMs } : {}),
        ...(thumbBase64 ? { thumbBase64 } : {}),
        totalChunks,
        status: 'ready'
      };

      ephemeralMedia = {
        id: mediaId,
        kind: mediaKind,
        mime: prepared.mime,
        name: prepared.name,
        size: saved.size,
        ...(width !== undefined ? { width } : {}),
        ...(height !== undefined ? { height } : {}),
        ...(durationMs !== undefined ? { durationMs } : {}),
        totalChunks,
        ...(thumbBase64 ? { thumbBase64 } : {})
      };
    }

    const localMsg: LocalMessage = {
      id,
      conversationId: convId,
      senderId: uid,
      senderName,
      text,
      sentAt,
      system: false,
      delivery: 'pending',
      ...(replyTo ? { replyTo } : {}),
      ...(localMedia ? { media: localMedia } : {})
    };

    if (!stillComposing()) return false;
    try {
      const result = await saveMessage(localMsg, {
        incrementUnread: false,
        conversationMeta: { kind: 'dm', peerUserId, title, handle, avatar }
      });
      if (!result.inserted) return false;
    } catch {
      return false;
    }

    // The durable insert is the creator's receipt. Refresh or transport failure cannot undo it.
    if (authUserIdRef.current === uid) {
      updateScopedDmMessages(originScopeKey, prev => prev.some(message => message.id === id)
        ? prev : [...prev, localMsg].sort(compareMessagesAsc));
      void refreshLocalConversations().catch(() => undefined);
    }

    const setFinalDelivery = (delivery: 'sent' | 'failed') => {
      if (authUserIdRef.current !== uid) return;
      updateScopedDmMessages(originScopeKey, prev => prev.map(message =>
        message.id === id && message.delivery !== 'delivered' && message.delivery !== 'read' ? { ...message, delivery } : message));
      void writeDmDelivery(uid, id, delivery);
    };
    const previous = directDmDispatchLanesRef.current.get(originScopeKey) ?? Promise.resolve();
    const send = previous.then(async () => {
      if (authUserIdRef.current !== uid) return;
      if (ephemeralMedia && localMedia?.path) {
        // Reload only this attachment once its turn arrives; queued media never retain all byte arrays.
        const rawBytes = await readLocalMediaBytes(localMedia.path);
        if (!rawBytes?.length) { setFinalDelivery('failed'); return; }
        if (authUserIdRef.current !== uid) return;
        try {
          const encrypted = await encryptMediaBytes(ephemeralMedia.id, rawBytes);
          if (authUserIdRef.current !== uid) return;
          const uploadedPath = await uploadEncryptedMediaRelay(peerUserId, uid, ephemeralMedia.id, encrypted.encryptedBytes);
          if (uploadedPath) {
            ephemeralMedia = {
              ...ephemeralMedia,
              relayPath: uploadedPath,
              relayKeyB64: encrypted.relayKeyB64,
              relayIvB64: encrypted.relayIvB64
            };
          }
        } catch {
          // Existing direct/on-demand path remains available if the media relay is unavailable.
        }
      }
      if (authUserIdRef.current !== uid) return;
      const payload: EphemeralDmPayload = {
        id, senderId: uid, senderName, senderHandle, senderAvatar,
        recipientId: peerUserId, text, sentAt,
        ...(replyTo ? { replyTo } : {}),
        ...(ephemeralMedia ? { media: ephemeralMedia } : {})
      };
      const results = await Promise.allSettled([
        sendDirectMessageBroadcast(payload),
        enqueueE2eeForRecipient(peerUserId, id, { kind: 'dm', payload })
      ]);
      setFinalDelivery(results.some(result => result.status === 'fulfilled' && result.value) ? 'sent' : 'failed');
    }).catch(() => setFinalDelivery('failed'));
    directDmDispatchLanesRef.current.set(originScopeKey, send);
    void send.then(() => {
      if (directDmDispatchLanesRef.current.get(originScopeKey) === send) directDmDispatchLanesRef.current.delete(originScopeKey);
    });
    return true;
  }, [enqueueE2eeForRecipient, refreshLocalConversations, updateScopedDmMessages, writeDmDelivery]);

  const handleSendAudio = useCallback((
    peerUserId: string,
    blob: Blob,
    durationMs: number,
    replyTo?: LocalReplyPreview
  ): Promise<boolean> => {
    if (!blob.size) return Promise.resolve(false);
    const mime = blob.type || 'audio/webm';
    const file = new File([blob], mime.includes('mp4') ? 'audio.m4a' : 'audio.webm', { type: mime });
    return handleSendDm(peerUserId, '', {
      mediaFile: file,
      audioDurationMs: durationMs,
      ...(replyTo ? { replyTo } : {})
    });
  }, [handleSendDm]);

  const activeDmRetriesRef = useRef(new Set<string>());
  const handleRetryDm = useCallback((message: LocalMessage) => {
    const uid = authUserIdRef.current;
    const conv = localConversationsRef.current.find(c => c.id === message.conversationId);
    const peerUserId = conv?.peerUserId;
    if (!uid || !peerUserId || uid !== message.senderId || message.delivery !== 'failed') return;

    const targetScopeKey = makeDmScopeKey(uid, message.conversationId);
    const retryKey = `${targetScopeKey}|${message.id}`;
    const current = activeDmStateRef.current.messages.find(item => item.id === message.id);
    if (activeDmScopeKeyRef.current !== targetScopeKey || current?.delivery !== 'failed' ||
      activeDmRetriesRef.current.has(retryKey)) return;
    activeDmRetriesRef.current.add(retryKey);
    updateScopedDmMessages(targetScopeKey, prev => prev.map(m => (m.id === message.id ? { ...m, delivery: 'pending' } : m)));
    void writeDmDelivery(uid, message.id, 'pending');

    const ownAvatar = AVATARS.some(item => item.id === profileRef.current.avatar) ? profileRef.current.avatar : 'orbit';
    void (async () => {
      let ephemeralMedia: EphemeralMediaMeta | undefined;
      if (authUserIdRef.current !== uid) return;
      if (message.media) {
        if (!message.media.path) throw new Error('O arquivo original não está mais disponível.');
        const size = message.media.size ?? 0;
        const totalChunks = message.media.totalChunks && message.media.totalChunks > 0
          ? message.media.totalChunks
          : size > 0
            ? Math.max(1, Math.ceil(size / MEDIA_CHUNK_BYTES))
            : 1;
        ephemeralMedia = {
          id: message.media.id,
          kind: message.media.kind,
          mime: message.media.mime,
          name: message.media.name || (message.media.kind === 'video' ? 'video.mp4' : message.media.kind === 'audio' ? 'audio.m4a' : 'foto.jpg'),
          size,
          ...(message.media.width !== undefined ? { width: message.media.width } : {}),
          ...(message.media.height !== undefined ? { height: message.media.height } : {}),
          ...(message.media.durationMs !== undefined ? { durationMs: message.media.durationMs } : {}),
          totalChunks,
          ...(message.media.thumbBase64 ? { thumbBase64: message.media.thumbBase64 } : {})
        };
        if (message.media.path) {
          try {
            const rawBytes = await readLocalMediaBytes(message.media.path);
            if (rawBytes && rawBytes.byteLength > 0) {
              const encrypted = await encryptMediaBytes(message.media.id, rawBytes);
              if (authUserIdRef.current !== uid) return;
              const relayObjectId = `${message.media.id}_${randomSecret(6).replace(/[^a-zA-Z0-9_-]/g, '')}`;
              const uploadedPath = await uploadEncryptedMediaRelay(peerUserId, uid, relayObjectId, encrypted.encryptedBytes);
              if (uploadedPath) {
                ephemeralMedia.relayPath = uploadedPath;
                ephemeralMedia.relayKeyB64 = encrypted.relayKeyB64;
                ephemeralMedia.relayIvB64 = encrypted.relayIvB64;
              }
            }
          } catch {
            // Fallback silencioso para envio live P2P sem relay de mídia.
          }
        }
      }

      const retryPayload: EphemeralDmPayload = {
        id: message.id,
        senderId: uid,
        senderName: profileRef.current.name,
        senderHandle: cloudProfileRef.current?.username || '',
        senderAvatar: ownAvatar,
        recipientId: peerUserId,
        text: message.text,
        sentAt: message.sentAt,
        ...(message.replyTo ? { replyTo: message.replyTo } : {}),
        ...(ephemeralMedia ? { media: ephemeralMedia } : {})
      };
      if (authUserIdRef.current !== uid) return;
      const results = await Promise.allSettled([
        sendDirectMessageBroadcast(retryPayload),
        enqueueE2eeForRecipient(peerUserId, message.id, { kind: 'dm', payload: retryPayload })
      ]);
      const ok = results.some(result => result.status === 'fulfilled' && result.value);

      if (ok) {
        let alreadyDelivered = false;
        updateScopedDmMessages(targetScopeKey, prev =>
          prev.map(m => {
            if (m.id !== message.id) return m;
            if (m.delivery === 'delivered' || m.delivery === 'read') {
              alreadyDelivered = true;
              return m;
            }
            return { ...m, delivery: 'sent' };
          })
        );
        if (!alreadyDelivered) void writeDmDelivery(uid, message.id, 'sent');
      } else {
        updateScopedDmMessages(targetScopeKey, prev => prev.map(m => (m.id === message.id && m.delivery !== 'delivered' && m.delivery !== 'read' ? { ...m, delivery: 'failed' } : m)));
        void writeDmDelivery(uid, message.id, 'failed');
      }
    })().catch(error => {
      if (authUserIdRef.current !== uid) return;
      updateScopedDmMessages(targetScopeKey, prev => prev.map(item =>
        item.id === message.id && item.delivery !== 'delivered' && item.delivery !== 'read' ? { ...item, delivery: 'failed' } : item));
      void writeDmDelivery(uid, message.id, 'failed');
      showDmNotice(error instanceof Error ? error.message : 'Não foi possível reenviar.', targetScopeKey);
    }).finally(() => activeDmRetriesRef.current.delete(retryKey));
  }, [enqueueE2eeForRecipient, showDmNotice, updateScopedDmMessages, writeDmDelivery]);

  const handleToggleDmReaction = useCallback((message: LocalMessage, emoji: string) => {
    const uid = authUserIdRef.current;
    const conv = localConversationsRef.current.find(c => c.id === message.conversationId);
    const peerUserId = conv?.peerUserId || (message.conversationId.startsWith('dm:') ? message.conversationId.slice(3) : '');
    if (!uid || !emoji) return;
    const targetScopeKey = makeDmScopeKey(uid, message.conversationId);

    void toggleMessageReaction(message.id, emoji, uid)
      .then((reactions: LocalReactionsMap) => {
        updateScopedDmMessages(targetScopeKey, prev =>
          prev.map(m => {
            if (m.id !== message.id) return m;
            const nextMsg = { ...m };
            if (Object.keys(reactions).length > 0) nextMsg.reactions = reactions;
            else delete nextMsg.reactions;
            return nextMsg;
          })
        );
      })
      .catch(() => undefined);

    if (peerUserId) {
      const reactPayload: EphemeralDmReactionPayload = {
        messageId: message.id,
        senderId: uid,
        recipientId: peerUserId,
        emoji
      };
      void sendDirectReaction(reactPayload).catch(() => undefined);
      const reactMsgId = `react:${message.id}:${uid}:${Date.now()}`;
      void enqueueE2eeForRecipient(peerUserId, reactMsgId, {
        kind: 'dm-react',
        payload: reactPayload
      });
    }
  }, [enqueueE2eeForRecipient, updateScopedDmMessages]);

  const handleDeleteDmMessage = useCallback((message: LocalMessage) => {
    const targetScopeKey = makeDmScopeKey(authUserIdRef.current, message.conversationId);
    void deleteLocalMessage(message.id)
      .then(result => {
        if (result.deleted) {
          updateScopedDmMessages(targetScopeKey, prev => prev.filter(m => m.id !== message.id));
          void refreshLocalConversations();
        }
      })
      .catch(() => undefined);
  }, [refreshLocalConversations, updateScopedDmMessages]);

  const handleRequestMissingMedia = useCallback((message: LocalMessage) => {
    const uid = authUserIdRef.current;
    const media = message.media;
    const conv = localConversationsRef.current.find(c => c.id === message.conversationId);
    const peerUserId = conv?.peerUserId || (message.conversationId.startsWith('dm:') ? message.conversationId.slice(3) : '');
    if (!uid || !peerUserId || !media) return;
    const targetScopeKey = makeDmScopeKey(uid, message.conversationId);

    updateScopedDmMessages(targetScopeKey, prev =>
      prev.map(m => (m.id === message.id && m.media ? { ...m, media: { ...m.media, status: 'transferring' } } : m))
    );
    setMediaTransferProgress(prev => ({ ...prev, [message.id]: 0.12 }));
    void updateMessageMedia(message.id, { status: 'transferring' }).catch(() => undefined);

    const startLiveFallback = () => {
      armMediaRequestTimer(message.id, targetScopeKey);
      void sendDirectMediaRequest({
        messageId: message.id,
        mediaId: media.id,
        senderId: uid,
        recipientId: peerUserId
      }).catch(() => undefined);
    };

    if (media.relayPath && media.relayKeyB64 && media.relayIvB64) {
      const relayPath = media.relayPath;
      const relayKeyB64 = media.relayKeyB64;
      const relayIvB64 = media.relayIvB64;

      void (async () => {
        try {
          const encryptedBytes = await downloadEncryptedMediaRelay(relayPath);
          if (encryptedBytes) {
            setMediaTransferProgress(prev => ({ ...prev, [message.id]: 0.68 }));
            const plainBytes = await decryptMediaBytes(media.id, encryptedBytes, relayKeyB64, relayIvB64);
            if (plainBytes && plainBytes.byteLength > 0) {
              const saved = await saveLocalMedia(media.id, plainBytes, media.mime);
              if (saved) {
                clearMediaRequestTimer(message.id);
                await updateMessageMedia(message.id, {
                  path: saved.mediaPath,
                  size: saved.size,
                  status: 'ready',
                  relayPath: '',
                  relayKeyB64: '',
                  relayIvB64: ''
                });
                void deleteEncryptedMediaRelay(relayPath);

                updateScopedDmMessages(targetScopeKey, prev =>
                  prev.map(m => {
                    if (m.id !== message.id || !m.media) return m;
                    const nextMedia: LocalMediaAttachment = {
                      ...m.media,
                      path: saved.mediaPath,
                      size: saved.size,
                      status: 'ready'
                    };
                    delete nextMedia.relayPath;
                    delete nextMedia.relayKeyB64;
                    delete nextMedia.relayIvB64;
                    return { ...m, media: nextMedia };
                  })
                );

                setMediaTransferProgress(prev => {
                  if (!(message.id in prev)) return prev;
                  const next = { ...prev };
                  delete next[message.id];
                  return next;
                });

                void sendDirectMessageAck({
                  messageId: message.id,
                  senderId: uid,
                  recipientId: peerUserId
                }).catch(() => undefined);

                void refreshLocalConversations();
                return;
              }
            }
          }
        } catch {
          // Falha no download/descriptografia do relay — cai para o fallback live P2P abaixo.
        }
        startLiveFallback();
      })();
      return;
    }

    startLiveFallback();
  }, [armMediaRequestTimer, clearMediaRequestTimer, refreshLocalConversations, updateScopedDmMessages]);

  const handleDmActivityChange = useCallback((peerUserId: string, activity: EphemeralDmActivity | null) => {
    const uid = authUserIdRef.current;
    if (!uid || !peerUserId) return;
    void sendDirectTyping({
      senderId: uid,
      recipientId: peerUserId,
      typing: activity !== null,
      ...(activity ? { activity } : {})
    }).catch(() => undefined);
  }, []);

  const handleClearDm = useCallback(async (convId: string) => {
    const scopeKey = makeDmScopeKey(authUserIdRef.current, convId);
    if (clearingHistoryScopesRef.current.has(scopeKey)) return;
    setClearingHistoryScopes(prev => {
      const next = new Set(prev);
      next.add(scopeKey);
      clearingHistoryScopesRef.current = next;
      return next;
    });
    const hadMessages =
      (activeDmScopeKeyRef.current === scopeKey && activeDmMessagesRef.current.length > 0) ||
      Boolean(localConversationsRef.current.find(c => c.id === convId && c.lastMessageAt > 0));
    try {
      const ok = await clearConversation(convId);
      if (hadMessages && !ok) {
        showDmNotice('Não foi possível limpar o histórico local. Tente novamente.', scopeKey);
        return;
      }
      setActiveDmState(prev => (
        prev.scopeKey === scopeKey ? { ...EMPTY_ACTIVE_DM_STATE, scopeKey, status: 'ready' } : prev
      ));
      await refreshLocalConversations();
    } catch {
      showDmNotice('Não foi possível limpar o histórico local. Tente novamente.', scopeKey);
    } finally {
      setClearingHistoryScopes(prev => {
        if (!prev.has(scopeKey)) return prev;
        const next = new Set(prev);
        next.delete(scopeKey);
        clearingHistoryScopesRef.current = next;
        return next;
      });
    }
  }, [refreshLocalConversations, showDmNotice, updateScopedDmMessages]);

  const handleClearDmMedia = useCallback(async (convId: string) => {
    const scopeKey = makeDmScopeKey(authUserIdRef.current, convId);
    if (clearingMediaScopesRef.current.has(scopeKey)) return;
    setClearingMediaScopes(prev => {
      const next = new Set(prev);
      next.add(scopeKey);
      clearingMediaScopesRef.current = next;
      return next;
    });
    try {
      const res = await clearLocalConversationMedia(convId);
      await refreshLocalConversations();
      if (activeDmScopeKeyRef.current === scopeKey) {
        try {
          const page = await getMessagesPage(convId, { limit: DM_PAGE_SIZE });
          if (activeDmScopeKeyRef.current === scopeKey) {
            setActiveDmState({
              scopeKey,
              status: 'ready',
              error: '',
              messages: page.messages,
              hasOlder: page.hasMore,
              olderCursor: page.nextCursor,
              hasNewer: false,
              newerCursor: null,
              loadingOlder: false
            });
          }
        } catch {
          if (activeDmScopeKeyRef.current === scopeKey) {
            setActiveDmState({
              ...EMPTY_ACTIVE_DM_STATE,
              scopeKey,
              status: 'error',
              error: 'Não foi possível carregar o histórico local.'
            });
          }
        }
      }
      if (res.removedFiles > 0) {
        const mb = res.freedBytes >= 1024 * 1024
          ? `${(res.freedBytes / (1024 * 1024)).toFixed(1)} MB`
          : `${Math.max(1, Math.round(res.freedBytes / 1024))} KB`;
        showDmNotice(`${res.removedFiles} ${res.removedFiles === 1 ? 'mídia removida' : 'mídias removidas'} (${mb} liberados).`, scopeKey);
      } else {
        showDmNotice('Nenhuma mídia local para remover.', scopeKey);
      }
    } catch {
      showDmNotice('Não foi possível apagar as mídias locais.', scopeKey);
    } finally {
      setClearingMediaScopes(prev => {
        if (!prev.has(scopeKey)) return prev;
        const next = new Set(prev);
        next.delete(scopeKey);
        clearingMediaScopesRef.current = next;
        return next;
      });
    }
  }, [refreshLocalConversations, showDmNotice]);

  const handleLocalStorageChanged = useCallback(async () => {
    await refreshLocalConversations();
    const activeId = activeDmIdRef.current;
    const expectedScopeKey = activeDmScopeKeyRef.current;
    if (!activeId || !expectedScopeKey) return;
    const { token } = dmLoadGuardRef.current.begin(expectedScopeKey);
    try {
      const page = await getMessagesPage(activeId, { limit: DM_PAGE_SIZE });
      if (dmLoadGuardRef.current.isCurrent(token, activeDmScopeKeyRef.current)) {
        setActiveDmState({
          scopeKey: expectedScopeKey,
          status: 'ready',
          error: '',
          messages: page.messages,
          hasOlder: page.hasMore,
          olderCursor: page.nextCursor,
          hasNewer: false,
          newerCursor: null,
          loadingOlder: false
        });
      }
    } catch {
      if (dmLoadGuardRef.current.isCurrent(token, activeDmScopeKeyRef.current)) {
        setActiveDmState({
          ...EMPTY_ACTIVE_DM_STATE,
          scopeKey: expectedScopeKey,
          status: 'error',
          error: 'Não foi possível carregar o histórico local.'
        });
      }
    }
  }, [refreshLocalConversations]);

  const handleOpenLobby = useCallback(() => {
    if (sessionRef.current) {
      setActiveView('room');
      setMobileCallsOpen(false);
      return;
    }
    setActiveView('lobby');
    setMobileCallsOpen(true);
  }, []);

  const handleOpenConversations = useCallback(() => {
    if (activeView === 'dm') {
      // Both panes are visible on desktop. Focus the conversations without replacing the open DM.
      setSidebarSearchFocusTrigger(value => value + 1);
      return;
    }
    setActiveView('lobby');
    setMobileCallsOpen(false);
  }, [activeView]);

  const handleOpenAuth = useCallback(() => {
    setSettingsTab('profile');
    setSettingsOpen(true);
  }, []);

  const refreshFriends = useCallback(async (uid: string | null = authUserIdRef.current) => {
    if (!uid) return;
    const snap = await fetchFriendsSnapshot(uid, onlinePresenceIdsRef.current);
    if (authUserIdRef.current !== uid) return;
    for (const inv of snap.incomingInvites) {
      if (!seenRoomInviteIdsRef.current.has(inv.id)) {
        seenRoomInviteIdsRef.current.add(inv.id);
        if (freshInvite(inv.createdAt, inv.expiresAt)) void incomingAlert('invite', uid, inv.id, dmConversationId(inv.senderId));
      }
    }
    setFriendsSnapshot(snap);
  }, [incomingAlert]);

  useEffect(() => {
    let active = true;
    const syncSession = async (uid: string | null) => {
      if (!active) return;
      const prevUid = authUserIdRef.current;
      authUserIdRef.current = uid;
      setAuthUserId(uid);
      if (prevUid !== uid) {
        clearSystemAlerts();
        seenRoomInviteIdsRef.current.clear();
        dmLoadGuardRef.current.invalidate();
        activeDmIdRef.current = null;
        activeDmScopeKeyRef.current = null;
        setActiveDmId(null);
        setActiveDmState(EMPTY_ACTIVE_DM_STATE);
        setDmNotice(null);
        const emptySet = new Set<string>();
        clearingHistoryScopesRef.current = emptySet;
        clearingMediaScopesRef.current = emptySet;
        setClearingHistoryScopes(emptySet);
        setClearingMediaScopes(emptySet);
        if (activeViewRef.current === 'dm') {
          activeViewRef.current = 'lobby';
          setActiveView('lobby');
        }
      }
      if (!uid) {
        setCloudProfile(null);
        setFriendsSnapshot({ friends: [], incomingRequests: [], outgoingRequests: [], incomingInvites: [] });
        seenRoomInviteIdsRef.current.clear();
        sentAvatarPeersRef.current.clear();
        requestedAvatarPeersRef.current.clear();
        return;
      }
      const ensured = await ensureOwnProfile(
        uid,
        undefined,
        profileRef.current.name,
        profileRef.current.avatar,
        profileRef.current.status
      );
      if (!active) return;
      if (ensured) {
        setCloudProfile(ensured);
        const synced: RoomProfile = {
          ...profileRef.current,
          name: normalizeName(ensured.display_name),
          avatar: profileRef.current.avatar.startsWith('data:image/')
            ? profileRef.current.avatar
            : AVATARS.some(item => item.id === ensured.avatar)
              ? ensured.avatar
              : profileRef.current.avatar,
          status: normalizeStatus(ensured.status_text)
        };
        profileRef.current = synced;
        setProfile(synced);
        profileNameDraftRef.current = synced.name;
        setProfileNameDraft(synced.name);
        profileStatusDraftRef.current = synced.status;
        setProfileStatusDraft(synced.status);
      }
      await touchPresenceHeartbeat(uid).catch(() => undefined);
      if (active) await refreshFriends(uid);
    };

    void supabase.auth.getSession().then(({ data }) => syncSession(data.session?.user?.id ?? null));
    const { data: authSub } = supabase.auth.onAuthStateChange((_event, nextSession) => {
      void syncSession(nextSession?.user?.id ?? null);
    });
    return () => {
      active = false;
      authSub.subscription.unsubscribe();
    };
  }, [refreshFriends]);

  useEffect(() => {
    if (!authUserId) return undefined;
    const unsubscribe = subscribeFriendsRealtime(authUserId, {
      onDataChanged: () => { void refreshFriends(authUserId); },
      onPresenceChanged: onlineIds => {
        onlinePresenceIdsRef.current = onlineIds;
        setFriendsSnapshot(current => ({
          ...current,
          friends: current.friends
            .map(item => ({
              ...item,
              online: onlineIds.has(item.profile.id) || (Date.now() - Date.parse(item.profile.last_seen_at) <= 95_000)
            }))
            .sort((a, b) => Number(b.online) - Number(a.online) || a.profile.display_name.localeCompare(b.profile.display_name))
        }));
      }
    });
    const heartbeat = window.setInterval(() => {
      void touchPresenceHeartbeat(authUserId).catch(() => undefined);
      void refreshFriends(authUserId);
    }, 45_000);
    return () => {
      unsubscribe();
      window.clearInterval(heartbeat);
    };
  }, [authUserId, refreshFriends]);

  async function handleAccountSignIn(emailInput: string, passwordInput: string) {
    setAuthBusy(true);
    setAuthError('');
    setAuthNotice('');
    const result = await signInAccount(emailInput, passwordInput);
    setAuthBusy(false);
    if (result.error) setAuthError(result.error);
  }

  async function handleAccountSignUp(emailInput: string, passwordInput: string, usernameInput: string) {
    setAuthBusy(true);
    setAuthError('');
    setAuthNotice('');
    const result = await signUpAccount({
      email: emailInput,
      password: passwordInput,
      username: usernameInput,
      displayName: profileRef.current.name !== 'Você' ? profileRef.current.name : usernameInput,
      avatar: AVATARS.some(item => item.id === profileRef.current.avatar) ? profileRef.current.avatar : 'orbit',
      statusText: profileRef.current.status
    });
    setAuthBusy(false);
    if (result.error) {
      setAuthError(result.error);
    } else if (result.needsEmailConfirmation) {
      setAuthNotice('Conta criada! Verifique seu e-mail para confirmar e depois faça login.');
    }
  }

  async function handleAccountSignOut() {
    pendingFriendInvitesRef.current = null;
    pendingInviteJoinRef.current = null;
    answeredIncomingInvitesRef.current.clear();
    await signOutAccount();
    setInvitedFriendIds(new Set());
  }

  async function handleSendFriendRequest(rawUsername: string) {
    if (!authUserIdRef.current) return { ok: false, message: 'Entre na sua conta primeiro.' };
    const result = await sendFriendRequestByUsername(authUserIdRef.current, rawUsername);
    if (result.ok) await refreshFriends(authUserIdRef.current);
    return result;
  }

  async function handleAcceptFriendRequest(friendshipId: string) {
    await acceptFriendRequest(friendshipId);
    await refreshFriends(authUserIdRef.current);
  }

  async function handleRemoveFriendship(friendshipId: string) {
    await removeFriendship(friendshipId);
    await refreshFriends(authUserIdRef.current);
  }

  async function handleInviteFriend(friendId: string) {
    const ownerId = authUserIdRef.current;
    if (!ownerId) { handleOpenAuth(); return; }
    if (!friendId.trim() || friendId === ownerId) {
      showDmNotice('Contato indisponível para chamada.');
      return;
    }
    const active = sessionRef.current;
    const generation = roomGenerationRef.current;
    if (!active) {
      await createRoom({ ownerId, recipientId: friendId });
      return;
    }
    // Also return to the call for repeated clicks and pending invitations.
    setActiveView('room');
    setMobileCallsOpen(false);
    if (invitedFriendIds.has(friendId)) return;
    if (hasJoinedRoomRef.current && active.invite.token && signalingConnected &&
      socketRef.current?.readyState === WebSocket.OPEN && !endingCallRef.current) {
      await sendConfirmedFriendRoomInvite(ownerId, friendId, generation, active.invite, active.joinCode || '');
      return;
    }
    if (mode === 'connecting' && active.ownerKey && !hasJoinedRoomRef.current && !endingCallRef.current) {
      const pending = pendingFriendInvitesRef.current;
      if (pending?.generation === generation && pending.ownerId === ownerId) {
        pending.recipients.add(friendId);
      } else {
        pendingFriendInvitesRef.current = { ownerId, generation, recipients: new Set([friendId]) };
      }
      return;
    }
    setError('O convite ainda não foi enviado. Aguarde a conexão da chamada atual e tente novamente.');
  }

  async function handleAcceptIncomingInvite(invite: IncomingRoomInvite) {
    const ownerId = authUserIdRef.current;
    if (!ownerId || answeredIncomingInvitesRef.current.has(invite.id) || answeringInviteIdsRef.current.has(invite.id)) return;
    const next: Session = { invite: { roomId: invite.roomId, token: invite.roomToken }, joinCode: invite.joinCode };
    const generation = beginRoomAttempt(next);
    if (generation === null) return;
    pendingInviteJoinRef.current = { id: invite.id, ownerId, generation, roomId: invite.roomId };
    void unlockInterfaceSounds();
    history.replaceState(null, '', location.pathname + '#' + new URLSearchParams({ room: invite.roomId, key: invite.roomToken }));
    setSettingsOpen(false);
    void acquireMicrophone();
  }

  async function handleDeclineIncomingInvite(invite: IncomingRoomInvite) {
    const ownerId = authUserIdRef.current;
    if (!ownerId || answeredIncomingInvitesRef.current.has(invite.id) || answeringInviteIdsRef.current.has(invite.id)) return;
    answeringInviteIdsRef.current.add(invite.id);
    try {
      const ok = await respondToRoomInvite(invite.id, 'declined');
      if (authUserIdRef.current !== ownerId) return;
      if (!ok) {
        setError('Não foi possível recusar o convite. Tente novamente.');
        return;
      }
      answeredIncomingInvitesRef.current.add(invite.id);
      setFriendsSnapshot(prev => ({ ...prev, incomingInvites: prev.incomingInvites.filter(item => item.id !== invite.id) }));
    } catch {
      if (authUserIdRef.current === ownerId) setError('Não foi possível recusar o convite. Tente novamente.');
    } finally {
      answeringInviteIdsRef.current.delete(invite.id);
    }
  }

  function handleCopyOwnUsername(handle: string) {
    void navigator.clipboard?.writeText(`@${handle}`).catch(() => undefined);
    setCopiedUsername(true);
    window.setTimeout(() => setCopiedUsername(false), 1_800);
  }

  function broadcastOwnAvatarToFriends(avatar: string) {
    const uid = authUserIdRef.current;
    if (!uid) return;
    const payloadAvatar = avatar.startsWith('data:image/')
      ? avatar
      : AVATARS.some(item => item.id === avatar)
        ? avatar
        : 'orbit';
    sentAvatarPeersRef.current.clear();
    const avatarKey = `${payloadAvatar.length}:${payloadAvatar.slice(-16)}`;
    const now = Date.now();
    for (const friend of friendsSnapshotRef.current.friends) {
      const peerId = friend.profile.id;
      if (!peerId || peerId === uid) continue;
      if (payloadAvatar.startsWith('data:image/') && friend.online) {
        sentAvatarPeersRef.current.add(`${peerId}:${avatarKey}`);
      }
      const avatarPayload: EphemeralDmAvatarPayload = {
        senderId: uid,
        recipientId: peerId,
        avatar: payloadAvatar,
        updatedAt: now
      };
      void sendDirectAvatarBroadcast(avatarPayload).catch(() => undefined);
      void enqueueE2eeForRecipient(peerId, `avatar:${uid}:${now}`, {
        kind: 'dm-avatar',
        payload: avatarPayload
      });
    }
  }

  function updateProfile(next: Partial<RoomProfile>) {
    profileEditRevisionRef.current += 1;
    const prevAvatar = profileRef.current.avatar;
    const updated = { ...profileRef.current, ...next, name: normalizeName(next.name ?? profileRef.current.name), avatar: normalizeAvatar(next.avatar ?? profileRef.current.avatar), status: normalizeStatus(next.status ?? profileRef.current.status), device: isMobileDevice() ? 'mobile' : 'desktop' } as RoomProfile;
    profileRef.current = updated;
    setProfile(updated);
    const id = selfIdRef.current;
    if (id && participantsRef.current[id]) updateParticipant({ ...participantsRef.current[id], ...updated });
    updateSelfMediaState();
    if (authUserIdRef.current) {
      const safeAvatar = AVATARS.some(item => item.id === updated.avatar) ? updated.avatar : undefined;
      void syncCloudProfile(authUserIdRef.current, {
        display_name: updated.name,
        status_text: updated.status,
        ...(safeAvatar ? { avatar: safeAvatar } : {})
      }).then(({ profile: saved }) => {
        if (saved) setCloudProfile(saved);
      });
      if (next.avatar !== undefined && updated.avatar !== prevAvatar) {
        broadcastOwnAvatarToFriends(updated.avatar);
      }
    }
  }

  function commitProfileName() {
    const name = normalizeName(profileNameDraftRef.current || profileRef.current.name);
    profileNameDraftRef.current = name;
    setProfileNameDraft(name);
    if (name !== profileRef.current.name) updateProfile({ name });
  }

  function commitProfileStatus() {
    const status = normalizeStatus(profileStatusDraftRef.current || profileRef.current.status);
    profileStatusDraftRef.current = status;
    setProfileStatusDraft(status);
    if (status !== profileRef.current.status) updateProfile({ status });
  }

  async function uploadAvatar(event: React.ChangeEvent<HTMLInputElement>) {
    const file = event.currentTarget.files?.[0];
    event.currentTarget.value = '';
    if (!file) return;
    setAvatarUploading(true);
    setProfileSaveState('saving');
    try {
      const avatar = await prepareAvatar(file);
      updateProfile({ avatar });
      await saveStoredProfile({ name: profileRef.current.name, avatar, status: profileRef.current.status });
      setProfileSaveState('saved');
    } catch (avatarError) {
      setProfileSaveState('error');
      setError(avatarError instanceof Error ? avatarError.message : 'Não foi possível salvar a foto agora.');
    } finally {
      setAvatarUploading(false);
    }
  }

  function removeCustomAvatar() {
    updateProfile({ avatar: 'orbit' });
  }

  function beginRoomAttempt(next: Session): number | null {
    if (!canStartRoom(Boolean(sessionRef.current), endingCallRef.current)) {
      setError('Saia da chamada atual antes de entrar em outra sala.');
      return null;
    }
    const generation = ++roomGenerationRef.current;
    setRoomGeneration(generation);
    pendingFriendInvitesRef.current = null;
    pendingInviteJoinRef.current = null;
    setInvitedFriendIds(new Set());
    hasJoinedRoomRef.current = false;
    setSignalingConnected(false);
    mediaRequestEpochRef.current += 1;
    sessionRef.current = next;
    setError('');
    setSession(next);
    setMode('connecting');
    setActiveView('room');
    setMobileCallsOpen(false);
    setDrawerTab(usesWideDesktop() ? 'chat' : null);
    return generation;
  }

  async function createRoom(initialInvite?: { ownerId: string; recipientId: string }) {
    const invite = createPrivateRoom();
    const next: Session = { invite, ownerKey: randomSecret(), maxParticipants };
    const generation = beginRoomAttempt(next);
    if (generation === null) return;
    if (initialInvite && authUserIdRef.current === initialInvite.ownerId) {
      pendingFriendInvitesRef.current = { ownerId: initialInvite.ownerId, generation, recipients: new Set([initialInvite.recipientId]) };
    }
    void unlockInterfaceSounds();
    writeStorage('localStorage', OWNER_ROOM_KEY, JSON.stringify(next));
    history.replaceState(null, '', location.pathname);
    void acquireMicrophone();
  }

  function resumeSavedRoom(saved: Session | null) {
    if (!saved || beginRoomAttempt(saved) === null) return;
    void unlockInterfaceSounds();
  }

  async function joinRoom(event: FormEvent) {
    event.preventDefault();
    const entry = parseRoomEntry(joinValue);
    if (!entry) {
      setError(INVALID_ROOM_ENTRY_ERROR);
      setJoinErrorRevision(revision => revision + 1);
      return;
    }
    const next: Session = entry.kind === 'invite'
      ? { invite: entry.invite }
      : { invite: { roomId: entry.code, token: '' }, joinCode: entry.code, joinByCode: true };
    if (beginRoomAttempt(next) === null) return;
    void unlockInterfaceSounds();
    const href = entry.kind === 'invite'
      ? location.pathname + '#' + new URLSearchParams({ room: entry.invite.roomId, key: entry.invite.token })
      : location.pathname;
    history.replaceState(null, '', href);
    setSettingsOpen(false);
    void acquireMicrophone();
  }

  function exitRoom(closeRequested: boolean) {
    roomGenerationRef.current += 1;
    pendingFriendInvitesRef.current = null;
    pendingInviteJoinRef.current = null;
    setInvitedFriendIds(new Set());
    mediaRequestEpochRef.current += 1;
    microphoneRecoveryRequestedRef.current = false;
    if (microphoneRecoveryTimerRef.current !== null) {
      window.clearTimeout(microphoneRecoveryTimerRef.current);
      microphoneRecoveryTimerRef.current = null;
    }
    microphoneRequestIdRef.current += 1;
    screenShareRequestIdRef.current += 1;
    microphonePendingRef.current = false;
    setMicrophonePending(false);
    screenSharePendingRef.current = false;
    setScreenSharePending(false);
    endingCallRef.current = true;
    if (callSoundConnectedRef.current) playSound('callDisconnected');
    callSoundConnectedRef.current = false;
    const connectedCount = Object.values(participantsRef.current).filter(participant => participant.connected).length;
    const closeForEveryone = closeRequested || (Boolean(sessionRef.current?.ownerKey) && connectedCount <= 1);
    const activeRoomId = sessionRef.current?.invite.roomId;
    const activeJoinCode = sessionRef.current?.joinCode;
    send(socketRef.current, { type: closeForEveryone ? 'close-group-room' : 'leave-group-room' });
    if (closeForEveryone) removeStorage('localStorage', OWNER_ROOM_KEY);
    if (closeForEveryone && activeRoomId) removeStorage('sessionStorage', `${CHAT_OWN_IDS_PREFIX}${activeRoomId}`);
    if (activeRoomId) removeStorage('sessionStorage', `${PEER_KEY_PREFIX}${activeRoomId}`);
    if (activeJoinCode) removeStorage('sessionStorage', `${PEER_KEY_PREFIX}${activeJoinCode}`);
    socketRef.current?.close(1000, closeForEveryone ? 'Room closed' : 'Participant left');
    for (const peerId of [...peersRef.current.keys()]) destroyPeer(peerId);
    stopScreenShare();
    disposeMicrophonePipeline();
    setMicrophoneEnabled(false);
    verifiedVoiceSettingsRef.current = {};
    setVerifiedVoiceSettings({});
    setVoiceSettingFeedback('');
    participantsRef.current = {};
    setParticipants({});
    screenVolumesRef.current = {};
    setScreenVolumes({});
    participantVolumesRef.current = {};
    setParticipantVolumes({});
    setSelfId('');
    selfIdRef.current = '';
    hasJoinedRoomRef.current = false;
    setSignalingConnected(false);
    setLeaderId('');
    pendingChatMessagesRef.current.clear();
    seenMessageIdsRef.current.clear();
    ownChatMessageIdsRef.current.clear();
    chatMessagesRef.current = [];
    setChatMessages([]);
    chatComposerRef.current?.clear();
    setUnreadMessages(0);
    setNewMessagesBelow(0);
    chatStickToBottomRef.current = true;
    sessionRef.current = null;
    setSession(null);
    setMode('landing');
    setSettingsOpen(false);
    setDrawerTab(null);
    if (activeViewRef.current === 'room') {
      setActiveView('lobby');
    }
    setLeaveMenuOpen(false);
    setQrOpen(false);
    history.replaceState(null, '', location.pathname);
    window.setTimeout(() => { endingCallRef.current = false; }, 400);
  }

  function leaveRoom() {
    exitRoom(false);
  }

  function closeRoom() {
    exitRoom(true);
  }

  function retryConnection() {
    if (!sessionRef.current || endingCallRef.current) return;
    setError('');
    if (!hasJoinedRoomRef.current) setMode('connecting');
    reconnectNowRef.current?.(true);
  }

  const changeInputDevice = useCallback((deviceId: string) => {
    const next = { ...audioSettingsRef.current, inputDeviceId: deviceId };
    audioSettingsRef.current = next;
    setAudioSettings(next);
    if (localMicrophoneTrackRef.current?.readyState === 'live') void acquireMicrophoneRef.current(true);
  }, []);

  const changeOutputDevice = useCallback((deviceId: string) => {
    const next = { ...audioSettingsRef.current, outputDeviceId: deviceId };
    audioSettingsRef.current = next;
    setAudioSettings(next);
    void setInterfaceSoundOutputDevice(deviceId);
    for (const peer of peersRef.current.values()) {
      for (const audioElement of [peer.callAudio, peer.screenAudio]) {
        if (!audioElement) continue;
        const sinkable = audioElement as HTMLAudioElement & { setSinkId?: (id: string) => Promise<void> };
        if (sinkable.setSinkId) void sinkable.setSinkId(deviceId).catch(() => undefined);
      }
    }
  }, []);

  function changeInputVolume(value: number) {
    const next = { ...audioSettingsRef.current, inputVolume: value };
    audioSettingsRef.current = next;
    setAudioSettings(next);
    if (microphoneGainRef.current && audioContextRef.current) microphoneGainRef.current.gain.setTargetAtTime(value / 100, audioContextRef.current.currentTime, .015);
  }

  function changeOutputVolume(value: number) {
    const next = { ...audioSettingsRef.current, outputVolume: value };
    audioSettingsRef.current = next;
    setAudioSettings(next);
    for (const peer of peersRef.current.values()) {
      if (peer.callAudio) peer.callAudio.volume = (value / 100) * ((participantVolumesRef.current[peer.id] ?? 100) / 100);
      if (peer.screenAudio) peer.screenAudio.volume = (value / 100) * ((screenVolumesRef.current[peer.id] ?? 100) / 100);
    }
  }

  function changeParticipantVolume(peerId: string, value: number) {
    const next = { ...participantVolumesRef.current, [peerId]: value };
    participantVolumesRef.current = next;
    setParticipantVolumes(next);
    const callAudio = peersRef.current.get(peerId)?.callAudio;
    if (callAudio) callAudio.volume = (audioSettingsRef.current.outputVolume / 100) * (value / 100);
  }

  function changeScreenVolume(peerId: string, value: number) {
    const next = { ...screenVolumesRef.current, [peerId]: value };
    screenVolumesRef.current = next;
    setScreenVolumes(next);
    const screenAudio = peersRef.current.get(peerId)?.screenAudio;
    if (screenAudio) screenAudio.volume = (audioSettingsRef.current.outputVolume / 100) * (value / 100);
  }

  function changeAdaptiveBitrate(enabled: boolean) {
    adaptiveBitrateRef.current = enabled;
    setAdaptiveBitrate(enabled);
    for (const peer of peersRef.current.values()) {
      peer.networkLevel = 0;
      peer.poorNetworkSamples = 0;
      peer.healthyNetworkSamples = 0;
      peer.lastNetworkSnapshot = null;
    }
    setAdaptiveNetworkLevel(0);
    const nextResolution = automaticQualityRef.current ? 720 : resolutionRef.current;
    const nextFps = automaticQualityRef.current ? 30 : fpsRef.current;
    void applyScreenEncoding(nextResolution, nextFps, enabled, bitrateMbpsRef.current);
  }

  function changeBitrate(value: number) {
    bitrateMbpsRef.current = value;
    setBitrateMbps(value);
    if (adaptiveBitrateRef.current) return;
    const nextResolution = automaticQualityRef.current ? 720 : resolutionRef.current;
    const nextFps = automaticQualityRef.current ? 30 : fpsRef.current;
    void applyScreenEncoding(nextResolution, nextFps, false, value);
  }

  async function changeVoiceSetting(key: VoiceSettingKey) {
    const details = VOICE_SETTING_DETAILS[key];
    if (!voiceSettingSupport[key]) {
      setVoiceSettingFeedback(`${details.label} está fixado pelo dispositivo ou pelo navegador.`);
      return;
    }

    const previous = audioSettingsRef.current;
    const next = { ...previous, [key]: !previous[key] };
    audioSettingsRef.current = next;
    setAudioSettings(next);
    const sourceTrack = microphoneSourceStreamRef.current?.getAudioTracks()[0];
    if (!sourceTrack || sourceTrack.readyState !== 'live') {
      setVoiceSettingFeedback(`${details.label} será ${next[key] ? 'ativado' : 'desativado'} ao ligar o microfone.`);
      return;
    }

    setVoiceSettingPending(key);
    try {
      let appliedWithoutRestart = false;
      try {
        await sourceTrack.applyConstraints(voiceProcessingConstraints(next, voiceSettingSupport, key));
        const verified = readVoiceTrackSettings(sourceTrack);
        if (verified[key] === next[key]) {
          const effective = { ...next };
          for (const settingKey of VOICE_SETTING_KEYS) {
            if (typeof verified[settingKey] === 'boolean') effective[settingKey] = verified[settingKey];
          }
          verifiedVoiceSettingsRef.current = verified;
          setVerifiedVoiceSettings(verified);
          audioSettingsRef.current = effective;
          setAudioSettings(effective);
          appliedWithoutRestart = true;
        }
      } catch {
        // Alguns drivers só aplicam processamento ao abrir uma nova captura.
      }

      if (appliedWithoutRestart) {
        setVoiceSettingFeedback(`${details.label} ${next[key] ? 'ativado' : 'desativado'} e confirmado no áudio enviado.`);
        return;
      }

      const reopened = await acquireMicrophone(true, key);
      const reopenedVerification = verifiedVoiceSettingsRef.current[key];
      if (reopened && reopenedVerification === next[key]) {
        setVoiceSettingFeedback(`${details.label} ${next[key] ? 'ativado' : 'desativado'} e confirmado após reiniciar a captura.`);
        return;
      }
      if (reopened && typeof reopenedVerification !== 'boolean') {
        setVoiceSettingFeedback(`O navegador aceitou ${details.label.toLowerCase()}, mas este driver não expõe a confirmação.`);
        return;
      }

      const activeSource = microphoneSourceStreamRef.current?.getAudioTracks()[0] ?? sourceTrack;
      const verified = readVoiceTrackSettings(activeSource);
      verifiedVoiceSettingsRef.current = verified;
      setVerifiedVoiceSettings(verified);
      const restored = { ...next };
      for (const settingKey of VOICE_SETTING_KEYS) {
        restored[settingKey] = typeof verified[settingKey] === 'boolean' ? verified[settingKey] : previous[settingKey];
      }
      audioSettingsRef.current = restored;
      setAudioSettings(restored);
      setVoiceSettingSupport(current => ({ ...current, [key]: false }));
      setVoiceSettingFeedback(`${details.label} é fixado pelo driver ou navegador neste dispositivo.`);
    } finally {
      setVoiceSettingPending(current => current === key ? null : current);
    }
  }

  function togglePlayback() {
    const next = !playbackEnabledRef.current;
    playbackEnabledRef.current = next;
    setPlaybackEnabled(next);
    if (audioContextRef.current?.state === 'suspended') void audioContextRef.current.resume();
    for (const peer of peersRef.current.values()) {
      for (const audioElement of [peer.callAudio, peer.screenAudio]) {
        if (!audioElement) continue;
        audioElement.muted = !next;
        if (next) void audioElement.play().catch(markPlaybackBlocked);
      }
    }
    playSound(next ? 'outputEnabled' : 'outputMuted');
  }

  function toggleInterfaceSounds() {
    const next = !interfaceSoundsEnabledRef.current;
    if (!next) void playCallSound('outputMuted', audioSettingsRef.current.outputVolume / 100);
    interfaceSoundsEnabledRef.current = next;
    setInterfaceSoundsEnabled(next);
    setInterfaceSoundFeedback(next ? 'Sons ativados neste dispositivo.' : 'Sons desativados neste dispositivo.');
    if (next) {
      playSound('outputEnabled');
    }
  }

  async function testInterfaceSound() {
    if (!interfaceSoundsEnabledRef.current) {
      setInterfaceSoundFeedback('Ative os sons da interface para ouvir a prévia.');
      return;
    }
    const played = await playCallSound('messageReceived', audioSettingsRef.current.outputVolume / 100);
    setInterfaceSoundFeedback(played
      ? audioSettingsRef.current.outputVolume > 0
        ? 'Som de teste reproduzido na saída selecionada.'
        : 'O som foi reproduzido, mas o volume de saída está em 0%.'
      : 'Não foi possível iniciar a saída de áudio. Confira o volume do sistema e tente novamente.');
  }

  const releaseWakeLock = useCallback(async () => {
    const lock = wakeLockRef.current;
    wakeLockRef.current = null;
    setWakeLockActive(false);
    if (lock && !lock.released) await lock.release().catch(() => undefined);
  }, []);

  const requestWakeLock = useCallback(async () => {
    const wakeLock = (navigator as Navigator & { wakeLock?: { request: (type: 'screen') => Promise<ScreenWakeLock> } }).wakeLock;
    if (!wakeLock || document.visibilityState !== 'visible') return false;
    if (wakeLockRef.current && !wakeLockRef.current.released) {
      setWakeLockActive(true);
      return true;
    }
    try {
      const lock = await wakeLock.request('screen');
      wakeLockRef.current = lock;
      setWakeLockActive(true);
      lock.addEventListener('release', () => {
        if (wakeLockRef.current === lock) wakeLockRef.current = null;
        setWakeLockActive(false);
      }, { once: true });
      return true;
    } catch {
      setWakeLockActive(false);
      return false;
    }
  }, []);

  useEffect(() => {
    writeStorage('localStorage', 'screenlink-keep-awake-v1', String(keepAwake));
    if (!keepAwake || mode !== 'connected') {
      void releaseWakeLock();
      return;
    }
    void requestWakeLock();
    const resume = () => { if (document.visibilityState === 'visible') void requestWakeLock(); };
    document.addEventListener('visibilitychange', resume);
    return () => document.removeEventListener('visibilitychange', resume);
  }, [keepAwake, mode, releaseWakeLock, requestWakeLock]);

  useEffect(() => () => { void releaseWakeLock(); }, [releaseWakeLock]);

  const clearFullscreenHideTimer = useCallback(() => {
    if (fullscreenHideTimerRef.current !== null) {
      window.clearTimeout(fullscreenHideTimerRef.current);
      fullscreenHideTimerRef.current = null;
    }
  }, []);

  const exitFullscreen = useCallback(async () => {
    clearFullscreenHideTimer();
    setPseudoFullscreen(false);
    setFullscreenControlsVisible(true);
    try {
      await exitNativeFullscreen();
    } catch {
      // Ignora falhas se o navegador já tiver encerrado a tela cheia externamente.
    }
    setIsFullscreen(Boolean(getNativeFullscreenElement()));
  }, [clearFullscreenHideTimer]);

  const scheduleFullscreenHide = useCallback(() => {
    clearFullscreenHideTimer();
    fullscreenHideTimerRef.current = window.setTimeout(() => {
      fullscreenHideTimerRef.current = null;
      setFullscreenControlsVisible(false);
    }, 3_000);
  }, [clearFullscreenHideTimer]);

  const revealFullscreenControls = useCallback(() => {
    if (!effectiveFullscreen) return;
    setFullscreenControlsVisible(true);
    if (audioMenuOpen || screenMenuOpen || moreMenuOpen || leaveMenuOpen) {
      clearFullscreenHideTimer();
      return;
    }
    scheduleFullscreenHide();
  }, [audioMenuOpen, clearFullscreenHideTimer, effectiveFullscreen, leaveMenuOpen, moreMenuOpen, scheduleFullscreenHide, screenMenuOpen]);

  useEffect(() => {
    const syncFullscreen = () => {
      const active = Boolean(getNativeFullscreenElement());
      setIsFullscreen(active);
      setPseudoFullscreen(false);
      setFullscreenControlsVisible(true);
      if (!active) {
        clearFullscreenHideTimer();
        setAudioMenuOpen(false);
        setScreenMenuOpen(false);
        setMoreMenuOpen(false);
        setLeaveMenuOpen(false);
      }
    };
    const handleFullscreenError = () => {
      setIsFullscreen(Boolean(getNativeFullscreenElement()));
    };
    document.addEventListener('fullscreenchange', syncFullscreen);
    document.addEventListener('webkitfullscreenchange', syncFullscreen);
    document.addEventListener('fullscreenerror', handleFullscreenError);
    document.addEventListener('webkitfullscreenerror', handleFullscreenError);
    return () => {
      document.removeEventListener('fullscreenchange', syncFullscreen);
      document.removeEventListener('webkitfullscreenchange', syncFullscreen);
      document.removeEventListener('fullscreenerror', handleFullscreenError);
      document.removeEventListener('webkitfullscreenerror', handleFullscreenError);
    };
  }, [clearFullscreenHideTimer]);

  useEffect(() => {
    if (effectiveFullscreen && (!session || mode === 'error')) {
      void exitFullscreen();
    }
  }, [effectiveFullscreen, exitFullscreen, mode, session]);

  useEffect(() => {
    if (!effectiveFullscreen) {
      clearFullscreenHideTimer();
      setFullscreenControlsVisible(true);
      return;
    }
    if (audioMenuOpen || screenMenuOpen || moreMenuOpen || leaveMenuOpen) {
      clearFullscreenHideTimer();
      setFullscreenControlsVisible(true);
      return;
    }
    if (fullscreenControlsVisible) {
      scheduleFullscreenHide();
    }
    return () => clearFullscreenHideTimer();
  }, [
    audioMenuOpen,
    clearFullscreenHideTimer,
    effectiveFullscreen,
    fullscreenControlsVisible,
    leaveMenuOpen,
    moreMenuOpen,
    scheduleFullscreenHide,
    screenMenuOpen
  ]);

  async function toggleFullscreen() {
    if (effectiveFullscreen) {
      setMoreMenuOpen(false);
      await exitFullscreen();
      return;
    }
    if (phone && moreMenuOpen) skipOverlayHistoryBackRef.current = true;
    setMoreMenuOpen(false);
    if (phone) setDrawerTab(null);
    const enteredNative = await requestElementFullscreen(stageRef.current);
    if (enteredNative) {
      setIsFullscreen(Boolean(getNativeFullscreenElement()));
      setPseudoFullscreen(false);
      setFullscreenControlsVisible(true);
      return;
    }
    skipOverlayHistoryBackRef.current = false;
    setPseudoFullscreen(true);
    setFullscreenControlsVisible(true);
  }

  function handleStagePointerDown(event: ReactPointerEvent<HTMLElement>) {
    if (!effectiveFullscreen) return;
    if (event.pointerType === 'touch' || event.pointerType === 'pen') {
      fullscreenTouchStartRef.current = { x: event.clientX, y: event.clientY };
      fullscreenTouchDraggedRef.current = false;
    }
    const target = event.target;
    if (target instanceof Element && target.closest('.host-call-dock, .fullscreen-exit-button')) {
      revealFullscreenControls();
    }
  }

  function handleStagePointerMove(event: ReactPointerEvent<HTMLElement>) {
    if (!effectiveFullscreen) return;
    if (event.pointerType === 'touch' || event.pointerType === 'pen') {
      const start = fullscreenTouchStartRef.current;
      if (!start) return;
      if (Math.hypot(event.clientX - start.x, event.clientY - start.y) >= 12) {
        fullscreenTouchDraggedRef.current = true;
        revealFullscreenControls();
      }
      return;
    }
    if (event.pointerType === 'mouse') {
      const last = fullscreenLastPointerRef.current;
      const movedEnough = !last || Math.hypot(event.clientX - last.x, event.clientY - last.y) >= 6;
      if (!movedEnough) return;
      fullscreenLastPointerRef.current = { x: event.clientX, y: event.clientY };
      if (performance.now() >= fullscreenSuppressMoveUntilRef.current) {
        revealFullscreenControls();
      }
    }
  }

  function handleStageClick(event: ReactMouseEvent<HTMLElement>) {
    if (!effectiveFullscreen) return;
    const target = event.target;
    if (!(target instanceof Element)) return;
    if (target.closest('.host-call-dock, .fullscreen-exit-button, .mobile-sheet-layer, .screen-tile-focus')) return;
    if (audioMenuOpen || screenMenuOpen || moreMenuOpen || leaveMenuOpen) return;
    if (fullscreenTouchDraggedRef.current) {
      fullscreenTouchDraggedRef.current = false;
      return;
    }
    if (fullscreenControlsVisible) {
      clearFullscreenHideTimer();
      fullscreenSuppressMoveUntilRef.current = performance.now() + 350;
      fullscreenLastPointerRef.current = { x: event.clientX, y: event.clientY };
      setFullscreenControlsVisible(false);
    } else {
      revealFullscreenControls();
    }
  }

  async function togglePictureInPicture() {
    const pictureDocument = document as Document & { pictureInPictureEnabled?: boolean; pictureInPictureElement?: Element | null; exitPictureInPicture?: () => Promise<void> };
    const video = stageRef.current?.querySelector('video') as (HTMLVideoElement & { requestPictureInPicture?: () => Promise<unknown> }) | null;
    try {
      if (pictureDocument.pictureInPictureElement && pictureDocument.exitPictureInPicture) await pictureDocument.exitPictureInPicture();
      else if (pictureDocument.pictureInPictureEnabled && video?.requestPictureInPicture) await video.requestPictureInPicture();
      else setError('O miniplayer só fica disponível quando uma tela está sendo exibida em um navegador compatível.');
    } catch {
      setError('Não foi possível abrir o miniplayer agora.');
    }
    if (phone && moreMenuOpen) dismissMobileOverlayRef.current();
    else setMoreMenuOpen(false);
  }

  function toggleKeepAwake() {
    const next = !keepAwake;
    setKeepAwake(next);
    if (next) void requestWakeLock();
    else void releaseWakeLock();
  }

  const sendChatText = useCallback((rawText: string) => {
    const text = normalizeChatText(rawText);
    if (!text || !selfIdRef.current || mode === 'error') return false;
    const recipients = Object.values(participantsRef.current)
      .filter(participant => participant.connected && participant.id !== selfIdRef.current)
      .map(participant => participant.id);
    const message: ChatMessage = {
      id: `${selfIdRef.current}-${Date.now()}-${randomSecret(4)}`,
      senderId: selfIdRef.current,
      senderName: profileRef.current.name,
      text,
      sentAt: Date.now(),
      delivery: recipients.length ? 'pending' : 'sent'
    };
    chatStickToBottomRef.current = true;
    rememberOwnChatMessage(message.id);
    appendMessage(message);
    if (recipients.length) {
      const now = Date.now();
      pendingChatMessagesRef.current.set(message.id, {
        message,
        awaiting: new Set(recipients),
        attempts: 0,
        firstAttemptAt: now,
        lastAttemptAt: 0,
        fallbackAccepted: false
      });
      transmitPendingChat(message.id, true);
    }
    if (phone && emojiOpen) dismissMobileOverlayRef.current();
    else setEmojiOpen(false);
    return true;
  }, [appendMessage, emojiOpen, mode, phone, rememberOwnChatMessage, transmitPendingChat]);

  const retryChatMessage = useCallback((messageId: string) => {
    const message = chatMessagesRef.current.find(item => item.id === messageId && isOwnChatMessage(item));
    if (!message || mode === 'error') return;
    const recipients = Object.values(participantsRef.current)
      .filter(participant => participant.connected && participant.id !== selfIdRef.current)
      .map(participant => participant.id);
    if (!recipients.length) {
      updateChatDelivery(messageId, 'sent');
      return;
    }
    const now = Date.now();
    pendingChatMessagesRef.current.set(messageId, {
      message: { ...message, delivery: 'pending' },
      awaiting: new Set(recipients),
      attempts: 0,
      firstAttemptAt: now,
      lastAttemptAt: 0,
      fallbackAccepted: false
    });
    updateChatDelivery(messageId, 'pending');
    transmitPendingChat(messageId, true);
  }, [isOwnChatMessage, mode, transmitPendingChat, updateChatDelivery]);

  const insertEmoji = useCallback((emoji: string) => {
    chatComposerRef.current?.insertEmoji(emoji, !phone);
    if (!phone) setEmojiOpen(false);
  }, [phone]);

  const toggleEmojiPicker = useCallback(() => {
    if (emojiOpen) {
      if (phone) {
        dismissMobileOverlayRef.current();
        window.setTimeout(
          () => chatComposerRef.current?.focus(),
          motionMilliseconds('--panel-close-dur', 350) + 30
        );
      } else setEmojiOpen(false);
      return;
    }
    if (phone) chatComposerRef.current?.blur();
    setEmojiOpen(true);
  }, [emojiOpen, phone]);

  const openSettings = useCallback((tab: SettingsTab = 'profile') => {
    setAudioMenuOpen(false);
    setScreenMenuOpen(false);
    setMoreMenuOpen(false);
    setLeaveMenuOpen(false);
    setChatSettingsOpen(false);
    setEmojiOpen(false);
    setSettingsTab(tab);
    setSettingsOpen(true);
  }, []);

  const closeSettings = useCallback(() => {
    commitProfileName();
    commitProfileStatus();
    setSettingsOpen(false);
  }, []);

  const toggleDrawer = useCallback((tab: DrawerTab) => {
    if (effectiveFullscreen) void exitFullscreen();
    setAudioMenuOpen(false);
    setScreenMenuOpen(false);
    setMoreMenuOpen(false);
    setLeaveMenuOpen(false);
    setEmojiOpen(false);
    setChatSettingsOpen(false);
    setDrawerTab(current => {
      const next = current === tab ? null : tab;
      if (next === 'chat') chatStickToBottomRef.current = true;
      return next;
    });
  }, [effectiveFullscreen, exitFullscreen]);

  function toggleChatSidebar() {
    toggleDrawer('chat');
  }

  const finishOnboarding = useCallback(() => {
    writeStorage('localStorage', ONBOARDING_KEY, 'complete');
    setOnboardingOpen(false);
  }, []);

  function reopenOnboarding() {
    setSettingsOpen(false);
    setOnboardingStep(0);
    setOnboardingOpen(true);
  }

  async function checkForDesktopUpdate() {
    const bridge = window.screenLinkDesktop;
    if (!bridge?.checkForUpdates) return;
    try {
      setDismissedUpdateVersion('');
      setDesktopUpdate(await bridge.checkForUpdates());
    } catch {
      // O processo principal também envia um estado legível quando a consulta falha.
    }
  }

  async function downloadDesktopUpdate() {
    if (!desktopUpdate || desktopUpdate.status !== 'available') return;
    if (!desktopUpdate.canAutoUpdate) {
      // Open only the fixed official release page for the exact confirmed portable update.
      if (/^\d+\.\d+\.\d+$/.test(desktopUpdate.version)) {
        window.open('https://github.com/mqteuss/screenlink/releases/tag/v' + desktopUpdate.version, '_blank', 'noopener,noreferrer');
      }
      return;
    }
    const bridge = window.screenLinkDesktop;
    if (!bridge?.downloadUpdate) return;
    try {
      setDesktopUpdate(await bridge.downloadUpdate());
    } catch {
      // O card de atualização recebe a falha pelo canal de estado.
    }
  }

  async function installDesktopUpdate() {
    try {
      await window.screenLinkDesktop?.installUpdate?.();
    } catch {
      // Se o instalador não puder iniciar, o atualizador publica o erro na interface.
    }
  }

  async function copyValue(kind: 'code' | 'link') {
    if (!session) return;
    if (kind === 'code' && !session.joinCode) {
      setError('O código curto ainda está sendo gerado. Aguarde a sala conectar.');
      return;
    }
    const value = kind === 'code' ? session.joinCode! : groupInviteUrl(session.invite, shareOrigin);
    let copiedSuccessfully = false;
    try {
      await navigator.clipboard.writeText(value);
      copiedSuccessfully = true;
    } catch {
      const fallback = document.createElement('textarea');
      fallback.value = value;
      fallback.setAttribute('readonly', '');
      fallback.style.position = 'fixed';
      fallback.style.opacity = '0';
      document.body.append(fallback);
      fallback.select();
      copiedSuccessfully = document.execCommand('copy');
      fallback.remove();
    }
    if (!copiedSuccessfully) {
      setError('Não foi possível copiar automaticamente. Selecione o link e copie manualmente.');
      return;
    }
    setCopied(kind);
    window.setTimeout(() => setCopied(''), 1_500);
  }

  const participantList = useMemo(
    () => Object.values(participants).sort((left, right) => left.joinedAt - right.joinedAt),
    [participants]
  );
  const connectedParticipants = useMemo(
    () => participantList.filter(participant => participant.connected),
    [participantList]
  );
  const remoteParticipants = useMemo(
    () => connectedParticipants.filter(participant => participant.id !== selfId),
    [connectedParticipants, selfId]
  );
  const sharingParticipants = useMemo(
    () => connectedParticipants.filter(participant => participant.sharing),
    [connectedParticipants]
  );
  const remoteSharingParticipants = useMemo(
    () => sharingParticipants.filter(participant => participant.id !== selfId),
    [sharingParticipants, selfId]
  );
  const localScreen = localScreenStreamRef.current;
  const isOwner = Boolean(session?.ownerKey);
  const roomLabel = session ? (session.joinCode?.toUpperCase() || '••••••') : '';
  const remoteParticipantCount = remoteParticipants.length;
  const connectedPeerCount = [...peersRef.current.values()].filter(peer => peer.pc.connectionState === 'connected').length;
  const connectionQuality = !session
    ? 'idle'
    : mode !== 'connected' || !signalingConnected
      ? 'waiting'
      : !connectedPeerCount
        ? remoteParticipantCount ? 'waiting' : 'ready'
        : mediaLatency === null
          ? 'ready'
          : mediaLatency > 450 || (mediaPacketLoss ?? 0) >= .08 ? 'blocked' : mediaLatency > 180 || (mediaPacketLoss ?? 0) >= .03 ? 'limited' : mediaLatency > 90 || (mediaPacketLoss ?? 0) >= .015 ? 'good' : 'excellent';
  const latencyLabel = mediaLatency === null ? '—' : String(mediaLatency);
  const packetLossLabel = mediaPacketLoss === null ? '—' : `${(mediaPacketLoss * 100).toFixed(mediaPacketLoss >= .1 ? 0 : 1)}%`;
  const connectionStatusLabel = mode !== 'connected'
    ? 'Conectando'
    : !signalingConnected ? 'Reconectando'
    : connectedPeerCount
      ? mediaLatency === null ? 'P2P' : `${latencyLabel} ms`
      : remoteParticipantCount ? (error === PEER_RECOVERY_EXHAUSTED ? 'P2P indisponível' : 'Conectando P2P') : 'P2P';
  const desktopApp = Boolean(window.screenLinkDesktop?.isDesktop);
  const showWindowsDownload = !desktopApp && !phone && /Windows/i.test(navigator.userAgent);
  const showAndroidDownload = !desktopApp && !/iPhone|iPad|iPod/i.test(navigator.userAgent);
  const updateNoticeVisible = Boolean(desktopApp && desktopUpdate?.notice && dismissedUpdateVersion !== (desktopUpdate.version || desktopUpdate.status));
  const joinEntryError = !session && error === INVALID_ROOM_ENTRY_ERROR;
  const callErrorVisible = Boolean(error && mode !== 'error' && !joinEntryError);
  if (callErrorVisible) callErrorTextRef.current = error;
  const connectionRetryAvailable = Boolean(session && (
    (mode === 'error' && callErrorTextRef.current !== 'O criador encerrou a sala.') ||
    callErrorTextRef.current === PEER_RECOVERY_EXHAUSTED ||
    /servidor|sincronizar a chamada|conexão será refeita/i.test(callErrorTextRef.current)
  ));
  const savedOwnerSession = useMemo(() => (session ? null : loadOwnerSession()), [session, mode]);
  const activeChat = chatOpen;
  const drawerSheetOpen = phone && (drawerTab === 'room' || drawerTab === 'friends');
  const activeResolution = automaticQuality ? 720 : resolution;
  const activeFps = automaticQuality ? 30 : fps;
  const effectiveBitrateMbps = adaptiveBitrate ? adaptiveTargetBitrateMbps(activeResolution, activeFps, Math.max(1, connectedPeerCount), adaptiveNetworkLevel) : bitrateMbps;
  const screenShareSupported = typeof navigator.mediaDevices?.getDisplayMedia === 'function';
  const onlineFriendsCount = useMemo(
    () => friendsSnapshot.friends.filter(friend => friend.online).length,
    [friendsSnapshot.friends]
  );
  const dmUnreadTotal = useMemo(
    () => localConversations.reduce((sum, conv) => sum + (conv.kind === 'dm' ? conv.unreadCount : 0), 0),
    [localConversations]
  );
  const localPeerAvatars = useMemo(() => {
    const map = new Map<string, string>();
    for (const conv of localConversations) {
      if (conv.peerUserId && conv.avatar.startsWith('data:image/')) {
        map.set(conv.peerUserId, conv.avatar);
      }
    }
    return map;
  }, [localConversations]);
  const friendsSnapshotWithAvatars = useMemo<FriendsSnapshot>(() => ({
    ...friendsSnapshot,
    friends: friendsSnapshot.friends.map(friend => {
      const localAvatar = localPeerAvatars.get(friend.profile.id);
      if (!localAvatar || friend.profile.avatar.startsWith('data:image/')) return friend;
      return { ...friend, profile: { ...friend.profile, avatar: localAvatar } };
    }),
    incomingInvites: friendsSnapshot.incomingInvites.map(inv => {
      const localAvatar = localPeerAvatars.get(inv.senderId);
      if (!localAvatar || !inv.senderProfile || inv.senderProfile.avatar.startsWith('data:image/')) return inv;
      return { ...inv, senderProfile: { ...inv.senderProfile, avatar: localAvatar } };
    })
  }), [friendsSnapshot, localPeerAvatars]);
  const visibleIncomingInvite = friendsSnapshotWithAvatars.incomingInvites.find(invite =>
    invite.id !== pendingInviteJoinRef.current?.id && !answeredIncomingInvitesRef.current.has(invite.id));
  const activeDmPeer = useMemo(() => {
    if (!activeDmId) return null;
    const conv = localConversations.find(c => c.id === activeDmId);
    const peerUserId = conv?.peerUserId || (activeDmId.startsWith('dm:') ? activeDmId.slice(3) : '');
    if (!peerUserId) return null;
    const friend = friendsSnapshotWithAvatars.friends.find(f => f.profile.id === peerUserId);
    const localAvatar = localPeerAvatars.get(peerUserId);
    return {
      conversationId: activeDmId,
      peerUserId,
      name: friend?.profile.display_name || conv?.title || 'Amigo',
      handle: friend?.profile.username || conv?.handle || '',
      avatar: localAvatar || friend?.profile.avatar || conv?.avatar || 'orbit',
      online: Boolean(friend?.online)
    };
  }, [activeDmId, friendsSnapshotWithAvatars.friends, localConversations, localPeerAvatars]);
  const hasDesktopUpdateBadge = Boolean(
    desktopApp && (desktopUpdate?.status === 'available' || desktopUpdate?.status === 'downloaded')
  );
  const chatCanSend = Boolean(session && selfId && mode !== 'error');
  const chatPlaceholder = !session
    ? 'Entre em uma chamada para conversar'
    : mode === 'error'
      ? 'Chat indisponível nesta sala'
      : !selfId
        ? 'Conectando ao chat…'
        : mode === 'connecting'
          ? 'Reconectando — mensagens na fila…'
          : 'Escrever mensagem…';
  const audioMenuPresence = useMotionPresence(!phone && audioMenuOpen, '--dropdown-close-dur', 150, animationsEnabled);
  const screenMenuPresence = useMotionPresence(!phone && screenMenuOpen, '--dropdown-close-dur', 150, animationsEnabled);
  const moreMenuPresence = useMotionPresence(!phone && moreMenuOpen, '--dropdown-close-dur', 150, animationsEnabled);
  const leaveMenuPresence = useMotionPresence(!phone && leaveMenuOpen, '--dropdown-close-dur', 150, animationsEnabled);
  const chatSettingsPresence = useMotionPresence(!phone && chatSettingsOpen, '--dropdown-close-dur', 150, animationsEnabled);
  const settingsPresence = useMotionPresence(settingsOpen, '--modal-close-dur', 150, animationsEnabled);
  const qrPresence = useMotionPresence(!phone && qrOpen, '--modal-close-dur', 150, animationsEnabled);
  const shortcutsPresence = useMotionPresence(!phone && shortcutsOpen, '--modal-close-dur', 150, animationsEnabled);
  const closeShortcuts = useCallback(() => setShortcutsOpen(false), []);
  const desktopDisplayPickerPresence = useMotionPresence(desktopDisplayPickerOpen, '--modal-close-dur', 150, animationsEnabled);
  // The animated host mounts after open flips; capture the dialog only once it exists.
  useEffect(() => {
    if (!desktopDisplayPickerOpen || !desktopDisplayPickerPresence.present) return;
    const dialog = desktopDisplayDialogRef.current;
    if (!dialog) return;
    const previouslyFocused = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const focusFrame = window.requestAnimationFrame(() => {
      const first = dialog.querySelector<HTMLElement>('.desktop-display-source:not(:disabled)')
        ?? dialog.querySelector<HTMLElement>('button:not(:disabled)');
      first?.focus({ preventScroll: true });
    });
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        void window.screenLinkDesktop?.cancelDisplayPicker?.();
        return;
      }
      if (event.key !== 'Tab') return;
      const focusable = [...dialog.querySelectorAll<HTMLElement>('button:not(:disabled), [tabindex]:not([tabindex="-1"])')];
      if (!focusable.length) return;
      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      if (!dialog.contains(document.activeElement)) {
        event.preventDefault();
        (event.shiftKey ? last : first).focus();
      } else if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    };
    document.addEventListener('keydown', onKeyDown);
    return () => {
      window.cancelAnimationFrame(focusFrame);
      document.removeEventListener('keydown', onKeyDown);
      previouslyFocused?.focus({ preventScroll: true });
    };
  }, [desktopDisplayPickerOpen, desktopDisplayPickerPresence.present]);
  const onboardingPresence = useMotionPresence(onboardingOpen, '--modal-close-dur', 150, animationsEnabled);
  const updatePresence = useMotionPresence(updateNoticeVisible, '--toast-close', 250, animationsEnabled);
  const callErrorPresence = useMotionPresence(callErrorVisible, '--toast-close', 250, animationsEnabled);
  const desktopScreenSourceCount = desktopDisplaySources.filter(source => source.kind === 'screen').length;
  const desktopWindowSourceCount = desktopDisplaySources.filter(source => source.kind === 'window').length;
  const visibleDesktopDisplaySources = desktopDisplaySources.filter(source => source.kind === desktopDisplayFilter);
  void peerVersion;

  const closeDockSheets = useCallback(() => {
    setAudioMenuOpen(false);
    setScreenMenuOpen(false);
    setMoreMenuOpen(false);
    setLeaveMenuOpen(false);
  }, []);
  const dockSheetOpen = phone && (audioMenuOpen || screenMenuOpen || moreMenuOpen || leaveMenuOpen);
  const mobileOverlayKey = !phone
    ? ''
    : qrOpen
      ? 'qr'
      : chatSettingsOpen
        ? 'chat-settings'
        : emojiOpen
          ? 'emoji'
          : dockSheetOpen
            ? 'dock'
            : drawerSheetOpen
              ? 'drawer'
              : activeChat
                ? 'chat'
                : pseudoFullscreen
                  ? 'fullscreen'
                  : '';
  const mobilePresentationOpen = phone && Boolean(mobileOverlayKey);
  const [dockSheetGesture, dismissDockSheet] = useBottomSheetGesture(dockSheetOpen, closeDockSheets);
  const [drawerSheetGesture, dismissDrawerSheet] = useBottomSheetGesture(drawerSheetOpen, () => setDrawerTab(null));
  const [chatSettingsSheetGesture, dismissChatSettingsSheet] = useBottomSheetGesture(phone && chatSettingsOpen, () => setChatSettingsOpen(false));
  const [emojiSheetGesture, dismissEmojiSheet] = useBottomSheetGesture(phone && emojiOpen, () => setEmojiOpen(false));
  const [qrSheetGesture, dismissQrSheet] = useBottomSheetGesture(phone && qrOpen, () => setQrOpen(false));
  useOverlayKeyboard(qrOpen && (phone || qrPresence.present), qrDialogRef, dismissQrSheet, qrOriginRef);
  useLayoutEffect(() => {
    const dialog = qrDialogRef.current;
    const source = qrOriginRef.current;
    if (!qrOpen || phone || !qrPresence.present || !animationsEnabled || reducedInterfaceMotion() || !dialog || !source?.isConnected) return;
    const anchor = source.getBoundingClientRect();
    const box = dialog.getBoundingClientRect();
    dialog.style.setProperty('--sl-qr-origin', (anchor.x + anchor.width / 2 - box.x) + 'px ' + (anchor.y + anchor.height / 2 - box.y) + 'px');
  }, [qrOpen, phone, qrPresence.present, animationsEnabled]);
  dismissMobileOverlayRef.current = () => {
    if (mobileOverlayKey === 'qr') dismissQrSheet();
    else if (mobileOverlayKey === 'chat-settings') dismissChatSettingsSheet();
    else if (mobileOverlayKey === 'emoji') dismissEmojiSheet();
    else if (mobileOverlayKey === 'dock') dismissDockSheet();
    else if (mobileOverlayKey === 'drawer') dismissDrawerSheet();
    else if (mobileOverlayKey === 'chat') {
      setDrawerTab(null);
      setChatSettingsOpen(false);
      setEmojiOpen(false);
    } else if (mobileOverlayKey === 'fullscreen') {
      setPseudoFullscreen(false);
    }
  };

  useEffect(() => {
    if (!phone) return;
    const handlePlatformBack = () => {
      if (getNativeFullscreenElement()) {
        void exitFullscreen();
      }
      if (!mobileOverlayHistoryActiveRef.current) return;
      mobileOverlayHistoryActiveRef.current = false;
      dismissMobileOverlayRef.current();
    };
    window.addEventListener('popstate', handlePlatformBack);
    return () => window.removeEventListener('popstate', handlePlatformBack);
  }, [exitFullscreen, phone]);

  useEffect(() => {
    const historyState = window.history.state;
    const currentMarker = historyState && typeof historyState === 'object'
      ? historyState.__screenlinkMobileOverlay
      : undefined;
    if (!phone || isFullscreen) {
      if (mobileOverlayHistoryActiveRef.current) {
        mobileOverlayHistoryActiveRef.current = false;
        if (currentMarker === mobileOverlayMarker) {
          if (isFullscreen || skipOverlayHistoryBackRef.current) {
            skipOverlayHistoryBackRef.current = false;
            const cleanedState = { ...(historyState as Record<string, unknown>) };
            delete cleanedState.__screenlinkMobileOverlay;
            window.history.replaceState(cleanedState, '', window.location.href);
          } else {
            window.history.back();
          }
        }
      }
      return;
    }
    if (mobileOverlayKey && !mobileOverlayHistoryActiveRef.current) {
      const baseState = historyState && typeof historyState === 'object' ? historyState : {};
      window.history.pushState({ ...baseState, __screenlinkMobileOverlay: mobileOverlayMarker }, '', window.location.href);
      mobileOverlayHistoryActiveRef.current = true;
      return;
    }
    if (!mobileOverlayKey && mobileOverlayHistoryActiveRef.current) {
      mobileOverlayHistoryActiveRef.current = false;
      if (currentMarker === mobileOverlayMarker) {
        if (skipOverlayHistoryBackRef.current || getNativeFullscreenElement()) {
          skipOverlayHistoryBackRef.current = false;
          const cleanedState = { ...(historyState as Record<string, unknown>) };
          delete cleanedState.__screenlinkMobileOverlay;
          window.history.replaceState(cleanedState, '', window.location.href);
        } else {
          window.history.back();
        }
      }
    }
  }, [isFullscreen, mobileOverlayKey, mobileOverlayMarker, phone]);

  useEffect(() => {
    if (!phone || !mobileOverlayKey || mobileOverlayKey === 'chat' || mobileOverlayKey === 'fullscreen') return undefined;
    const sheetSelector = {
      qr: '.qr-modal',
      'chat-settings': '.chat-settings-popover',
      emoji: '.emoji-picker',
      dock: '.dock-popover',
      drawer: '.app-drawer'
    }[mobileOverlayKey];
    const sheet = sheetSelector
      ? document.querySelector<HTMLElement>(`${sheetSelector}[data-mobile-sheet="true"]`)
      : null;
    const app = roomAppRef.current;
    if (!sheet || !app) return undefined;

    const previouslyFocused = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const obscured: Array<{ element: HTMLElement; inert: boolean; ariaHidden: string | null }> = [];
    let branch: HTMLElement | null = sheet;
    while (branch && branch !== app) {
      const parentElement: HTMLElement | null = branch.parentElement;
      if (!parentElement) break;
      for (const sibling of Array.from(parentElement.children)) {
        if (!(sibling instanceof HTMLElement) || sibling === branch || sibling.matches('.mobile-sheet-backdrop, .mobile-overlay-backdrop')) continue;
        obscured.push({ element: sibling, inert: sibling.inert, ariaHidden: sibling.getAttribute('aria-hidden') });
        sibling.inert = true;
        sibling.setAttribute('aria-hidden', 'true');
      }
      branch = parentElement;
    }

    const hadTabIndex = sheet.hasAttribute('tabindex');
    if (!hadTabIndex) sheet.tabIndex = -1;
    const focusFrame = window.requestAnimationFrame(() => sheet.focus({ preventScroll: true }));
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        dismissMobileOverlayRef.current();
        return;
      }
      if (event.key !== 'Tab') return;
      const focusable = [...sheet.querySelectorAll<HTMLElement>('button:not(:disabled), input:not(:disabled), textarea:not(:disabled), select:not(:disabled), [href], [tabindex]:not([tabindex="-1"])')]
        .filter(element => !element.inert && element.getClientRects().length > 0);
      if (!focusable.length) {
        event.preventDefault();
        sheet.focus({ preventScroll: true });
        return;
      }
      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      if (event.shiftKey && (document.activeElement === first || document.activeElement === sheet)) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    };
    document.addEventListener('keydown', onKeyDown);
    return () => {
      window.cancelAnimationFrame(focusFrame);
      document.removeEventListener('keydown', onKeyDown);
      for (const { element, inert, ariaHidden } of obscured) {
        element.inert = inert;
        if (ariaHidden === null) element.removeAttribute('aria-hidden');
        else element.setAttribute('aria-hidden', ariaHidden);
      }
      if (!hadTabIndex) sheet.removeAttribute('tabindex');
      if (previouslyFocused?.isConnected) previouslyFocused.focus({ preventScroll: true });
    };
  }, [mobileOverlayKey, phone]);

  const chatSettingsPopover = (
    <section
      ref={chatSettingsPopoverRef}
      className={`chat-settings-popover ${phone ? '' : `t-dropdown ${chatSettingsPresence.className}`}`}
      data-origin="top-right"
      role={phone ? 'dialog' : undefined}
      aria-modal={phone || undefined}
      aria-label="Aparência do chat"
      inert={!chatSettingsOpen}
      {...chatSettingsSheetGesture}
    >
      <header>
        <strong>Aparência do chat</strong>
        <small>Só neste dispositivo</small>
        {phone && (
          <button
            className="mobile-sheet-close"
            type="button"
            onClick={() => dismissChatSettingsSheet()}
            aria-label="Fechar aparência do chat"
          >
            <Icon name="close" />
          </button>
        )}
      </header>
      <label>
        <span>
          <strong>Seu balão</strong>
          <small>Destaque das suas mensagens</small>
        </span>
        <input
          type="color"
          value={chatAppearance.ownBubble}
          aria-label="Cor do seu balão"
          onChange={event => {
            const ownBubble = event.currentTarget.value;
            setChatAppearance(current => ({ ...current, ownBubble }));
          }}
        />
      </label>
      <label>
        <span>
          <strong>Outros balões</strong>
          <small>Mensagens dos participantes</small>
        </span>
        <input
          type="color"
          value={chatAppearance.otherBubble}
          aria-label="Cor dos outros balões"
          onChange={event => {
            const otherBubble = event.currentTarget.value;
            setChatAppearance(current => ({ ...current, otherBubble }));
          }}
        />
      </label>
      <label>
        <span>
          <strong>Nomes</strong>
          <small>Branco por padrão</small>
        </span>
        <input
          type="color"
          value={chatAppearance.nameColor}
          aria-label="Cor dos nomes"
          onChange={event => {
            const nameColor = event.currentTarget.value;
            setChatAppearance(current => ({ ...current, nameColor }));
          }}
        />
      </label>
      <button className="chat-settings-reset" type="button" onClick={() => setChatAppearance(DEFAULT_CHAT_APPEARANCE)}>
        Restaurar padrão
      </button>
    </section>
  );

  const chatPanel = (
    <div
      className={`chat-panel unified-chat-panel ${emojiOpen ? 'is-emoji-open' : ''}`}
      style={{
        '--chat-own-bubble': chatAppearance.ownBubble,
        '--chat-other-bubble': chatAppearance.otherBubble,
        '--chat-name-color': chatAppearance.nameColor
      } as React.CSSProperties}
    >
      {phone && (
        <div className="drawer-chat-subbar">
          <span className="drawer-chat-room-label">Sala {roomLabel}</span>
          <button
            className={`drawer-subbar-btn ${chatSettingsOpen ? 'is-open' : ''}`}
            type="button"
            aria-label="Personalizar aparência do chat"
            aria-expanded={chatSettingsOpen}
            onClick={() => {
              if (chatSettingsOpen) dismissChatSettingsSheet();
              else setChatSettingsOpen(true);
            }}
          >
            <Icon name="palette" />
            <span>Aparência</span>
          </button>
        </div>
      )}
      <div
        className="chat-log"
        ref={chatLogRef}
        role="log"
        aria-live="polite"
        aria-relevant="additions text"
        aria-label="Mensagens da chamada"
        tabIndex={0}
        onScroll={event => {
          const log = event.currentTarget;
          const atBottom = log.scrollHeight - log.scrollTop - log.clientHeight <= 48;
          chatStickToBottomRef.current = atBottom;
          if (atBottom) setNewMessagesBelow(0);
        }}
      >
        {chatMessages.length ? (
          chatMessages.map(message => (
            <ChatMessageItem
              key={message.id}
              message={message}
              own={!message.system && isOwnChatMessage(message)}
              onRetry={retryChatMessage}
            />
          ))
        ) : (
          <div className="chat-empty">
            <span className="chat-empty-icon" aria-hidden="true">
              <Icon name="chat" />
            </span>
            <strong>Nenhuma mensagem ainda</strong>
            <small>As mensagens da chamada aparecem aqui.</small>
          </div>
        )}
      </div>
      {newMessagesBelow > 0 && (
        <button className="chat-jump-latest" type="button" onClick={() => scrollChatToLatest(true)}>
          {newMessagesBelow === 1 ? 'Nova mensagem' : `${newMessagesBelow} novas mensagens`}{' '}
          <span aria-hidden="true">↓</span>
        </button>
      )}
      <ChatComposer
        ref={chatComposerRef}
        canSend={chatCanSend}
        placeholder={chatPlaceholder}
        phone={phone}
        emojiOpen={emojiOpen}
        emojiPickerRef={emojiPickerRef}
        onToggleEmoji={toggleEmojiPicker}
        onFocusChange={setChatInputFocused}
        onSubmitText={sendChatText}
      />
      {emojiOpen && (
        <Suspense fallback={null}>
          <EmojiPicker
            panelRef={emojiPanelRef}
            phone={phone}
            sheetProps={emojiSheetGesture}
            onSelect={insertEmoji}
            onRoomSticker={sendChatText}
          />
        </Suspense>
      )}
    </div>
  );

  const audioPopover = (phone ? audioMenuOpen : audioMenuPresence.present) ? (
    <section
      className={`dock-popover audio-popover ${phone ? '' : `t-dropdown ${audioMenuPresence.className}`}`}
      data-origin="bottom-center"
      role={phone ? 'dialog' : undefined}
      aria-modal={phone || undefined}
      aria-labelledby="audio-sheet-title"
      inert={!audioMenuOpen}
      {...dockSheetGesture}
    >
      <header>
        <strong id="audio-sheet-title">Áudio</strong>
        <small>Dispositivos e voz</small>
        <button
          className="mobile-sheet-close"
          type="button"
          onClick={() => dismissDockSheet()}
          aria-label="Fechar configurações de áudio"
        >
          <Icon name="close" />
        </button>
      </header>
      <div className="audio-popover-scroll">
        <div className="inline-device-stack">
          <InlineDeviceSelector
            input
            label="Microfone"
            value={audioSettings.inputDeviceId}
            devices={audioDevices}
            onChange={changeInputDevice}
          />
          <InlineDeviceSelector
            label="Alto-falantes"
            value={audioSettings.outputDeviceId}
            devices={audioDevices}
            onChange={changeOutputDevice}
          />
        </div>
        <section className="audio-menu-section">
          <header>
            <strong>Volumes</strong>
            <small>Local</small>
          </header>
          <div className="volume-control">
            <label htmlFor="room-input-volume">
              <strong>Volume de entrada</strong>
              <small>Ganho do microfone</small>
            </label>
            <input
              id="room-input-volume"
              type="range"
              min="0"
              max="150"
              value={audioSettings.inputVolume}
              onChange={event => changeInputVolume(Number(event.target.value))}
            />
            <output>{audioSettings.inputVolume}%</output>
          </div>
          <div className="volume-control">
            <label htmlFor="room-output-volume">
              <strong>Volume de saída</strong>
              <small>Áudio da chamada</small>
            </label>
            <input
              id="room-output-volume"
              type="range"
              min="0"
              max="100"
              value={audioSettings.outputVolume}
              onChange={event => changeOutputVolume(Number(event.target.value))}
            />
            <output>{audioSettings.outputVolume}%</output>
          </div>
          <div className="interface-sound-controls">
            <button
              className="voice-setting interface-sound-setting"
              type="button"
              role="switch"
              aria-checked={interfaceSoundsEnabled}
              onClick={toggleInterfaceSounds}
            >
              <span>
                <strong>Sons da interface</strong>
                <small>Avisos sonoros da chamada</small>
              </span>
              <MotionSwitch on={interfaceSoundsEnabled} compact />
            </button>
            <button className="interface-sound-test" type="button" onClick={() => void testInterfaceSound()}>
              Testar
            </button>
          </div>
          {interfaceSoundFeedback && (
            <p className="interface-sound-feedback" role="status">
              {interfaceSoundFeedback}
            </p>
          )}
        </section>
        <section className="audio-menu-section participant-volume-section">
          <header>
            <strong>Voz dos participantes</strong>
            <small>
              <MotionText
                value={remoteParticipants.length ? `${remoteParticipants.length} pessoa${remoteParticipants.length === 1 ? '' : 's'}` : 'Só você'}
                enabled={animationsEnabled}
              />
            </small>
          </header>
          {remoteParticipants.length ? (
            <div className="screen-volume-list participant-volume-list">
              {remoteParticipants.map(participant => (
                <div className="screen-volume-row participant-volume-row" key={participant.id}>
                  <Avatar
                    avatar={participant.avatar}
                    name={participant.name}
                    speaking={speakingIds.has(participant.id)}
                    size="small"
                  />
                  <label htmlFor={`participant-volume-${participant.id}`}>
                    <strong>{participant.name}</strong>
                    <small>{participant.microphoneEnabled ? 'Microfone ativo' : 'Microfone silenciado'}</small>
                  </label>
                  <input
                    id={`participant-volume-${participant.id}`}
                    aria-label={`Volume de voz de ${participant.name}`}
                    type="range"
                    min="0"
                    max="100"
                    value={participantVolumes[participant.id] ?? 100}
                    onChange={event => changeParticipantVolume(participant.id, Number(event.target.value))}
                  />
                  <output>{participantVolumes[participant.id] ?? 100}%</output>
                </div>
              ))}
            </div>
          ) : (
            <p className="screen-audio-empty">
              <Icon name="volumeOff" />
              Os controles aparecem quando outra pessoa entrar.
            </p>
          )}
        </section>
        <section className="audio-menu-section">
          <header>
            <strong>Tratamento de voz</strong>
            <small>Microfone</small>
          </header>
          <div className="voice-settings">
            {VOICE_SETTING_KEYS.map(key => {
              const details = VOICE_SETTING_DETAILS[key];
              const unsupported = !voiceSettingSupport[key];
              const applying = voiceSettingPending === key;
              const verified = verifiedVoiceSettings[key];
              const status = unsupported
                ? 'Fixado pelo dispositivo ou navegador'
                : applying
                  ? 'Aplicando ao microfone…'
                  : microphoneEnabled && typeof verified === 'boolean'
                    ? `${verified ? 'Ativo' : 'Desativado'} no áudio enviado`
                    : microphoneEnabled
                      ? `${audioSettings[key] ? 'Ativado' : 'Desativado'} na captura · sem confirmação do driver`
                      : details.description;
              return (
                <button
                  key={key}
                  className={`voice-setting ${applying ? 'is-applying' : ''}`}
                  type="button"
                  role="switch"
                  aria-checked={audioSettings[key]}
                  aria-busy={applying}
                  disabled={unsupported || voiceSettingPending !== null}
                  onClick={() => void changeVoiceSetting(key)}
                >
                  <span>
                    <strong>{details.label}</strong>
                    <small>{status}</small>
                  </span>
                  <MotionSwitch on={audioSettings[key]} compact />
                </button>
              );
            })}
          </div>
          {voiceSettingFeedback && (
            <p className="voice-processing-feedback" role="status">
              {voiceSettingFeedback}
            </p>
          )}
        </section>
      </div>
    </section>
  ) : null;

  const screenPopover = (phone ? screenMenuOpen : screenMenuPresence.present) ? (
    <section
      className={`dock-popover more-popover screen-popover ${phone ? '' : `t-dropdown ${screenMenuPresence.className}`}`}
      data-origin="bottom-center"
      role={phone ? 'dialog' : undefined}
      aria-modal={phone || undefined}
      aria-labelledby="screen-sheet-title"
      inert={!screenMenuOpen}
      {...dockSheetGesture}
    >
      <header>
        <strong id="screen-sheet-title">Compartilhamento</strong>
        <small>
          <MotionText value={sharing ? 'Captura ativa' : `${activeResolution}p · ${activeFps} FPS`} enabled={animationsEnabled} />
        </small>
        <button
          className="mobile-sheet-close"
          type="button"
          onClick={() => dismissDockSheet()}
          aria-label="Fechar configurações do compartilhamento"
        >
          <Icon name="close" />
        </button>
      </header>
      <button
        type="button"
        onClick={() => {
          void toggleScreenShare();
          dismissDockSheet();
        }}
        disabled={screenSharePending || (!sharing && !screenShareSupported)}
      >
        <Icon name="screen" />
        <span>
          <strong>
            {screenSharePending ? 'Abrindo seletor…' : sharing ? 'Parar compartilhamento' : 'Compartilhar tela'}
          </strong>
          <small>
            {sharing
              ? 'A chamada continuará ativa'
              : screenShareSupported
                ? 'Escolha uma tela, janela ou aba'
                : 'Não disponível neste navegador'}
          </small>
        </span>
      </button>
      <div className="screen-popover-scroll">
        <section className="screen-menu-section">
          <header>
            <strong>Áudio recebido</strong>
            <small>
              {remoteSharingParticipants.length
                ? `${remoteSharingParticipants.length} tela${remoteSharingParticipants.length === 1 ? '' : 's'}`
                : 'Sem telas'}
            </small>
          </header>
          {remoteSharingParticipants.length ? (
            <div className="screen-volume-list">
              {remoteSharingParticipants.map(participant => (
                <div className="screen-volume-row" key={participant.id}>
                  <Avatar avatar={participant.avatar} name={participant.name} size="small" />
                  <label htmlFor={`screen-volume-${participant.id}`}>
                    <strong>{participant.name}</strong>
                    <small>Som do compartilhamento</small>
                  </label>
                  <input
                    id={`screen-volume-${participant.id}`}
                    aria-label={`Volume da tela de ${participant.name}`}
                    type="range"
                    min="0"
                    max="100"
                    value={screenVolumes[participant.id] ?? 100}
                    onChange={event => changeScreenVolume(participant.id, Number(event.target.value))}
                  />
                  <output>{screenVolumes[participant.id] ?? 100}%</output>
                </div>
              ))}
            </div>
          ) : (
            <p className="screen-audio-empty">
              <Icon name="volumeOff" />
              Os controles aparecem quando alguém compartilhar uma tela.
            </p>
          )}
        </section>
        {screenShareSupported && (
          <section className="screen-menu-section bitrate-menu-section">
            <header>
              <strong>Bitrate de envio</strong>
              <small>Até {formatBitrate(effectiveBitrateMbps)}</small>
            </header>
            <button
              className={`compact-toggle ${adaptiveBitrate ? 'is-active' : ''}`}
              type="button"
              role="switch"
              aria-checked={adaptiveBitrate}
              onClick={() => changeAdaptiveBitrate(!adaptiveBitrate)}
            >
              <span>
                <strong>Bitrate adaptativo</strong>
                <small>Reage à rede e divide o upload entre os pares</small>
              </span>
              <MotionSwitch on={adaptiveBitrate} compact />
            </button>
            <div className={`bitrate-control ${adaptiveBitrate ? 'is-disabled' : ''}`}>
              <label htmlFor="popover-bitrate">
                <strong>Limite manual</strong>
                <small>0,5 a 20 Mb/s</small>
              </label>
              <input
                id="popover-bitrate"
                aria-label="Bitrate manual do compartilhamento"
                type="range"
                min={MIN_BITRATE_MBPS}
                max={MAX_BITRATE_MBPS}
                step="0.5"
                value={bitrateMbps}
                disabled={adaptiveBitrate}
                onChange={event => changeBitrate(Number(event.target.value))}
              />
              <output>{formatBitrate(bitrateMbps)}</output>
            </div>
            <button
              type="button"
              className="popover-settings-link"
              onClick={() => openSettings('video')}
            >
              <Icon name="settings" />
              <span>Resolução ({activeResolution}p) e FPS ({activeFps})</span>
              <Icon name="chevron" />
            </button>
          </section>
        )}
      </div>
    </section>
  ) : null;

  const morePopover = (phone ? moreMenuOpen : moreMenuPresence.present) ? (
    <section
      className={`dock-popover more-popover viewing-popover ${phone ? '' : `t-dropdown ${moreMenuPresence.className}`}`}
      data-origin="bottom-center"
      role={phone ? 'dialog' : undefined}
      aria-modal={phone || undefined}
      aria-labelledby="more-sheet-title"
      inert={!moreMenuOpen}
      {...dockSheetGesture}
    >
      <header>
        <strong id="more-sheet-title">Mais opções</strong>
        <small>Este dispositivo</small>
        <button
          className="mobile-sheet-close"
          type="button"
          onClick={() => dismissDockSheet()}
          aria-label="Fechar mais opções"
        >
          <Icon name="close" />
        </button>
      </header>
      {phone && (
        <button
          type="button"
          onClick={() => {
            if (effectiveFullscreen) void exitFullscreen();
            setMoreMenuOpen(false);
            setDrawerTab('room');
          }}
        >
          <Icon name="users" />
          <span>
            <strong>Sala e amigos</strong>
            <small>Convite, participantes e amigos</small>
          </span>
          <Icon name="chevron" />
        </button>
      )}
      {phone && (
        <button
          type="button"
          onClick={() => {
            setMoreMenuOpen(false);
            setScreenMenuOpen(true);
          }}
        >
          <Icon name="screen" />
          <span>
            <strong>Compartilhamentos</strong>
            <small>
              {remoteSharingParticipants.length
                ? `Ajustar áudio de ${remoteSharingParticipants.length} tela${remoteSharingParticipants.length === 1 ? '' : 's'}`
                : screenShareSupported
                  ? 'Tela, áudio e bitrate'
                  : 'Áudio das telas recebidas'}
            </small>
          </span>
          <Icon name="chevron" />
        </button>
      )}
      <button type="button" onClick={() => void toggleFullscreen()}>
        <Icon name={effectiveFullscreen ? 'compress' : 'expand'} />
        <span>
          <strong>{effectiveFullscreen ? 'Sair da tela cheia' : 'Tela cheia'}</strong>
          <small>{effectiveFullscreen ? 'Voltar para a visualização normal' : 'Amplia a área compartilhada'}</small>
        </span>
      </button>
      <button type="button" onClick={() => void togglePictureInPicture()} disabled={!sharingParticipants.length}>
        <Icon name="pip" />
        <span>
          <strong>Miniplayer</strong>
          <small>
            {sharingParticipants.length
              ? 'Mantém uma tela sobre as outras janelas'
              : 'Disponível quando alguém compartilhar'}
          </small>
        </span>
      </button>
      <button
        className={keepAwake ? 'is-selected' : ''}
        type="button"
        onClick={toggleKeepAwake}
        disabled={!('wakeLock' in navigator)}
      >
        <Icon name="wake" />
        <span>
          <strong>Manter tela ativa</strong>
          <small>
            {'wakeLock' in navigator
              ? 'Evita que este dispositivo adormeça na chamada'
              : 'Não disponível neste navegador'}
          </small>
        </span>
        <i>{keepAwake ? (wakeLockActive ? 'Ativo' : 'Aguardando') : 'Desligado'}</i>
      </button>
      <button type="button" onClick={() => openSettings('video')}>
        <Icon name="settings" />
        <span>
          <strong>Configurações completas</strong>
          <small>Qualidade, áudio, perfil e interface</small>
        </span>
        <Icon name="chevron" />
      </button>
    </section>
  ) : null;

  const exitPopover = (phone ? leaveMenuOpen : leaveMenuPresence.present) ? (
    <section
      className={`dock-popover audio-popover exit-popover ${phone ? '' : `t-dropdown ${leaveMenuPresence.className}`}`}
      data-origin="bottom-right"
      role={phone ? 'dialog' : undefined}
      aria-modal={phone || undefined}
      aria-labelledby="exit-sheet-title"
      inert={!leaveMenuOpen}
      {...dockSheetGesture}
    >
      <header>
        <strong id="exit-sheet-title">Sair da chamada</strong>
        <small>Ações da sala</small>
        <button
          className="mobile-sheet-close"
          type="button"
          onClick={() => dismissDockSheet()}
          aria-label="Fechar opções para sair"
        >
          <Icon name="close" />
        </button>
      </header>
      <div className="exit-options">
        <button type="button" onClick={leaveRoom}>
          <Icon name="hangup" />
          <span>
            <strong>Sair da chamada</strong>
            <small>A sala continua para quem permanecer</small>
          </span>
        </button>
        {isOwner && (
          <button className="is-danger" type="button" onClick={closeRoom}>
            <Icon name="close" />
            <span>
              <strong>Encerrar sala</strong>
              <small>Desconecta todas as pessoas agora</small>
            </span>
          </button>
        )}
      </div>
    </section>
  ) : null;

  const dockPopovers = (
    <>
      {audioPopover}
      {screenPopover}
      {morePopover}
      {exitPopover}
    </>
  );

  const roomDrawerContent = (
    <div className="drawer-scroll-page">
      {session && (
        <section className="panel-section unified-invite-section">
          <div className="section-heading">
            <h3>Convite da chamada</h3>
            <small>Sala {roomLabel}</small>
          </div>
          <button
            className="invite-code-display"
            type="button"
            onClick={() => void copyValue('code')}
            disabled={!session.joinCode}
            aria-label={session.joinCode ? 'Copiar código curto da sala' : 'Código curto sendo gerado'}
          >
            <MotionText
              value={copied === 'code' ? 'Código copiado' : session.joinCode ? 'Código curto' : 'Gerando código'}
              enabled={animationsEnabled}
            />
            <strong>{roomLabel}</strong>
            <Icon name="copy" />
          </button>
          <div className="invite-actions">
            <button type="button" onClick={() => void copyValue('link')}>
              <Icon name="link" />
              <MotionText value={copied === 'link' ? 'Link copiado' : 'Copiar link'} enabled={animationsEnabled} />
            </button>
            <button type="button" onClick={event => {
              qrOriginRef.current = event.currentTarget;
              setQrOpen(true);
            }} disabled={!session.invite.token}>
              <Icon name="qr" />
              QR Code
            </button>
          </div>
        </section>
      )}

      {session && (
        <section className="panel-section unified-participants-section">
          <div className="section-heading">
            <h3>Na chamada</h3>
            <small>
              {connectedParticipants.length} conectado{connectedParticipants.length === 1 ? '' : 's'}
            </small>
          </div>
          <div className="unified-participant-list">
            {connectedParticipants.map(participant => (
              <div key={participant.id} className={speakingIds.has(participant.id) ? 'is-speaking' : ''}>
                <Avatar
                  avatar={participant.avatar}
                  name={participant.name}
                  speaking={speakingIds.has(participant.id)}
                  leader={participant.id === leaderId}
                  size="small"
                />
                <span>
                  <strong>
                    {participant.name}
                    {participant.id === selfId && participant.name.trim().toLowerCase() !== 'você' ? ' · você' : ''}
                  </strong>
                  <small>
                    {participant.sharing
                      ? 'Compartilhando tela'
                      : participant.microphoneEnabled
                        ? 'Microfone ativo'
                        : participant.status}
                  </small>
                </span>
                <span className={`participant-mic-badge ${participant.microphoneEnabled ? 'is-live' : ''}`} aria-hidden="true">
                  <Icon name={participant.sharing ? 'screen' : participant.microphoneEnabled ? 'microphone' : 'microphoneOff'} />
                </span>
              </div>
            ))}
          </div>
        </section>
      )}

      {session && mobile && !screenShareSupported && (
        <section className="panel-section mobile-screen-capability" role="status">
          <Icon name="screen" />
          <span>
            <strong>Compartilhamento pelo celular</strong>
            <small>
              Este navegador pode assistir à chamada, mas não consegue enviar a tela.{' '}
              <a className="mobile-capability-link" href={ANDROID_APK_URL}>
                Baixar app Android
              </a>
            </small>
          </span>
        </section>
      )}

      <section className="panel-section drawer-quick-footer">
        <button className="interface-action-row" type="button" onClick={() => openSettings('video')}>
          <Icon name="settings" />
          <span>
            <strong>Áudio, vídeo e qualidade</strong>
            <small>
              {activeResolution}p · {activeFps} FPS · {adaptiveBitrate ? 'Adaptativo' : formatBitrate(bitrateMbps)}
            </small>
          </span>
          <Icon name="chevron" />
        </button>
      </section>
    </div>
  );

  const friendsDrawerContent = (
    <div className="drawer-scroll-page">
      <FriendsPanel
        embedded
        signedIn={Boolean(authUserId)}
        cloudProfile={cloudProfile}
        snapshot={friendsSnapshotWithAvatars}
        inRoom={Boolean(session && mode === 'connected')}
        invitedFriendIds={invitedFriendIds}
        authBusy={authBusy}
        authError={authError}
        authNotice={authNotice}
        onSignIn={handleAccountSignIn}
        onSignUp={handleAccountSignUp}
        onSignOut={handleAccountSignOut}
        onSendFriendRequest={handleSendFriendRequest}
        onAcceptRequest={handleAcceptFriendRequest}
        onRemoveFriendship={handleRemoveFriendship}
        onInviteFriend={handleInviteFriend}
        onCopyUsername={handleCopyOwnUsername}
        copiedUsername={copiedUsername}
      />
    </div>
  );

  const callDock = session && mode !== 'error' ? (
    <div className="host-call-dock unified-call-dock" ref={dockRef} aria-label="Controles da chamada">
      <button
        className={playbackEnabled ? 'is-on' : ''}
        type="button"
        onClick={togglePlayback}
        aria-label={playbackEnabled ? 'Silenciar chamada' : 'Ouvir chamada'}
        data-label="Áudio"
      >
        <MotionIcon active={playbackEnabled} activeIcon="volume" inactiveIcon="volumeOff" />
      </button>

      <div className="dock-anchor">
        <div className="dock-split-control">
          <button
            className={microphoneEnabled ? 'is-on' : ''}
            type="button"
            onClick={() => void toggleMicrophone()}
            disabled={microphonePending}
            aria-busy={microphonePending}
            aria-label={microphonePending ? 'Abrindo microfone' : microphoneEnabled ? 'Silenciar microfone' : 'Ativar microfone'}
            data-label={microphonePending ? 'Abrindo…' : 'Microfone'}
          >
            <MotionIcon active={microphoneEnabled} activeIcon="microphone" inactiveIcon="microphoneOff" />
          </button>
          <button
            className={`dock-chevron ${audioMenuOpen ? 'is-on' : ''}`}
            type="button"
            onClick={() => {
              if (audioMenuOpen) dismissDockSheet();
              else {
                setAudioMenuOpen(true);
                setScreenMenuOpen(false);
                setMoreMenuOpen(false);
                setLeaveMenuOpen(false);
              }
            }}
            aria-expanded={audioMenuOpen}
            aria-label="Configurações de áudio"
            data-label="Ajustes de áudio"
          >
            <Icon name="chevronDown" />
          </button>
        </div>
        {!phone && audioPopover}
      </div>

      {(!phone && (!mobile || screenShareSupported)) && (
        <div className="dock-anchor">
          <div className="dock-split-control screen-split-control">
            <button
              className={`${sharing ? 'is-on' : ''} ${!sharing && !screenShareSupported ? 'is-unsupported' : ''}`}
              type="button"
              onClick={() => void toggleScreenShare()}
              disabled={screenSharePending || (!sharing && !screenShareSupported)}
              aria-label={
                screenSharePending
                  ? 'Abrindo seletor de tela'
                  : sharing
                    ? 'Parar compartilhamento'
                    : screenShareSupported
                      ? 'Compartilhar tela'
                      : 'Compartilhamento de tela indisponível neste navegador'
              }
              aria-pressed={sharing}
              aria-busy={screenSharePending}
              data-label={
                screenSharePending
                  ? 'Abrindo…'
                  : sharing
                    ? 'Parar tela'
                    : screenShareSupported
                      ? 'Compartilhar'
                      : 'Indisponível'
              }
              title={!sharing && !screenShareSupported ? 'Este navegador não permite compartilhar a tela' : undefined}
            >
              <Icon name="screen" />
            </button>
            <button
              className={`dock-chevron ${screenMenuOpen ? 'is-on' : ''}`}
              type="button"
              onClick={() => {
                if (screenMenuOpen) dismissDockSheet();
                else {
                  setScreenMenuOpen(true);
                  setAudioMenuOpen(false);
                  setMoreMenuOpen(false);
                  setLeaveMenuOpen(false);
                }
              }}
              aria-expanded={screenMenuOpen}
              aria-label="Configurações da tela"
              data-label="Ajustes da tela"
            >
              <Icon name="chevronDown" />
            </button>
          </div>
          {!phone && screenPopover}
        </div>
      )}

      {(phone || effectiveFullscreen) && (
        <button
          className={`dock-chat-button ${activeChat ? 'is-on' : ''}`}
          type="button"
          onClick={toggleChatSidebar}
          aria-label={
            activeChat
              ? 'Fechar chat'
              : unreadMessages
                ? `Abrir chat, ${unreadMessages} mensagem${unreadMessages === 1 ? '' : 's'} não lida${unreadMessages === 1 ? '' : 's'}`
                : 'Abrir chat'
          }
          aria-expanded={activeChat}
          data-label="Chat"
        >
          <Icon name="chat" />
          <span className="chat-unread-badge t-badge" data-open={unreadMessages > 0 ? 'true' : 'false'} aria-hidden="true">
            <span className="t-badge-dot">{unreadMessages === 99 ? '99+' : unreadMessages}</span>
          </span>
        </button>
      )}

      <div className="dock-anchor">
        <button
          className={moreMenuOpen ? 'is-on' : ''}
          type="button"
          onClick={() => {
            if (moreMenuOpen) dismissDockSheet();
            else {
              setMoreMenuOpen(true);
              setAudioMenuOpen(false);
              setScreenMenuOpen(false);
              setLeaveMenuOpen(false);
            }
          }}
          aria-expanded={moreMenuOpen}
          aria-label="Mais opções"
          data-label="Mais"
        >
          <Icon name="more" />
        </button>
        {!phone && morePopover}
      </div>

      <span className="dock-divider" />

      <div className="dock-anchor is-end-anchor">
        <button
          className="hangup"
          type="button"
          onClick={() => {
            if (leaveMenuOpen) dismissDockSheet();
            else {
              setLeaveMenuOpen(true);
              setAudioMenuOpen(false);
              setScreenMenuOpen(false);
              setMoreMenuOpen(false);
            }
          }}
          aria-expanded={leaveMenuOpen}
          aria-label="Opções para sair da chamada"
          data-label="Sair"
        >
          <Icon name="hangup" />
        </button>
        {!phone && exitPopover}
      </div>
    </div>
  ) : null;

  const screenTiles = sharingParticipants.flatMap(participant => {
    const stream = participant.id === selfId ? localScreen : peersRef.current.get(participant.id)?.screenStream;
    return stream && hasRenderableVideo(stream) ? [{ participant, stream, local: participant.id === selfId }] : [];
  });
  const focusedScreen = focusedScreenId ? screenTiles.find(tile => tile.participant.id === focusedScreenId) : undefined;

  const stageMainArea = !session ? (
    <LobbyStage
      joinValue={joinValue}
      joinEntryError={joinEntryError}
      invalidEntryMessage={INVALID_ROOM_ENTRY_ERROR}
      joinInputShellRef={joinInputShellRef}
      hasSavedOwnerSession={Boolean(savedOwnerSession)}
      savedRoomLabel={savedOwnerSession?.joinCode || undefined}
      signedIn={Boolean(authUserId)}
      activeResolution={activeResolution}
      activeFps={activeFps}
      adaptiveBitrate={adaptiveBitrate}
      bitrateLabel={formatBitrate(effectiveBitrateMbps)}
      showWindowsDownload={showWindowsDownload}
      showAndroidDownload={showAndroidDownload}
      windowsInstallerUrl={WINDOWS_INSTALLER_URL}
      androidApkUrl={ANDROID_APK_URL}
      phone={phone}
      onJoinValueChange={value => {
        setJoinValue(value);
        joinInputShellRef.current?.classList.remove('is-shaking');
        if (error) setError('');
      }}
      onJoinSubmit={joinRoom}
      onCreateRoom={() => void createRoom()}
      onResumeOwnerSession={() => {
        if (!savedOwnerSession) return;
        resumeSavedRoom(savedOwnerSession);
      }}
      onOpenVideoSettings={() => openSettings('video')}
      onOpenAuth={handleOpenAuth}
    />
  ) : (
    <div className={`stage-call-shell ${screenTiles.length ? 'has-screens' : ''}`}>
      <div className="stage-body">
        {screenTiles.length ? (
          <>
            <div className="stage-screens-wrap">
              {sharing && (
                <div
                  className={`sl-screen-delivery-chip is-${screenDeliveryInfo.status}`}
                  role="status"
                >
                  <span className="sl-screen-delivery-dot" aria-hidden="true" />
                  <span>
                    {screenDeliveryInfo.status === 'idle'
                      ? 'Captura local ativa'
                      : `${screenDeliveryInfo.summaryLabel} · recepção não verificada`}
                  </span>
                </div>
              )}
              {focusedScreen && screenTiles.length > 1 ? (
                <div className="unified-screen-focus-layout">
                  <div className="unified-screen-focus-main">
                    <ScreenTile
                      tileId={focusedScreen.participant.id}
                      stream={focusedScreen.stream}
                      name={focusedScreen.participant.name}
                      local={focusedScreen.local}
                      focused
                      focusable
                      onFocus={setFocusedScreenId}
                    />
                  </div>
                  <aside className="unified-screen-strip" aria-label="Outras telas compartilhadas">
                    <header>
                      <span>Outras telas</span>
                      <button type="button" onClick={() => setFocusedScreenId(null)}>
                        <Icon name="grid" />
                        Ver todas
                      </button>
                    </header>
                    {screenTiles
                      .filter(tile => tile.participant.id !== focusedScreen.participant.id)
                      .map(tile => (
                        <ScreenTile
                          key={tile.participant.id}
                          tileId={tile.participant.id}
                          stream={tile.stream}
                          name={tile.participant.name}
                          local={tile.local}
                          thumbnail
                          focusable
                          onFocus={setFocusedScreenId}
                        />
                      ))}
                  </aside>
                </div>
              ) : (
                <div className={`unified-screens-grid count-${screenTiles.length}`}>
                  {screenTiles.map(tile => (
                    <ScreenTile
                      key={tile.participant.id}
                      tileId={tile.participant.id}
                      stream={tile.stream}
                      name={tile.participant.name}
                      local={tile.local}
                      focusable={screenTiles.length > 1}
                      onFocus={setFocusedScreenId}
                    />
                  ))}
                </div>
              )}
            </div>

            {!effectiveFullscreen && mode === 'connected' && (
              <div className="participant-rail" aria-label="Participantes na chamada">
                {connectedParticipants.map(participant => (
                  <div key={participant.id} className={speakingIds.has(participant.id) ? 'is-speaking' : ''}>
                    <Avatar
                      avatar={participant.avatar}
                      name={participant.name}
                      speaking={speakingIds.has(participant.id)}
                      leader={participant.id === leaderId}
                      size="xs"
                    />
                    <span>
                      <strong>{participant.name}</strong>
                    </span>
                    <span
                      className={`rail-mic-dot ${participant.microphoneEnabled ? 'is-live' : ''}`}
                      aria-hidden="true"
                    >
                      <Icon name={participant.microphoneEnabled ? 'microphone' : 'microphoneOff'} />
                    </span>
                  </div>
                ))}
              </div>
            )}
          </>
        ) : mode === 'connected' && connectedParticipants.length ? (
          <div className="stage-voice-stage">
            <div className={`stage-voice-grid count-${Math.min(connectedParticipants.length, 4)}`}>
              {connectedParticipants.map(participant => {
                const isSelf = participant.id === selfId;
                const isSpeaking = speakingIds.has(participant.id);
                return (
                  <article
                    className={`stage-participant-card ${isSpeaking ? 'is-speaking' : ''}`}
                    key={participant.id}
                  >
                    <Avatar
                      avatar={participant.avatar}
                      name={participant.name}
                      speaking={isSpeaking}
                      leader={participant.id === leaderId}
                      size="large"
                    />
                    <div className="stage-participant-copy">
                      <strong>
                        {participant.name}
                        {isSelf && participant.name.trim().toLowerCase() !== 'você' ? ' · você' : ''}
                      </strong>
                      <small>{participant.status}</small>
                    </div>
                    <span
                      className={`stage-card-mic ${participant.microphoneEnabled ? 'is-live' : ''}`}
                      title={participant.microphoneEnabled ? 'Microfone ativo' : 'Microfone silenciado'}
                    >
                      <Icon name={participant.microphoneEnabled ? 'microphone' : 'microphoneOff'} />
                    </span>
                  </article>
                );
              })}
            </div>
            {connectedParticipants.length === 1 && (
              <div className="stage-alone-prompt">
                <span role="status">{invitedFriendIds.size
                  ? 'Convite enviado. Aguardando resposta…'
                  : `Aguardando outras pessoas entrarem na sala ${roomLabel}`}</span>
                <button
                  type="button"
                  className="secondary-action stage-alone-copy"
                  onClick={() => void copyValue('link')}
                >
                  <MotionIcon active={copied === 'link'} activeIcon="check" inactiveIcon="link" />
                  <MotionText value={copied === 'link' ? 'Link copiado' : 'Copiar link de convite'} enabled={animationsEnabled} />
                </button>
              </div>
            )}
          </div>
        ) : (
          <div className="stage-status-view">
            <div className="stage-brand-tile" aria-hidden="true">
              <BrandMark />
            </div>
            <h1>
              <MotionText
                value={mode === 'connecting' ? 'Entrando na chamada' : 'Sala indisponível'}
                enabled={animationsEnabled}
              />
            </h1>
            <p>
              <MotionText
                value={
                  mode === 'connecting'
                    ? 'Conectando à sala e preparando o áudio P2P…'
                    : error || 'Não foi possível manter a conexão com esta sala.'
                }
                enabled={animationsEnabled}
              />
            </p>
            {mode === 'error' && (
              <button className="primary-action" type="button" onClick={leaveRoom}>
                Voltar ao início
              </button>
            )}
          </div>
        )}
      </div>

      {effectiveFullscreen && (
        <button className="fullscreen-exit-button" type="button" onClick={() => void exitFullscreen()} aria-label="Sair da tela cheia">
          <Icon name="compress" />
          <span>Sair da tela cheia</span>
        </button>
      )}

      {effectiveFullscreen && !fullscreenControlsVisible && (
        <button
          className="fullscreen-reveal-button"
          type="button"
          onClick={event => {
            event.stopPropagation();
            revealFullscreenControls();
            if (event.detail === 0) {
              window.requestAnimationFrame(() => {
                stageRef.current?.querySelector<HTMLButtonElement>('.fullscreen-exit-button')?.focus();
              });
            }
          }}
        >
          Mostrar controles
        </button>
      )}

      {callDock && <div className="stage-dock-slot">{callDock}</div>}
      {effectiveFullscreen && phone && dockSheetOpen && (
        <div ref={mobileSheetRef} className="mobile-sheet-layer">
          <button className="mobile-sheet-backdrop" type="button" tabIndex={-1} aria-label="Fechar painel" onClick={() => dismissDockSheet()} />
          <div className="mobile-sheet-host">{dockPopovers}</div>
        </div>
      )}
    </div>
  );

  const mobileDockSheetLayer = dockSheetOpen ? (
    <div ref={mobileSheetRef} className="mobile-sheet-layer">
      <button className="mobile-sheet-backdrop" type="button" tabIndex={-1} aria-label="Fechar painel" onClick={() => dismissDockSheet()} />
      <div className="mobile-sheet-host">{dockPopovers}</div>
    </div>
  ) : null;

  const drawerVisible = drawerTab !== null;
  const drawerHeadingTitle = drawerTab === 'chat' ? 'Chat' : drawerTab === 'room' ? 'Sala' : 'Amigos';

  const handleOrderedSidebarItemsChange = useCallback((items: MergedConversationItem[]) => {
    orderedSidebarItemsRef.current = items;
  }, []);

  useEffect(() => {
    if (phone) return undefined;
    const handleGlobalKeyDown = (event: KeyboardEvent) => {
      const anyModalOpen = Boolean(
        settingsOpen ||
        onboardingOpen ||
        qrOpen ||
        desktopDisplayPickerOpen ||
        shortcutsOpen ||
        document.querySelector('[role="dialog"][aria-modal="true"]:not([inert])')
      );
      const action = resolveDesktopShortcutAction(
        event.target as EventTarget & { tagName?: string; isContentEditable?: boolean; getAttribute?: (name: string) => string | null },
        event,
        {
          phone,
          modalOpen: anyModalOpen,
          shortcutsOpen,
          inDmView: activeViewRef.current === 'dm' && Boolean(activeDmIdRef.current)
        }
      );
      if (!action) return;

      event.preventDefault();
      if (action === 'toggle-help') {
        setShortcutsOpen(open => !open);
        return;
      }
      if (action === 'focus-sidebar-search') {
        if (activeViewRef.current === 'room' && sessionRef.current) {
          setSidebarOpenInRoom(true);
        }
        setSidebarSearchFocusTrigger(c => c + 1);
        return;
      }
      if (action === 'open-dm-search') {
        setDmSearchTrigger(c => c + 1);
        return;
      }
      if (action === 'focus-composer') {
        setDmComposerFocusTrigger(c => c + 1);
        return;
      }
      if (action === 'prev-conversation' || action === 'next-conversation') {
        const items = orderedSidebarItemsRef.current;
        if (items.length === 0) return;
        const currentId = activeDmIdRef.current;
        const currentIdx = currentId ? items.findIndex(item => item.conversationId === currentId) : -1;
        let nextIdx: number;
        if (currentIdx < 0) {
          nextIdx = action === 'next-conversation' ? 0 : items.length - 1;
        } else {
          const delta = action === 'next-conversation' ? 1 : -1;
          nextIdx = (currentIdx + delta + items.length) % items.length;
        }
        const nextItem = items[nextIdx];
        if (nextItem) {
          handleSelectDm(nextItem);
        }
      }
    };
    window.addEventListener('keydown', handleGlobalKeyDown);
    return () => window.removeEventListener('keydown', handleGlobalKeyDown);
  }, [desktopDisplayPickerOpen, handleSelectDm, onboardingOpen, phone, qrOpen, settingsOpen, shortcutsOpen]);

  const effectiveView: ActiveAppView = activeView === 'room' && !session ? 'lobby' : activeView;
  const showSidebarInShell = effectiveView === 'room' ? sidebarOpenInRoom : true;

  return (
    <div
      ref={roomAppRef}
      className={`app room-app unified-room-app sl-shell view-${effectiveView} ${mobileCallsOpen ? 'is-mobile-calls-open' : ''} ${showSidebarInShell ? 'has-sidebar' : 'sidebar-hidden'} ${desktopApp ? 'is-electron-shell' : ''} ${mobile ? 'viewer-mode is-mobile-room' : ''} ${phone ? 'is-phone-room' : ''} ${drawerVisible ? 'is-drawer-open' : ''} ${activeChat ? 'is-chat-open' : ''} ${chatInputFocused ? 'is-chat-input-focused' : ''} ${emojiOpen ? 'is-emoji-open' : ''} ${drawerSheetOpen ? 'is-drawer-sheet-open' : ''} ${mobilePresentationOpen ? 'has-mobile-overlay' : ''} ${animationsEnabled ? '' : 'animations-disabled'}`}
    >
      {showSidebarInShell && (
        <MessagingSidebar
          activeView={effectiveView}
          activeDmId={activeDmId}
          signedIn={Boolean(authUserId)}
          cloudProfile={cloudProfile}
          profileName={profile.name}
          profileAvatar={profile.avatar}
          friends={friendsSnapshotWithAvatars.friends}
          incomingRequests={friendsSnapshot.incomingRequests}
          conversations={localConversations}
          peerActivities={peerActivities}
          mutedConversationIds={mutedConversationIds}
          inRoom={Boolean(session)}
          roomLabel={roomLabel}
          participantCount={connectedParticipants.length}
          hasUpdateBadge={hasDesktopUpdateBadge}
          speaking={speakingIds.has(selfId)}
          isLeader={Boolean(selfId && selfId === leaderId)}
          desktopApp={desktopApp}
          searchInputRef={sidebarSearchRef}
          onOrderedItemsChange={handleOrderedSidebarItemsChange}
          onSelectLobby={handleOpenLobby}
          onSelectDm={handleSelectDm}
          onJumpToRoom={() => {
            if (sessionRef.current) {
              setActiveView('room');
              setMobileCallsOpen(false);
            }
          }}
          onLeaveRoom={leaveRoom}
          onOpenAuth={handleOpenAuth}
          onOpenSettings={openSettings}
          onSendFriendRequest={handleSendFriendRequest}
          onAcceptRequest={handleAcceptFriendRequest}
          onRejectRequest={handleRemoveFriendship}
        />
      )}

      <div className="sl-main-area">
        {effectiveView === 'room' && session ? (
          <>
            <TopBar
              inCall
              desktopApp={desktopApp}
              phone={phone}
              roomLabel={roomLabel}
              hasJoinCode={Boolean(session.joinCode)}
              hasInviteToken={Boolean(session.invite.token)}
              copied={copied}
              connectionQuality={connectionQuality}
              connectionStatusLabel={connectionStatusLabel}
              signalingConnected={signalingConnected}
              mediaLatency={mediaLatency}
              latencyLabel={latencyLabel}
              packetLossLabel={packetLossLabel}
              connectedPeerCount={connectedPeerCount}
              turnAvailable={turnAvailable}
              participantCount={connectedParticipants.length}
              unreadMessages={unreadMessages}
              incomingFriendRequests={friendsSnapshot.incomingRequests.length}
              onlineFriendsCount={onlineFriendsCount}
              drawerTab={drawerTab}
              hasUpdateBadge={hasDesktopUpdateBadge}
              profileName={profile.name}
              profileAvatar={profile.avatar}
              speaking={speakingIds.has(selfId)}
              isLeader={Boolean(selfId && selfId === leaderId)}
              animationsEnabled={animationsEnabled}
              showSidebarToggle
              sidebarOpen={sidebarOpenInRoom}
              dmUnreadTotal={dmUnreadTotal}
              onToggleSidebar={() => setSidebarOpenInRoom(open => !open)}
              onCopy={kind => void copyValue(kind)}
              onOpenQr={() => setQrOpen(true)}
              onToggleDrawer={toggleDrawer}
              onOpenSettings={openSettings}
            />

            <main className="host-main app-workspace">
              <section
                ref={stageRef}
                className={`share-stage unified-room-stage ${sharingParticipants.length ? 'has-screens' : ''} ${effectiveFullscreen ? 'is-fullscreen' : ''} ${effectiveFullscreen && !fullscreenControlsVisible ? 'is-hud-hidden' : ''}`}
                onPointerDown={effectiveFullscreen ? handleStagePointerDown : undefined}
                onPointerMove={effectiveFullscreen ? handleStagePointerMove : undefined}
                onClick={effectiveFullscreen ? handleStageClick : undefined}
              >
                {stageMainArea}
              </section>

              <aside
                className={`app-drawer ${drawerVisible ? 'is-open' : 'is-closed'} ${drawerTab ? `tab-${drawerTab}` : ''}`}
                role={phone && drawerVisible ? 'dialog' : undefined}
                aria-modal={(phone && drawerVisible) || undefined}
                aria-label={drawerHeadingTitle}
                aria-hidden={!drawerVisible}
                inert={!drawerVisible}
                {...(drawerSheetOpen ? drawerSheetGesture : {})}
              >
                <header className="app-drawer-header">
                  {phone && session ? (
                    <div className="drawer-tab-bar" role="tablist" aria-label="Abas do painel lateral">
                      <button
                        type="button"
                        role="tab"
                        aria-selected={drawerTab === 'chat'}
                        className={drawerTab === 'chat' ? 'is-active' : ''}
                        onClick={() => {
                          chatStickToBottomRef.current = true;
                          setDrawerTab('chat');
                        }}
                      >
                        <span>Chat</span>
                        {unreadMessages > 0 && drawerTab !== 'chat' && (
                          <span className="drawer-tab-badge">{unreadMessages > 99 ? '99+' : unreadMessages}</span>
                        )}
                      </button>
                      <button
                        type="button"
                        role="tab"
                        aria-selected={drawerTab === 'room'}
                        className={drawerTab === 'room' ? 'is-active' : ''}
                        onClick={() => setDrawerTab('room')}
                      >
                        <span>Sala</span>
                        <span className="drawer-tab-count">{connectedParticipants.length}</span>
                      </button>
                      <button
                        type="button"
                        role="tab"
                        aria-selected={drawerTab === 'friends'}
                        className={drawerTab === 'friends' ? 'is-active' : ''}
                        onClick={() => setDrawerTab('friends')}
                      >
                        <span>Amigos</span>
                        {friendsSnapshot.incomingRequests.length > 0 && (
                          <span className="drawer-tab-badge is-alert">{friendsSnapshot.incomingRequests.length}</span>
                        )}
                      </button>
                    </div>
                  ) : (
                    <div className="drawer-single-title">
                      <strong>{drawerHeadingTitle}</strong>
                      <small>
                        {drawerTab === 'chat'
                          ? `Sala ${roomLabel}`
                          : drawerTab === 'room'
                            ? `${connectedParticipants.length} conectado${connectedParticipants.length === 1 ? '' : 's'}`
                            : authUserId
                              ? `${onlineFriendsCount} online`
                              : 'Convide em 1 clique'}
                      </small>
                    </div>
                  )}
                  <div className="drawer-header-actions">
                    {!phone && drawerTab === 'chat' && (
                      <div className="unified-chat-settings-anchor" ref={chatSettingsRef}>
                        <button
                          className={`drawer-header-icon-btn ${chatSettingsOpen ? 'is-open' : ''}`}
                          type="button"
                          aria-label="Personalizar aparência do chat"
                          aria-expanded={chatSettingsOpen}
                          title="Aparência do chat"
                          onClick={() => setChatSettingsOpen(open => !open)}
                        >
                          <Icon name="palette" />
                        </button>
                        {chatSettingsPresence.present && chatSettingsPopover}
                      </div>
                    )}
                    <button
                      className="drawer-close-btn"
                      type="button"
                      onClick={() => {
                        if (drawerSheetOpen) dismissDrawerSheet();
                        else {
                          setDrawerTab(null);
                          setChatSettingsOpen(false);
                          setEmojiOpen(false);
                        }
                      }}
                      aria-label="Recolher painel lateral"
                      title="Recolher painel"
                    >
                      <Icon name="close" />
                    </button>
                  </div>
                </header>

                <div className="app-drawer-content">
                  {drawerTab === 'chat' && chatPanel}
                  {drawerTab === 'room' && roomDrawerContent}
                  {drawerTab === 'friends' && friendsDrawerContent}
                </div>
              </aside>
            </main>
          </>
        ) : effectiveView === 'dm' && activeDmPeer ? (
          <DirectChatPane
            key={authUserId || ''}
            composerStore={dmComposerStore}
            conversationId={activeDmPeer.conversationId}
            peerUserId={activeDmPeer.peerUserId}
            peerName={activeDmPeer.name}
            peerHandle={activeDmPeer.handle}
            peerAvatar={activeDmPeer.avatar}
            peerOnline={activeDmPeer.online}
            peerActivity={peerActivities[activeDmPeer.peerUserId] ?? null}
            selfUserId={authUserId || ''}
            messages={activeDmMessages}
            historyStatus={activeDmHistoryStatus}
            historyError={activeDmHistoryError}
            hasOlder={activeDmHasOlder}
            loadingOlder={activeDmLoadingOlder}
            hasNewer={activeDmHasNewer}
            onLoadOlder={handleLoadOlderDmMessages}
            onJumpToLatest={handleJumpToLatestDmMessages}
            onJumpToMessage={handleJumpToDmMessage}
            onLatestVisibleMessage={handleLatestVisibleDmMessage}
            readBlocked={settingsOpen || shortcutsOpen || onboardingOpen || qrOpen || desktopDisplayPickerOpen}
            onMessagesRead={sendDirectMessageAck}
            preferredMicDeviceId={audioSettings.inputDeviceId}
            audioDevices={audioDevices}
            searchTrigger={dmSearchTrigger}
            composerFocusTrigger={dmComposerFocusTrigger}
            onRetryLoadHistory={handleRetryLoadDmHistory}
            clearingHistory={Boolean(currentDmScopeKey && clearingHistoryScopes.has(currentDmScopeKey))}
            clearingMedia={Boolean(currentDmScopeKey && clearingMediaScopes.has(currentDmScopeKey))}
            transferProgress={mediaTransferProgress}
            externalNotice={dmNotice && currentDmScopeKey && dmNotice.scopeKey === currentDmScopeKey ? dmNotice : null}
            inRoom={Boolean(session && mode === 'connected')}
            phone={phone}
            isMuted={mutedConversationIds.has(activeDmPeer.conversationId)}
            onBack={() => {
              setActiveView('lobby');
              setMobileCallsOpen(false);
            }}
            onCallPeer={peerId => void handleInviteFriend(peerId)}
            onSendMessage={handleSendDm}
            onSendAudio={handleSendAudio}
            onRetryMessage={handleRetryDm}
            onClearHistory={handleClearDm}
            onClearConversationMedia={handleClearDmMedia}
            onToggleMute={() => handleToggleMuteConversation(activeDmPeer.conversationId)}
            onToggleReaction={handleToggleDmReaction}
            onDeleteMessage={handleDeleteDmMessage}
            onRequestMedia={handleRequestMissingMedia}
            onActivityChange={handleDmActivityChange}
          />
        ) : !mobileCallsOpen ? (
          <main className="sl-home-conversations" aria-labelledby="sl-home-conversations-heading">
            <Icon name="chat" />
            <h1 id="sl-home-conversations-heading">Conversas</h1>
            <p>{authUserId ? 'Selecione uma conversa na lista.' : 'Entre na sua conta para conversar com amigos.'}</p>
          </main>
        ) : (
          <main className="sl-lobby-pane">
            <LobbyStage
              desktopActions={desktopApp && !phone}
              joinValue={joinValue}
              joinEntryError={joinEntryError}
              invalidEntryMessage={INVALID_ROOM_ENTRY_ERROR}
              joinInputShellRef={joinInputShellRef}
              hasSavedOwnerSession={Boolean(savedOwnerSession)}
              savedRoomLabel={savedOwnerSession?.joinCode || undefined}
              signedIn={Boolean(authUserId)}
              activeResolution={activeResolution}
              activeFps={activeFps}
              adaptiveBitrate={adaptiveBitrate}
              bitrateLabel={formatBitrate(effectiveBitrateMbps)}
              showWindowsDownload={showWindowsDownload}
              showAndroidDownload={showAndroidDownload}
              windowsInstallerUrl={WINDOWS_INSTALLER_URL}
              androidApkUrl={ANDROID_APK_URL}
              phone={phone}
              onJoinValueChange={value => {
                setJoinValue(value);
                joinInputShellRef.current?.classList.remove('is-shaking');
                if (error) setError('');
              }}
              onJoinSubmit={joinRoom}
              onCreateRoom={() => void createRoom()}
              onResumeOwnerSession={() => {
                if (!savedOwnerSession) return;
                resumeSavedRoom(savedOwnerSession);
              }}
              onOpenVideoSettings={() => openSettings('video')}
              onOpenAuth={handleOpenAuth}
            />
          </main>
        )}
      </div>

      {effectiveView !== 'room' && (
        <HomeNavigation
          activeSection={effectiveView === 'lobby' && mobileCallsOpen ? 'calls' : 'conversations'}
          unreadCount={dmUnreadTotal}
          onConversations={handleOpenConversations}
          onCalls={handleOpenLobby}
        />
      )}

      {phone && (drawerSheetOpen || chatSettingsOpen) && (
        <button
          className="mobile-overlay-backdrop"
          type="button"
          tabIndex={-1}
          aria-label="Fechar painel"
          onClick={() => {
            if (chatSettingsOpen) dismissChatSettingsSheet();
            else dismissDrawerSheet();
          }}
        />
      )}
      {phone && chatSettingsOpen && chatSettingsPopover}
      {!effectiveFullscreen && mobileDockSheetLayer}

      {settingsPresence.present && (
        <SettingsModal
          open={settingsOpen}
          className={settingsPresence.className}
          activeTab={settingsTab}
          onTabChange={setSettingsTab}
          onClose={closeSettings}
          profileAvatar={profile.avatar}
          profileName={profile.name}
          profileNameDraft={profileNameDraft}
          profileStatusDraft={profileStatusDraft}
          profileSaveState={profileSaveState}
          avatarUploading={avatarUploading}
          onProfileNameChange={value => {
            profileEditRevisionRef.current += 1;
            profileNameDraftRef.current = value;
            setProfileNameDraft(value);
          }}
          onProfileNameCommit={commitProfileName}
          onProfileNameReset={() => {
            profileNameDraftRef.current = profileRef.current.name;
            setProfileNameDraft(profileRef.current.name);
          }}
          onProfileStatusChange={value => {
            profileEditRevisionRef.current += 1;
            profileStatusDraftRef.current = value;
            setProfileStatusDraft(value);
          }}
          onProfileStatusCommit={commitProfileStatus}
          onProfileStatusReset={() => {
            profileStatusDraftRef.current = profileRef.current.status;
            setProfileStatusDraft(profileRef.current.status);
          }}
          onUploadAvatar={event => void uploadAvatar(event)}
          onRemoveCustomAvatar={removeCustomAvatar}
          onSelectPresetAvatar={avatarId => updateProfile({ avatar: avatarId })}
          signedIn={Boolean(authUserId)}
          cloudProfile={cloudProfile}
          authBusy={authBusy}
          authError={authError}
          authNotice={authNotice}
          copiedUsername={copiedUsername}
          onSignIn={handleAccountSignIn}
          onSignUp={handleAccountSignUp}
          onSignOut={handleAccountSignOut}
          onCopyUsername={handleCopyOwnUsername}
          audioDevices={audioDevices}
          inputDeviceId={audioSettings.inputDeviceId}
          outputDeviceId={audioSettings.outputDeviceId}
          inputVolume={audioSettings.inputVolume}
          outputVolume={audioSettings.outputVolume}
          onChangeInputDevice={changeInputDevice}
          onChangeOutputDevice={changeOutputDevice}
          onChangeInputVolume={changeInputVolume}
          onChangeOutputVolume={changeOutputVolume}
          interfaceSoundsEnabled={interfaceSoundsEnabled}
          interfaceSoundFeedback={interfaceSoundFeedback}
          onToggleInterfaceSounds={toggleInterfaceSounds}
          onTestInterfaceSound={() => void testInterfaceSound()}
          voiceSettingKeys={VOICE_SETTING_KEYS}
          voiceSettingDetails={VOICE_SETTING_DETAILS}
          voiceSettings={audioSettings}
          voiceSettingSupport={voiceSettingSupport}
          voiceSettingPending={voiceSettingPending}
          verifiedVoiceSettings={verifiedVoiceSettings}
          voiceSettingFeedback={voiceSettingFeedback}
          microphoneEnabled={microphoneEnabled}
          onChangeVoiceSetting={key => void changeVoiceSetting(key)}
          inSession={Boolean(session)}
          automaticQuality={automaticQuality}
          activeResolution={activeResolution}
          activeFps={activeFps}
          resolution={resolution}
          fps={fps}
          resolutions={RESOLUTIONS}
          frameRates={FRAME_RATES}
          maxParticipants={maxParticipants}
          participantLimits={PARTICIPANT_LIMITS}
          adaptiveBitrate={adaptiveBitrate}
          bitrateMbps={bitrateMbps}
          effectiveBitrateLabel={formatBitrate(effectiveBitrateMbps)}
          manualBitrateLabel={formatBitrate(bitrateMbps)}
          onChangeAutomaticQuality={changeAutomaticQuality}
          onChangeResolution={value => {
            automaticQualityRef.current = false;
            setAutomaticQuality(false);
            void applyVideoProfile(value, fpsRef.current);
          }}
          onChangeFps={value => {
            automaticQualityRef.current = false;
            setAutomaticQuality(false);
            void applyVideoProfile(resolutionRef.current, value);
          }}
          onChangeMaxParticipants={setMaxParticipants}
          onChangeAdaptiveBitrate={changeAdaptiveBitrate}
          onChangeBitrate={changeBitrate}
          animationsEnabled={animationsEnabled}
          onToggleAnimations={() => setAnimationsEnabled(enabled => !enabled)}
          chatAppearance={chatAppearance}
          onChangeChatAppearance={next => setChatAppearance(current => ({ ...current, ...next }))}
          onResetChatAppearance={() => setChatAppearance(DEFAULT_CHAT_APPEARANCE)}
          onReopenOnboarding={reopenOnboarding}
          onOpenShortcuts={!phone ? () => setShortcutsOpen(true) : undefined}
          desktopApp={desktopApp}
          desktopUpdate={desktopUpdate}
          onCheckForDesktopUpdate={() => void checkForDesktopUpdate()}
          onDownloadDesktopUpdate={() => void downloadDesktopUpdate()}
          onInstallDesktopUpdate={() => void installDesktopUpdate()}
          onLocalStorageChanged={handleLocalStorageChanged}
        />
      )}

      {desktopDisplayPickerPresence.present && (
        <div
          className={`desktop-display-picker-backdrop motion-overlay ${desktopDisplayPickerPresence.className}`}
          inert={!desktopDisplayPickerOpen}
          role="presentation"
          onPointerDown={event => {
            if (event.target === event.currentTarget) void cancelDesktopDisplayPicker();
          }}
        >
          <section
            ref={desktopDisplayDialogRef}
            className={`desktop-display-picker t-modal ${desktopDisplayPickerPresence.className}`}
            inert={!desktopDisplayPickerOpen}
            role="dialog"
            aria-modal={desktopDisplayPickerOpen || undefined}
            aria-labelledby="desktop-display-picker-title"
            aria-describedby="desktop-display-picker-description"
          >
            <header className="desktop-display-picker-header">
              <span className="desktop-display-picker-icon" aria-hidden="true">
                <Icon name="screen" />
              </span>
              <div className="desktop-display-picker-heading">
                <h2 id="desktop-display-picker-title">Compartilhar tela</h2>
                <p id="desktop-display-picker-description">Escolha uma tela ou janela.</p>
              </div>
              <button
                type="button"
                onClick={() => void cancelDesktopDisplayPicker()}
                aria-label="Cancelar compartilhamento"
              >
                <Icon name="close" />
              </button>
            </header>
            <nav className="desktop-display-picker-tabs" aria-label="Tipo de fonte">
              <button
                className={desktopDisplayFilter === 'screen' ? 'is-active' : ''}
                type="button"
                aria-pressed={desktopDisplayFilter === 'screen'}
                disabled={!desktopScreenSourceCount}
                onClick={() => setDesktopDisplayFilter('screen')}
              >
                Telas <span>{desktopScreenSourceCount}</span>
              </button>
              <button
                className={desktopDisplayFilter === 'window' ? 'is-active' : ''}
                type="button"
                aria-pressed={desktopDisplayFilter === 'window'}
                disabled={!desktopWindowSourceCount}
                onClick={() => setDesktopDisplayFilter('window')}
              >
                Janelas <span>{desktopWindowSourceCount}</span>
              </button>
            </nav>
            <div className="desktop-display-picker-scroll">
              {visibleDesktopDisplaySources.length ? (
                <div className="desktop-display-source-grid">
                  {visibleDesktopDisplaySources.map(source => (
                    <button
                      className="desktop-display-source"
                      type="button"
                      key={source.id}
                      disabled={desktopDisplaySelectionPending}
                      onClick={() => void chooseDesktopDisplaySource(source.id)}
                    >
                      {source.thumbnail ? (
                        <img className="desktop-display-source-thumbnail" src={source.thumbnail} alt="" draggable={false} />
                      ) : (
                        <span className="desktop-display-source-placeholder">
                          <Icon name="screen" />
                        </span>
                      )}
                      <span className="desktop-display-source-label">
                        {source.appIcon && <img src={source.appIcon} alt="" draggable={false} />}
                        <span>{source.name}</span>
                      </span>
                    </button>
                  ))}
                </div>
              ) : (
                <p className="desktop-display-picker-empty">Nenhuma fonte disponível nesta categoria.</p>
              )}
            </div>
            <footer className="desktop-display-picker-footer">
              <span className={desktopSystemAudioAvailable ? 'has-audio' : ''}>
                <i aria-hidden="true" />
                {desktopSystemAudioAvailable
                  ? 'Áudio do sistema incluído quando disponível'
                  : 'Somente o vídeo da fonte será enviado'}
              </span>
              <button type="button" onClick={() => void cancelDesktopDisplayPicker()}>
                Cancelar
              </button>
            </footer>
          </section>
        </div>
      )}

      {(phone ? qrOpen : qrPresence.present) && (
        <div
          className={`modal-backdrop sl-qr-backdrop ${phone ? '' : `motion-overlay ${qrPresence.className}`}`}
          inert={!qrOpen}
          role="presentation"
          onPointerDown={event => {
            if (event.target === event.currentTarget) dismissQrSheet();
          }}
        >
          <section
            ref={qrDialogRef}
            className={`qr-modal ${phone ? '' : `t-modal ${qrPresence.className}`}`}
            inert={!qrOpen}
            role="dialog"
            aria-modal={qrOpen || undefined}
            tabIndex={-1}
            aria-labelledby="room-qr-title"
            {...qrSheetGesture}
          >
            <span className="eyebrow">Sala {roomLabel}</span>
            <h2 id="room-qr-title">Entrar pelo QR Code</h2>
            <p>Aponte a câmera do celular para abrir o convite completo.</p>
            {qrCode ? <img src={qrCode} alt={`QR Code da sala ${roomLabel}`} /> : <div className="qr-loading">Gerando QR Code…</div>}
            <button type="button" onClick={() => dismissQrSheet()}>
              Fechar
            </button>
          </section>
        </div>
      )}

      {updatePresence.present && desktopUpdate && (
        <aside className={`desktop-update-card t-toast ${updatePresence.className} is-${desktopUpdate.status}`} role="status" aria-live="polite">
          <div className="desktop-update-icon">
            <Icon name={desktopUpdate.status === 'downloaded' ? 'check' : desktopUpdate.status === 'downloading' ? 'download' : 'refresh'} />
          </div>
          <div className="desktop-update-copy">
            <span>Atualização</span>
            <strong>
              {desktopUpdate.status === 'available'
                ? `Versão ${desktopUpdate.version} disponível`
                : desktopUpdate.status === 'downloading'
                  ? `Baixando ${desktopUpdate.version || 'atualização'}`
                  : desktopUpdate.status === 'downloaded'
                    ? 'Pronta para instalar'
                    : desktopUpdate.status === 'checking'
                      ? 'Buscando atualizações'
                      : desktopUpdate.status === 'installing'
                        ? 'Instalando atualização'
                      : desktopUpdate.status === 'current'
                        ? 'ScreenLink atualizado'
                        : desktopUpdate.status === 'portable'
                          ? 'Atualização manual'
                          : desktopUpdate.status === 'development'
                            ? 'Disponível no aplicativo instalado'
                            : desktopUpdate.status === 'unsupported'
                              ? 'Atualizador indisponível neste sistema'
                              : 'Não foi possível atualizar'}
            </strong>
            <small>{desktopUpdate.message}</small>
            {desktopUpdate.status === 'downloading' && (
              <div className="desktop-update-progress" aria-label={`${desktopUpdate.percent ?? 0}% baixado`}>
                <i style={{ width: `${desktopUpdate.percent ?? 0}%` }} />
              </div>
            )}
            <div className="desktop-update-actions">
              {desktopUpdate.status === 'available' && (
                <button className="is-primary" type="button" onClick={() => void downloadDesktopUpdate()}>
                  <Icon name="download" />
                  {desktopUpdate.canAutoUpdate ? 'Baixar agora' : 'Ver nova versão portátil'}
                </button>
              )}
              {desktopUpdate.status === 'downloaded' && (
                <button className="is-primary" type="button" onClick={() => void installDesktopUpdate()}>
                  <Icon name="refresh" />
                  Reiniciar e atualizar
                </button>
              )}
              {desktopUpdate.status === 'error' && (
                <button type="button" onClick={() => void checkForDesktopUpdate()}>
                  <Icon name="refresh" />
                  Tentar novamente
                </button>
              )}
              {desktopUpdate.status !== 'downloading' && desktopUpdate.status !== 'installing' && (
                <button type="button" onClick={() => setDismissedUpdateVersion(desktopUpdate.version || desktopUpdate.status)}>
                  {desktopUpdate.status === 'available' || desktopUpdate.status === 'downloaded' ? 'Agora não' : 'Fechar'}
                </button>
              )}
            </div>
          </div>
        </aside>
      )}

      {onboardingPresence.present && (
        <Suspense fallback={null}>
          <OnboardingDialog
            desktopActions={desktopApp && !phone}
            open={onboardingOpen}
            className={onboardingPresence.className}
            step={onboardingStep}
            onStepChange={setOnboardingStep}
            onFinish={finishOnboarding}
          />
        </Suspense>
      )}

      {shortcutsPresence.present && (
        <KeyboardShortcutsDialog
          open={shortcutsOpen && !phone}
          motionClass={shortcutsPresence.className}
          onClose={closeShortcuts}
        />
      )}

      {visibleIncomingInvite && (
        <IncomingInviteBanner
          invite={visibleIncomingInvite}
          onAccept={inv => void handleAcceptIncomingInvite(inv)}
          onDecline={handleDeclineIncomingInvite}
        />
      )}

      {callErrorPresence.present && (
        <aside className={`call-error motion-call-error ${callErrorPresence.className}`} role="alert" aria-live="assertive">
          <Icon name="warning" />
          <span>{callErrorTextRef.current}</span>
          <div>
            {connectionRetryAvailable && (
              <button type="button" onClick={retryConnection}>
                <Icon name="refresh" />
                Tentar novamente
              </button>
            )}
            {session && (connectionRetryAvailable || mode === 'error') && (
              <button type="button" onClick={leaveRoom}>
                Sair
              </button>
            )}
            <button className="call-error-dismiss" type="button" onClick={() => setError('')} aria-label="Fechar aviso">
              <Icon name="close" />
            </button>
          </div>
        </aside>
      )}
    </div>
  );
}
