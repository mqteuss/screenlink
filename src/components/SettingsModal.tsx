import { SelectionInk } from './SelectionInk';
import { PasswordField } from './PasswordField';
import { memo, useCallback, useEffect, useRef, useState, type CSSProperties, type ChangeEvent, type FormEvent } from 'react';
import { TrayResidenceControl } from './TrayResidenceControl';
import { IncomingAlertsControl } from './IncomingAlertsControl';
import { AVATARS, Avatar } from './Avatar';
import { Icon, type IconName } from './Icons';
import { InlineDeviceSelector, MotionSwitch, SegmentedSelector } from './UiControls';
import { normalizeUsername, type CloudProfile } from '../supabaseClient';
import { MAX_BITRATE_MBPS, MIN_BITRATE_MBPS, type FrameRate, type Resolution } from '../screenNetworkControl';
import { profileStorageKind, type DesktopUpdateState } from '../profileStore';
import {
  clearAllLocalMedia,
  clearAllLocalMessages,
  clearConversation,
  clearLocalConversationMedia,
  getLocalStorageStats,
  localStorageBackendKind,
  openLocalStorageFolder,
  type LocalStorageStats
} from '../localMessageStore';

export type SettingsTab = 'profile' | 'audio' | 'video' | 'storage' | 'interface';
export type VoiceSettingKey = 'echoCancellation' | 'noiseSuppression' | 'autoGainControl';

function formatBytes(bytes: number): string {
  const safe = Math.max(0, Number(bytes) || 0);
  if (safe < 1024) return `${Math.round(safe)} B`;
  if (safe < 1024 * 1024) {
    const kb = safe / 1024;
    return `${kb < 10 ? kb.toFixed(1) : Math.round(kb)} KB`;
  }
  if (safe < 1024 * 1024 * 1024) {
    return `${(safe / (1024 * 1024)).toFixed(1)} MB`;
  }
  return `${(safe / (1024 * 1024 * 1024)).toFixed(2)} GB`;
}

function segmentPercent(part: number, total: number): number {
  if (part <= 0 || total <= 0) return 0;
  return Math.max(2, (part / total) * 100);
}

export interface SettingsModalProps {
  open: boolean;
  className: string;
  activeTab: SettingsTab;
  onTabChange: (tab: SettingsTab) => void;
  onClose: () => void;

  // Profile & Cloud Account
  profileAvatar: string;
  profileName: string;
  profileNameDraft: string;
  profileStatusDraft: string;
  profileSaveState: 'idle' | 'saving' | 'saved' | 'error';
  avatarUploading: boolean;
  onProfileNameChange: (value: string) => void;
  onProfileNameCommit: () => void;
  onProfileNameReset: () => void;
  onProfileStatusChange: (value: string) => void;
  onProfileStatusCommit: () => void;
  onProfileStatusReset: () => void;
  onUploadAvatar: (event: ChangeEvent<HTMLInputElement>) => void;
  onRemoveCustomAvatar: () => void;
  onSelectPresetAvatar: (avatarId: string) => void;
  signedIn: boolean;
  cloudProfile: CloudProfile | null;
  authBusy: boolean;
  authError: string;
  authNotice: string;
  copiedUsername: boolean;
  onSignIn: (email: string, password: string) => Promise<void>;
  onSignUp: (email: string, password: string, username: string) => Promise<void>;
  onSignOut: () => Promise<void>;
  onCopyUsername: (username: string) => void;

  // Audio & Voice
  audioDevices: MediaDeviceInfo[];
  inputDeviceId: string;
  outputDeviceId: string;
  inputVolume: number;
  outputVolume: number;
  onChangeInputDevice: (deviceId: string) => void;
  onChangeOutputDevice: (deviceId: string) => void;
  onChangeInputVolume: (value: number) => void;
  onChangeOutputVolume: (value: number) => void;
  interfaceSoundsEnabled: boolean;
  interfaceSoundFeedback: string;
  onToggleInterfaceSounds: () => void;
  onTestInterfaceSound: () => void;
  voiceSettingKeys: VoiceSettingKey[];
  voiceSettingDetails: Record<VoiceSettingKey, { label: string; description: string }>;
  voiceSettings: Record<VoiceSettingKey, boolean>;
  voiceSettingSupport: Record<VoiceSettingKey, boolean>;
  voiceSettingPending: VoiceSettingKey | null;
  verifiedVoiceSettings: Partial<Record<VoiceSettingKey, boolean>>;
  voiceSettingFeedback: string;
  microphoneEnabled: boolean;
  onChangeVoiceSetting: (key: VoiceSettingKey) => void;

  // Video & Transmission
  inSession: boolean;
  automaticQuality: boolean;
  activeResolution: Resolution;
  activeFps: FrameRate;
  resolution: Resolution;
  fps: FrameRate;
  resolutions: Resolution[];
  frameRates: FrameRate[];
  maxParticipants: number;
  participantLimits: number[];
  adaptiveBitrate: boolean;
  bitrateMbps: number;
  effectiveBitrateLabel: string;
  manualBitrateLabel: string;
  onChangeAutomaticQuality: (enabled: boolean) => void;
  onChangeResolution: (value: Resolution) => void;
  onChangeFps: (value: FrameRate) => void;
  onChangeMaxParticipants: (value: number) => void;
  onChangeAdaptiveBitrate: (enabled: boolean) => void;
  onChangeBitrate: (value: number) => void;

  // Interface & App
  animationsEnabled: boolean;
  onToggleAnimations: () => void;
  chatAppearance: { ownBubble: string; otherBubble: string; nameColor: string };
  onChangeChatAppearance: (next: Partial<{ ownBubble: string; otherBubble: string; nameColor: string }>) => void;
  onResetChatAppearance: () => void;
  onReopenOnboarding: () => void;
  onOpenShortcuts?: () => void;
  desktopApp: boolean;
  desktopUpdate: DesktopUpdateState | null;
  onCheckForDesktopUpdate: () => void;
  onDownloadDesktopUpdate: () => void;
  onInstallDesktopUpdate: () => void;

  // Local Storage Control
  onLocalStorageChanged?: () => void | Promise<void>;
}

const NAV_ITEMS: Array<{ id: SettingsTab; label: string; icon: IconName; subtitle: string }> = [
  { id: 'profile', label: 'Perfil e conta', icon: 'user', subtitle: 'Identidade local e conta de amigos' },
  { id: 'audio', label: 'Áudio e voz', icon: 'microphone', subtitle: 'Dispositivos, volumes e tratamento · salvo automaticamente' },
  { id: 'video', label: 'Vídeo e sala', icon: 'screen', subtitle: 'Qualidade de tela, FPS e bitrate · salvo automaticamente' },
  { id: 'storage', label: 'Armazenamento', icon: 'hardDrive', subtitle: 'Mensagens e mídias locais · SQLite' },
  { id: 'interface', label: 'Interface e app', icon: 'palette', subtitle: 'Aparência do chat, animações e atualizações' }
];

export const SettingsModal = memo(function SettingsModal(props: SettingsModalProps) {
  const { open, className, activeTab, onTabChange, onClose } = props;
  const dialogRef = useRef<HTMLElement>(null);
  const confirmTimerRef = useRef<number | null>(null);
  const [authTab, setAuthTab] = useState<'signin' | 'signup'>('signin');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [username, setUsername] = useState('');

  const [storageStats, setStorageStats] = useState<LocalStorageStats | null>(null);
  const [storageLoading, setStorageLoading] = useState(false);
  const [storageBusyKey, setStorageBusyKey] = useState<string | null>(null);
  const [storageFeedback, setStorageFeedback] = useState<{ kind: 'ok' | 'error'; text: string } | null>(null);
  const [confirmKey, setConfirmKey] = useState<string | null>(null);
  const [copiedPath, setCopiedPath] = useState(false);

  const storageBackend = localStorageBackendKind();
  const activeNav = NAV_ITEMS.find(item => item.id === activeTab) ?? NAV_ITEMS[0];
  const headerSubtitle =
    activeTab === 'storage' && storageBackend === 'indexeddb'
      ? 'Mensagens e mídias locais · IndexedDB'
      : activeNav.subtitle;

  const loadStorageStats = useCallback(async () => {
    setStorageLoading(true);
    try {
      const stats = await getLocalStorageStats();
      setStorageStats(stats);
    } catch {
      setStorageFeedback({ kind: 'error', text: 'Não foi possível ler o uso de armazenamento.' });
    } finally {
      setStorageLoading(false);
    }
  }, []);

  useEffect(() => {
    if (!open || activeTab !== 'storage') {
      setConfirmKey(null);
      return;
    }
    setStorageFeedback(null);
    void loadStorageStats();
  }, [activeTab, loadStorageStats, open]);

  useEffect(() => {
    if (!confirmKey) return;
    if (confirmTimerRef.current !== null) window.clearTimeout(confirmTimerRef.current);
    confirmTimerRef.current = window.setTimeout(() => {
      setConfirmKey(null);
      confirmTimerRef.current = null;
    }, 4500);
    return () => {
      if (confirmTimerRef.current !== null) {
        window.clearTimeout(confirmTimerRef.current);
        confirmTimerRef.current = null;
      }
    };
  }, [confirmKey]);

  const requestOrRunAction = useCallback(
    async (key: string, action: () => Promise<void>) => {
      if (confirmKey !== key) {
        setConfirmKey(key);
        setStorageFeedback(null);
        return;
      }
      setConfirmKey(null);
      setStorageBusyKey(key);
      setStorageFeedback(null);
      try {
        await action();
        await props.onLocalStorageChanged?.();
        await loadStorageStats();
      } catch {
        setStorageFeedback({ kind: 'error', text: 'Falha ao executar limpeza local.' });
      } finally {
        setStorageBusyKey(null);
      }
    },
    [confirmKey, loadStorageStats, props.onLocalStorageChanged]
  );

  const handleOpenFolder = useCallback(async (target: 'media' | 'db') => {
    setStorageFeedback(null);
    const result = await openLocalStorageFolder(target);
    if (!result.ok && result.error) {
      setStorageFeedback({ kind: 'error', text: result.error });
    }
  }, []);

  const handleCopyPath = useCallback(async (value: string) => {
    if (!value) return;
    try {
      await navigator.clipboard.writeText(value);
      setCopiedPath(true);
      window.setTimeout(() => setCopiedPath(false), 1800);
    } catch {
      setStorageFeedback({ kind: 'error', text: 'Não foi possível copiar o caminho.' });
    }
  }, []);

  useEffect(() => {
    if (!open) return;
    const previouslyFocused = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const frame = window.requestAnimationFrame(() => dialogRef.current?.focus({ preventScroll: true }));
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !event.defaultPrevented) {
        event.preventDefault();
        event.stopPropagation();
        onClose();
      }
    };
    document.addEventListener('keydown', onKeyDown);
    return () => {
      window.cancelAnimationFrame(frame);
      document.removeEventListener('keydown', onKeyDown);
      previouslyFocused?.focus({ preventScroll: true });
    };
  }, [onClose, open]);

  const handleAuthSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (authTab === 'signin') {
      await props.onSignIn(email, password);
    } else {
      await props.onSignUp(email, password, username);
    }
  };

  return (
    <div
      className={`modal-backdrop settings-modal-backdrop motion-overlay ${className}`}
      role="presentation"
      onPointerDown={event => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <section
        ref={dialogRef}
        className={`settings-modal t-modal ${className}`}
        role="dialog"
        aria-modal="true"
        aria-labelledby="settings-modal-title"
        tabIndex={-1}
      >
        <aside className="settings-modal-nav" aria-label="Categorias de configurações">
          <div className="settings-modal-nav-header">
            <h2 id="settings-modal-title">Configurações</h2>
            <button
              type="button"
              className="settings-mobile-close"
              onClick={onClose}
              aria-label="Fechar configurações"
            >
              <Icon name="close" />
            </button>
          </div>
          <div className="settings-nav-list sl-glass-selection" role="tablist" aria-orientation="vertical">
            <SelectionInk selection={activeTab} />
            {NAV_ITEMS.map(item => {
              const selected = item.id === activeTab;
              const showDot =
                item.id === 'interface' &&
                Boolean(
                  props.desktopApp &&
                    (props.desktopUpdate?.status === 'available' || props.desktopUpdate?.status === 'downloaded')
                );
              return (
                <button
                  key={item.id}
                  type="button"
                  role="tab"
                  aria-selected={selected}
                  className={`settings-nav-item ${selected ? 'is-active' : ''}`}
                  onClick={() => onTabChange(item.id)}
                >
                  <Icon name={item.icon} />
                  <span>{item.label}</span>
                  {showDot && <i className="settings-nav-dot" aria-hidden="true" />}
                </button>
              );
            })}
          </div>
        </aside>

        <div className="settings-modal-body" role="tabpanel" data-settings-tab={activeTab}>
          <header className="settings-content-header">
            <div>
              <h3 className="sl-settings-section-heading" key={activeTab}>{activeNav.label}</h3>
              <small>{headerSubtitle}</small>
            </div>
            <button
              type="button"
              className="settings-close-btn"
              onClick={onClose}
              aria-label="Fechar configurações"
            >
              <Icon name="close" />
            </button>
          </header>

          <div className="settings-content-scroll">
            {activeTab === 'profile' && (
              <div className="settings-stack">
                <section className="settings-group">
                  <div className="settings-group-header">
                    <strong>Como você aparece</strong>
                    <small>
                      {props.profileSaveState === 'saving'
                        ? 'Salvando…'
                        : props.profileSaveState === 'saved'
                          ? profileStorageKind() === 'sqlite'
                            ? 'Salvo localmente'
                            : 'Salvo neste navegador'
                          : props.profileSaveState === 'error'
                            ? 'Erro ao salvar'
                            : 'Armazenamento local'}
                    </small>
                  </div>

                  <div className="settings-profile-hero">
                    <Avatar avatar={props.profileAvatar} name={props.profileName} size="normal" />
                    <div className="settings-profile-photo-col">
                      <div className="settings-profile-photo-btns">
                        <label className="settings-btn-secondary profile-photo-upload">
                          {props.avatarUploading ? 'Preparando…' : 'Escolher foto'}
                          <input
                            type="file"
                            accept="image/*"
                            onChange={props.onUploadAvatar}
                            disabled={props.avatarUploading}
                          />
                        </label>
                        {props.profileAvatar.startsWith('data:image/') && (
                          <button
                            type="button"
                            className="settings-btn-ghost"
                            onClick={props.onRemoveCustomAvatar}
                          >
                            Remover
                          </button>
                        )}
                      </div>
                      <small className="settings-profile-photo-hint">
                        Foto salva apenas localmente · visível para amigos
                      </small>
                    </div>
                  </div>

                  <div className="settings-field-grid">
                    <label className="settings-field" htmlFor="settings-profile-name">
                      <span>Nome de exibição</span>
                      <input
                        id="settings-profile-name"
                        value={props.profileNameDraft}
                        onChange={event => props.onProfileNameChange(event.target.value)}
                        onBlur={props.onProfileNameCommit}
                        onKeyDown={event => {
                          if (event.key === 'Enter') event.currentTarget.blur();
                          if (event.key === 'Escape') {
                            event.preventDefault();
                            event.stopPropagation();
                            props.onProfileNameReset();
                            event.currentTarget.blur();
                          }
                        }}
                        maxLength={28}
                      />
                    </label>
                    <label className="settings-field" htmlFor="settings-profile-status">
                      <span>Mensagem de status</span>
                      <input
                        id="settings-profile-status"
                        value={props.profileStatusDraft}
                        onChange={event => props.onProfileStatusChange(event.target.value)}
                        onBlur={props.onProfileStatusCommit}
                        onKeyDown={event => {
                          if (event.key === 'Enter') event.currentTarget.blur();
                          if (event.key === 'Escape') {
                            event.preventDefault();
                            event.stopPropagation();
                            props.onProfileStatusReset();
                            event.currentTarget.blur();
                          }
                        }}
                        maxLength={64}
                        placeholder="Disponível"
                      />
                    </label>
                  </div>

                  <div className="settings-subblock">
                    <span className="settings-field-label">Avatares do app</span>
                    <div className="avatar-picker">
                      {AVATARS.map(avatar => (
                        <button
                          className={props.profileAvatar === avatar.id ? 'selected' : ''}
                          type="button"
                          key={avatar.id}
                          onClick={() => props.onSelectPresetAvatar(avatar.id)}
                        >
                          <Avatar avatar={avatar.id} name={avatar.label} size="small" />
                          <span>{avatar.label}</span>
                        </button>
                      ))}
                    </div>
                  </div>
                </section>

                <section className="settings-group">
                  <div className="settings-group-header">
                    <strong>Conta ScreenLink</strong>
                    <small>{props.signedIn ? 'Conectada' : 'Opcional · para chamar amigos'}</small>
                  </div>

                  {props.signedIn && props.cloudProfile ? (
                    <div className="settings-cloud-card">
                      <div className="settings-cloud-info">
                        <strong>{props.cloudProfile.display_name}</strong>
                        <button
                          type="button"
                          className={`sl-handle-pill ${props.copiedUsername ? 'is-copied' : ''}`}
                          onClick={() => props.onCopyUsername(props.cloudProfile!.username)}
                          title="Copiar seu @usuario"
                        >
                          <span>@{props.cloudProfile.username}</span>
                          <Icon name={props.copiedUsername ? 'check' : 'copy'} />
                        </button>
                      </div>
                      <button
                        type="button"
                        className="settings-btn-ghost is-danger-ghost"
                        onClick={() => void props.onSignOut()}
                      >
                        <Icon name="logout" />
                        Sair da conta
                      </button>
                    </div>
                  ) : (
                    <div className="settings-auth-box">
                      <div className="sl-auth-tabs sl-glass-selection" role="tablist" aria-label="Conta">
                        <SelectionInk selection={authTab} />
                        <button
                          type="button"
                          role="tab"
                          aria-selected={authTab === 'signin'}
                          className={authTab === 'signin' ? 'is-active' : ''}
                          onClick={() => setAuthTab('signin')}
                        >
                          Entrar
                        </button>
                        <button
                          type="button"
                          role="tab"
                          aria-selected={authTab === 'signup'}
                          className={authTab === 'signup' ? 'is-active' : ''}
                          onClick={() => setAuthTab('signup')}
                        >
                          Criar conta
                        </button>
                      </div>
                      <form className="sl-auth-form" onSubmit={event => void handleAuthSubmit(event)}>
                        {authTab === 'signup' && (
                          <label className="settings-field sl-auth-extra-field">
                            <span>@usuario</span>
                            <input
                              type="text"
                              value={username}
                              onChange={e => setUsername(normalizeUsername(e.target.value))}
                              placeholder="ex.: mateus.silva"
                              autoComplete="username"
                              maxLength={24}
                              required
                            />
                          </label>
                        )}
                        <div className="settings-field-grid">
                          <label className="settings-field">
                            <span>E-mail</span>
                            <input
                              type="email"
                              value={email}
                              onChange={e => setEmail(e.target.value)}
                              placeholder="voce@email.com"
                              autoComplete="email"
                              required
                            />
                          </label>
                          <PasswordField key={authTab} className="settings-field" value={password} onChange={setPassword} creating={authTab === 'signup'} />
                        </div>
                        {props.authError && <p className="sl-auth-error" role="alert">{props.authError}</p>}
                        {props.authNotice && <p className="sl-auth-notice" role="status">{props.authNotice}</p>}
                        <button className="sl-auth-submit" type="submit" disabled={props.authBusy} aria-busy={props.authBusy}>
                          {props.authBusy ? 'Aguarde…' : authTab === 'signin' ? 'Entrar na conta' : 'Criar conta'}
                        </button>
                      </form>
                    </div>
                  )}
                </section>
              </div>
            )}

            {activeTab === 'audio' && (
              <div className="settings-stack">
                <section className="settings-group">
                  <div className="settings-group-header">
                    <strong>Dispositivos</strong>
                  </div>
                  <div className="inline-device-stack">
                    <InlineDeviceSelector
                      input
                      label="Microfone (Entrada)"
                      devices={props.audioDevices}
                      value={props.inputDeviceId}
                      onChange={props.onChangeInputDevice}
                    />
                    <InlineDeviceSelector
                      label="Alto-falantes (Saída)"
                      devices={props.audioDevices}
                      value={props.outputDeviceId}
                      onChange={props.onChangeOutputDevice}
                    />
                  </div>
                </section>

                <section className="settings-group">
                  <div className="settings-group-header">
                    <strong>Volumes</strong>
                  </div>
                  <div className="volume-control">
                    <label htmlFor="settings-input-volume">
                      <strong>Volume de entrada</strong>
                      <small>Ganho do microfone</small>
                    </label>
                    <input
                      id="settings-input-volume"
                      className="sl-volume-slider"
                      aria-valuetext={`${props.inputVolume}%`}
                      style={{ '--sl-volume-fill': `${props.inputVolume / 150 * 100}%` } as CSSProperties}
                      type="range"
                      min="0"
                      max="150"
                      value={props.inputVolume}
                      onChange={event => props.onChangeInputVolume(Number(event.target.value))}
                    />
                    <output>{props.inputVolume}%</output>
                  </div>
                  <div className="volume-control">
                    <label htmlFor="settings-output-volume">
                      <strong>Volume de saída</strong>
                      <small>Áudio geral da chamada</small>
                    </label>
                    <input
                      id="settings-output-volume"
                      className="sl-volume-slider"
                      aria-valuetext={`${props.outputVolume}%`}
                      style={{ '--sl-volume-fill': `${props.outputVolume / 100 * 100}%` } as CSSProperties}
                      type="range"
                      min="0"
                      max="100"
                      value={props.outputVolume}
                      onChange={event => props.onChangeOutputVolume(Number(event.target.value))}
                    />
                    <output>{props.outputVolume}%</output>
                  </div>
                  <div className="interface-sound-controls">
                    <button
                      className="voice-setting interface-sound-setting"
                      type="button"
                      role="switch"
                      aria-checked={props.interfaceSoundsEnabled}
                      onClick={props.onToggleInterfaceSounds}
                    >
                      <span>
                        <strong>Sons da interface</strong>
                        <small>Avisos sonoros ao entrar, sair ou silenciar</small>
                      </span>
                      <MotionSwitch on={props.interfaceSoundsEnabled} compact />
                    </button>
                    <button
                      className="interface-sound-test"
                      type="button"
                      onClick={props.onTestInterfaceSound}
                    >
                      Testar
                    </button>
                  </div>
                  <IncomingAlertsControl />
                  <TrayResidenceControl />
                  {props.interfaceSoundFeedback && (
                    <p className="interface-sound-feedback" role="status">
                      {props.interfaceSoundFeedback}
                    </p>
                  )}
                </section>

                <section className="settings-group">
                  <div className="settings-group-header">
                    <strong>Tratamento de voz</strong>
                  </div>
                  <div className="voice-settings">
                    {props.voiceSettingKeys.map(key => {
                      const details = props.voiceSettingDetails[key];
                      const unsupported = !props.voiceSettingSupport[key];
                      const applying = props.voiceSettingPending === key;
                      const verified = props.verifiedVoiceSettings[key];
                      const status = unsupported
                        ? 'Fixado pelo dispositivo ou navegador'
                        : applying
                          ? 'Aplicando ao microfone…'
                          : props.microphoneEnabled && typeof verified === 'boolean'
                            ? `${verified ? 'Ativo' : 'Desativado'} no áudio enviado`
                            : props.microphoneEnabled
                              ? `${props.voiceSettings[key] ? 'Ativado' : 'Desativado'} na captura · sem confirmação do driver`
                              : details.description;
                      return (
                        <button
                          key={key}
                          className={`voice-setting ${applying ? 'is-applying' : ''}`}
                          type="button"
                          role="switch"
                          aria-checked={props.voiceSettings[key]}
                          aria-busy={applying}
                          disabled={unsupported || props.voiceSettingPending !== null}
                          onClick={() => props.onChangeVoiceSetting(key)}
                        >
                          <span>
                            <strong>{details.label}</strong>
                            <small>{status}</small>
                          </span>
                          <MotionSwitch on={props.voiceSettings[key]} compact />
                        </button>
                      );
                    })}
                  </div>
                  {props.voiceSettingFeedback && (
                    <p className="voice-processing-feedback" role="status">
                      {props.voiceSettingFeedback}
                    </p>
                  )}
                </section>
              </div>
            )}

            {activeTab === 'video' && (
              <div className="settings-stack">
                <section className="settings-group">
                  <div className="settings-group-header">
                    <strong>Qualidade do compartilhamento</strong>
                    <small>{props.automaticQuality ? 'Automático' : 'Manual'}</small>
                  </div>
                  <button
                    className={`toggle-row ${props.automaticQuality ? 'is-active' : ''}`}
                    type="button"
                    role="switch"
                    aria-checked={props.automaticQuality}
                    onClick={() => props.onChangeAutomaticQuality(!props.automaticQuality)}
                  >
                    <Icon name="settings" />
                    <span className="toggle-row-copy">
                      <strong>Resolução e fluidez automáticas</strong>
                      <small>{props.activeResolution}p · até {props.activeFps} FPS</small>
                    </span>
                    <MotionSwitch on={props.automaticQuality} />
                  </button>
                  <div className="quality-controls settings-quality-grid">
                    <SegmentedSelector
                      label="Resolução"
                      suffix=""
                      options={props.resolutions}
                      value={props.resolution}
                      disabled={props.automaticQuality}
                      onChange={props.onChangeResolution}
                    />
                    <SegmentedSelector
                      label="Fluidez (FPS)"
                      suffix=""
                      options={props.frameRates}
                      value={props.fps}
                      disabled={props.automaticQuality}
                      onChange={props.onChangeFps}
                    />
                  </div>
                </section>

                <section className="settings-group">
                  <div className="settings-group-header">
                    <strong>Transmissão (Bitrate)</strong>
                    <small>Até {props.effectiveBitrateLabel}</small>
                  </div>
                  <button
                    className={`toggle-row bitrate-toggle ${props.adaptiveBitrate ? 'is-active' : ''}`}
                    type="button"
                    role="switch"
                    aria-checked={props.adaptiveBitrate}
                    onClick={() => props.onChangeAdaptiveBitrate(!props.adaptiveBitrate)}
                  >
                    <Icon name="link" />
                    <span className="toggle-row-copy">
                      <strong>Bitrate adaptativo</strong>
                      <small>Reage à rede e divide o upload entre os pares</small>
                    </span>
                    <MotionSwitch on={props.adaptiveBitrate} />
                  </button>
                  <div className={`bitrate-control ${props.adaptiveBitrate ? 'is-disabled' : ''}`}>
                    <label htmlFor="settings-bitrate">
                      <strong>Limite manual</strong>
                      <small>{props.adaptiveBitrate ? 'Desative o adaptativo para ajustar' : '0,5 a 20 Mb/s'}</small>
                    </label>
                    <input
                      id="settings-bitrate"
                      aria-label="Limite manual de bitrate"
                      type="range"
                      min={MIN_BITRATE_MBPS}
                      max={MAX_BITRATE_MBPS}
                      step="0.5"
                      value={props.bitrateMbps}
                      disabled={props.adaptiveBitrate}
                      onChange={event => props.onChangeBitrate(Number(event.target.value))}
                    />
                    <output>{props.manualBitrateLabel}</output>
                  </div>
                </section>

                <section className="settings-group">
                  <div className="settings-group-header">
                    <strong>Capacidade da sala</strong>
                    <small>{props.inSession ? 'Aplicado na próxima sala' : `Até ${props.maxParticipants} pessoas`}</small>
                  </div>
                  <SegmentedSelector
                    label="Máximo de participantes"
                    suffix=""
                    options={props.participantLimits}
                    value={props.maxParticipants}
                    disabled={props.inSession}
                    fullWidth
                    onChange={props.onChangeMaxParticipants}
                  />
                </section>
              </div>
            )}

            {activeTab === 'storage' && (() => {
              const stats = storageStats;
              const totalBytes = stats?.totalBytes ?? 0;
              const dbPct = stats ? segmentPercent(stats.dbBytes, totalBytes) : 0;
              const photoPct = stats ? segmentPercent(stats.photoBytes, totalBytes) : 0;
              const videoPct = stats ? segmentPercent(stats.videoBytes, totalBytes) : 0;
              const audioPct = stats ? segmentPercent(stats.audioBytes ?? 0, totalBytes) : 0;
              const conversationsWithData = (stats?.conversations ?? []).filter(
                c => c.messageCount > 0 || c.mediaCount > 0
              );
              const anyBusy = storageBusyKey !== null;

              return (
                <div className="settings-stack sl-storage-stack">
                  <section className="settings-group">
                    <div className="sl-storage-summary" aria-busy={storageLoading}>
                      <div className="sl-storage-summary-top">
                        <div>
                          <span className="sl-storage-total">{stats ? formatBytes(totalBytes) : '—'}</span>
                          <small className="sl-storage-subtitle">
                            {stats
                              ? `${stats.conversationCount} ${stats.conversationCount === 1 ? 'conversa' : 'conversas'} · ${stats.messageCount} ${stats.messageCount === 1 ? 'mensagem' : 'mensagens'}`
                              : storageLoading ? 'Calculando uso local…' : 'Uso local indisponível'}
                          </small>
                        </div>
                        <button
                          type="button"
                          className="sl-storage-icon-btn"
                          onClick={() => void loadStorageStats()}
                          disabled={storageLoading || anyBusy}
                          aria-label="Atualizar uso de armazenamento"
                          title="Atualizar"
                        >
                          <Icon name="refresh" />
                        </button>
                      </div>

                      <div className="sl-storage-bar" role="img" aria-label="Distribuição do armazenamento local">
                        {dbPct > 0 && <span className="sl-storage-seg is-db" style={{ flexGrow: dbPct }} />}
                        {photoPct > 0 && <span className="sl-storage-seg is-photo" style={{ flexGrow: photoPct }} />}
                        {videoPct > 0 && <span className="sl-storage-seg is-video" style={{ flexGrow: videoPct }} />}
                        {audioPct > 0 && <span className="sl-storage-seg is-audio" style={{ flexGrow: audioPct }} />}
                      </div>

                      <div className="sl-storage-legend">
                        <div className="sl-storage-legend-item">
                          <i className="is-db" aria-hidden="true" />
                          <span>{storageBackend === 'sqlite' ? 'Banco SQLite' : 'Mensagens locais'}</span>
                          <strong>{stats ? `${stats.messageCount} · ${formatBytes(stats.dbBytes)}` : '—'}</strong>
                        </div>
                        <div className="sl-storage-legend-item">
                          <i className="is-photo" aria-hidden="true" />
                          <span>Fotos</span>
                          <strong>{stats ? `${stats.photoCount} · ${formatBytes(stats.photoBytes)}` : '—'}</strong>
                        </div>
                        <div className="sl-storage-legend-item">
                          <i className="is-video" aria-hidden="true" />
                          <span>Vídeos</span>
                          <strong>{stats ? `${stats.videoCount} · ${formatBytes(stats.videoBytes)}` : '—'}</strong>
                        </div>
                        <div className="sl-storage-legend-item">
                          <i className="is-audio" aria-hidden="true" />
                          <span>Áudios</span>
                          <strong>{stats ? `${stats.audioCount ?? 0} · ${formatBytes(stats.audioBytes ?? 0)}` : '—'}</strong>
                        </div>
                      </div>
                    </div>
                  </section>

                  <section className="settings-group">
                    <div className="settings-group-header">
                      <strong>Local no dispositivo</strong>
                      <small>{storageBackend === 'sqlite' ? 'SQLite + pasta local' : 'Navegador'}</small>
                    </div>

                    {storageBackend === 'sqlite' ? (
                      <div className="sl-storage-folder-card">
                        <div className="sl-storage-path-row">
                          <code className="sl-storage-path" title={stats?.mediaDir || ''}>
                            {stats?.mediaDir || '—'}
                          </code>
                          <button
                            type="button"
                            className="sl-storage-icon-btn"
                            onClick={() => void handleCopyPath(stats?.mediaDir || '')}
                            disabled={!stats?.mediaDir}
                            aria-label="Copiar caminho da pasta"
                            title={copiedPath ? 'Copiado' : 'Copiar caminho'}
                          >
                            <Icon name={copiedPath ? 'check' : 'copy'} />
                          </button>
                        </div>
                        <div className="sl-storage-folder-actions">
                          <button
                            type="button"
                            className="settings-btn-secondary"
                            onClick={() => void handleOpenFolder('media')}
                          >
                            <Icon name="folder" />
                            Abrir pasta de mídias
                          </button>
                          <button
                            type="button"
                            className="settings-btn-secondary"
                            onClick={() => void handleOpenFolder('db')}
                          >
                            <Icon name="hardDrive" />
                            Localizar banco SQLite
                          </button>
                        </div>
                      </div>
                    ) : (
                      <div className="sl-storage-browser-badge">
                        <Icon name="hardDrive" />
                        <span>Armazenamento local do navegador (IndexedDB)</span>
                      </div>
                    )}
                  </section>

                  <section className="settings-group">
                    <div className="settings-group-header">
                      <strong>Por conversa</strong>
                      <small>{conversationsWithData.length}</small>
                    </div>

                    {conversationsWithData.length === 0 ? (
                      <p className="sl-storage-empty" data-loading={storageLoading} role="status">
                        {storageLoading ? 'Carregando conversas…' : 'Nenhum histórico salvo neste dispositivo.'}
                      </p>
                    ) : (
                      <div className="sl-storage-conv-list">
                        {conversationsWithData.map(conv => {
                          const mediaKey = `media:${conv.id}`;
                          const clearKey = `clear:${conv.id}`;
                          const mediaConfirming = confirmKey === mediaKey;
                          const clearConfirming = confirmKey === clearKey;
                          const mediaLabel = `${conv.mediaCount} ${conv.mediaCount === 1 ? 'mídia' : 'mídias'}`;
                          return (
                            <div key={conv.id} className="sl-storage-conv-row">
                              <Avatar avatar={conv.avatar} name={conv.title} size="small" />
                              <div className="sl-storage-conv-meta">
                                <strong>{conv.title}</strong>
                                <small>
                                  {conv.messageCount} {conv.messageCount === 1 ? 'msg' : 'msgs'}
                                  {conv.mediaCount > 0 ? ` · ${mediaLabel} · ${formatBytes(conv.mediaBytes)}` : ''}
                                </small>
                              </div>
                              <div className="sl-storage-conv-actions">
                                {conv.mediaCount > 0 && (
                                  <button
                                    type="button"
                                    className={`sl-storage-action-btn ${mediaConfirming ? 'is-confirming' : ''}`}
                                    disabled={anyBusy}
                                    onClick={() =>
                                      void requestOrRunAction(mediaKey, async () => {
                                        const res = await clearLocalConversationMedia(conv.id);
                                        setStorageFeedback({
                                          kind: 'ok',
                                          text: `${res.removedFiles} ${res.removedFiles === 1 ? 'arquivo removido' : 'arquivos removidos'} (${formatBytes(res.freedBytes)} liberados).`
                                        });
                                      })
                                    }
                                  >
                                    {storageBusyKey === mediaKey ? '…' : mediaConfirming ? 'Confirmar?' : 'Apagar mídia'}
                                  </button>
                                )}
                                <button
                                  type="button"
                                  className={`sl-storage-action-btn is-danger ${clearConfirming ? 'is-confirming' : ''}`}
                                  disabled={anyBusy}
                                  onClick={() =>
                                    void requestOrRunAction(clearKey, async () => {
                                      await clearConversation(conv.id);
                                      setStorageFeedback({
                                        kind: 'ok',
                                        text: `Histórico de ${conv.title} limpo.`
                                      });
                                    })
                                  }
                                >
                                  {storageBusyKey === clearKey ? '…' : clearConfirming ? 'Confirmar?' : 'Limpar'}
                                </button>
                              </div>
                            </div>
                          );
                        })}
                      </div>
                    )}
                  </section>

                  <section className="settings-group">
                    <div className="settings-group-header">
                      <strong>Limpeza geral</strong>
                      <small>Apenas neste dispositivo</small>
                    </div>
                    <div className="sl-storage-danger-row">
                      <button
                        type="button"
                        className={`sl-storage-danger-btn ${confirmKey === 'all-media' ? 'is-confirming' : ''}`}
                        disabled={anyBusy || !stats || stats.totalMediaCount === 0}
                        onClick={() =>
                          void requestOrRunAction('all-media', async () => {
                            const res = await clearAllLocalMedia();
                            setStorageFeedback({
                              kind: 'ok',
                              text: `${res.removedFiles} ${res.removedFiles === 1 ? 'mídia apagada' : 'mídias apagadas'} (${formatBytes(res.freedBytes)} liberados). Textos mantidos.`
                            });
                          })
                        }
                      >
                        <Icon name="image" />
                        {storageBusyKey === 'all-media'
                          ? 'Apagando…'
                          : confirmKey === 'all-media'
                            ? 'Confirmar exclusão?'
                            : 'Apagar todas as mídias'}
                      </button>

                      <button
                        type="button"
                        className={`sl-storage-danger-btn is-solid-danger ${confirmKey === 'all-data' ? 'is-confirming' : ''}`}
                        disabled={anyBusy || !stats || (stats.messageCount === 0 && stats.totalMediaCount === 0)}
                        onClick={() =>
                          void requestOrRunAction('all-data', async () => {
                            await clearAllLocalMessages();
                            setStorageFeedback({
                              kind: 'ok',
                              text: 'Todo o histórico local foi apagado.'
                            });
                          })
                        }
                      >
                        <Icon name="trash" />
                        {storageBusyKey === 'all-data'
                          ? 'Apagando…'
                          : confirmKey === 'all-data'
                            ? 'Confirmar tudo?'
                            : 'Apagar todo o histórico'}
                      </button>
                    </div>

                    {storageFeedback && (
                      <p
                        className={`sl-storage-feedback ${storageFeedback.kind === 'error' ? 'is-error' : 'is-ok'}`}
                        role={storageFeedback.kind === 'error' ? 'alert' : 'status'}
                      >
                        {storageFeedback.text}
                      </p>
                    )}
                  </section>
                </div>
              );
            })()}

            {activeTab === 'interface' && (
              <div className="settings-stack">
                <section className="settings-group">
                  <div className="settings-group-header">
                    <strong>Aparência do chat</strong>
                    <small>Só neste dispositivo</small>
                  </div>
                  <div
                    className="settings-chat-preview"
                    style={{
                      '--chat-own-bubble': props.chatAppearance.ownBubble,
                      '--chat-other-bubble': props.chatAppearance.otherBubble,
                      '--chat-name-color': props.chatAppearance.nameColor
                    } as React.CSSProperties}
                    aria-hidden="true"
                  >
                    <div className="chat-message">
                      <div className="chat-bubble">
                        <strong className="chat-message-sender">Ana</strong>
                        <p>
                          <span className="chat-message-copy">Compartilhando a tela agora!</span>
                          <span className="chat-message-meta"><time>14:20</time></span>
                        </p>
                      </div>
                    </div>
                    <div className="chat-message is-own">
                      <div className="chat-bubble">
                        <p>
                          <span className="chat-message-copy">Perfeito, ficou bem nítido.</span>
                          <span className="chat-message-meta"><time>14:21</time></span>
                        </p>
                      </div>
                    </div>
                  </div>
                  <div className="settings-color-list">
                    <label>
                      <span>
                        <strong>Seu balão</strong>
                        <small>Destaque das suas mensagens</small>
                      </span>
                      <input
                        type="color"
                        value={props.chatAppearance.ownBubble}
                        aria-label="Cor do seu balão"
                        onChange={event => props.onChangeChatAppearance({ ownBubble: event.currentTarget.value })}
                      />
                    </label>
                    <label>
                      <span>
                        <strong>Outros balões</strong>
                        <small>Mensagens dos participantes</small>
                      </span>
                      <input
                        type="color"
                        value={props.chatAppearance.otherBubble}
                        aria-label="Cor dos outros balões"
                        onChange={event => props.onChangeChatAppearance({ otherBubble: event.currentTarget.value })}
                      />
                    </label>
                    <label>
                      <span>
                        <strong>Cor dos nomes</strong>
                        <small>Branco por padrão</small>
                      </span>
                      <input
                        type="color"
                        value={props.chatAppearance.nameColor}
                        aria-label="Cor dos nomes"
                        onChange={event => props.onChangeChatAppearance({ nameColor: event.currentTarget.value })}
                      />
                    </label>
                  </div>
                  <button
                    className="settings-btn-secondary"
                    type="button"
                    onClick={props.onResetChatAppearance}
                  >
                    Restaurar cores padrão
                  </button>
                </section>

                <section className="settings-group">
                  <div className="settings-group-header">
                    <strong>Movimento e guia</strong>
                  </div>
                  <button
                    className={`toggle-row ${props.animationsEnabled ? 'is-active' : ''}`}
                    type="button"
                    role="switch"
                    aria-checked={props.animationsEnabled}
                    onClick={props.onToggleAnimations}
                  >
                    <Icon name="motion" />
                    <span className="toggle-row-copy">
                      <strong>Transições da interface</strong>
                      <small>{props.animationsEnabled ? 'Animações sutis ativas' : 'Movimento reduzido'}</small>
                    </span>
                    <MotionSwitch on={props.animationsEnabled} />
                  </button>
                  <button
                    className="interface-action-row"
                    type="button"
                    onClick={() => {
                      onClose();
                      props.onReopenOnboarding();
                    }}
                  >
                    <Icon name="guide" />
                    <span>
                      <strong>Rever guia rápido</strong>
                      <small>Chamadas, chat e compartilhamento de tela</small>
                    </span>
                    <Icon name="chevron" />
                  </button>
                  {props.onOpenShortcuts && (
                    <button
                      className="interface-action-row"
                      type="button"
                      onClick={() => {
                        onClose();
                        props.onOpenShortcuts?.();
                      }}
                    >
                      <Icon name="keyboard" />
                      <span>
                        <strong>Atalhos de teclado</strong>
                        <small>Navegação rápida e busca (Ctrl+/ ou ?)</small>
                      </span>
                      <Icon name="chevron" />
                    </button>
                  )}
                </section>

                {props.desktopApp && props.desktopUpdate && (
                  <section className="settings-group">
                    <div className="settings-group-header">
                      <strong>Aplicativo Desktop</strong>
                      <small>Versão {props.desktopUpdate.currentVersion}</small>
                    </div>
                    <div className="desktop-update-settings">
                      <div>
                        <Icon name={props.desktopUpdate.status === 'downloaded' ? 'check' : 'refresh'} />
                        <span>
                          <strong>Atualizações do aplicativo</strong>
                          <small role="status">
                            {props.desktopUpdate.status === 'portable' ? 'Edição portátil'
                              : props.desktopUpdate.status === 'downloaded' ? `Versão ${props.desktopUpdate.version} pronta para instalar`
                              : props.desktopUpdate.status === 'available' ? `Nova versão ${props.desktopUpdate.version} disponível`
                              : props.desktopUpdate.status === 'checking' ? 'Verificando atualizações…'
                              : props.desktopUpdate.status === 'downloading' ? 'Baixando atualização…'
                              : props.desktopUpdate.status === 'installing' ? 'Instalando atualização…'
                              : props.desktopUpdate.status === 'current' ? 'Você está em dia'
                              : props.desktopUpdate.status === 'error' ? 'Falha na atualização'
                              : 'Edição instalada'}
                          </small>
                        </span>
                      </div>
                      {props.desktopUpdate.status === 'downloaded' ? (
                        <button type="button" onClick={props.onInstallDesktopUpdate}>
                          Reiniciar
                        </button>
                      ) : props.desktopUpdate.status === 'available' ? (
                        <button type="button" onClick={props.onDownloadDesktopUpdate}>
                          {props.desktopUpdate.canAutoUpdate ? 'Baixar ' + props.desktopUpdate.version : 'Ver nova versão portátil'}
                        </button>
                      ) : props.desktopUpdate.status !== 'development' &&
                        props.desktopUpdate.status !== 'unsupported' ? (
                        <button
                          type="button"
                          onClick={props.onCheckForDesktopUpdate}
                          disabled={
                            props.desktopUpdate.status === 'checking' ||
                            props.desktopUpdate.status === 'downloading' ||
                            props.desktopUpdate.status === 'installing'
                          }
                        >
                          {props.desktopUpdate.status === 'checking' ? 'Verificando…' : 'Buscar agora'}
                        </button>
                      ) : null}
                      {props.desktopUpdate.message && <p>{props.desktopUpdate.message}</p>}
                    </div>
                  </section>
                )}
              </div>
            )}
          </div>
        </div>
      </section>
    </div>
  );
});
