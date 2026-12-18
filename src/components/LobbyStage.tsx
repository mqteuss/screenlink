import { memo, type FormEvent, type RefObject } from 'react';
import { AndroidMark, BrandMark, Icon, WindowsMark } from './Icons';

export interface LobbyStageProps {
  joinValue: string;
  joinEntryError: boolean;
  invalidEntryMessage: string;
  joinInputShellRef: RefObject<HTMLDivElement | null>;
  hasSavedOwnerSession: boolean;
  maxParticipants: number;
  activeResolution: number;
  activeFps: number;
  adaptiveBitrate: boolean;
  bitrateLabel: string;
  showWindowsDownload: boolean;
  showAndroidDownload: boolean;
  windowsInstallerUrl: string;
  androidApkUrl: string;
  phone: boolean;
  onJoinValueChange: (value: string) => void;
  onJoinSubmit: (event: FormEvent) => void;
  onCreateRoom: () => void;
  onResumeOwnerSession: () => void;
  onOpenVideoSettings: () => void;
  onOpenFriendsMobile: () => void;
}

export const LobbyStage = memo(function LobbyStage({
  joinValue,
  joinEntryError,
  invalidEntryMessage,
  joinInputShellRef,
  hasSavedOwnerSession,
  maxParticipants,
  activeResolution,
  activeFps,
  adaptiveBitrate,
  bitrateLabel,
  showWindowsDownload,
  showAndroidDownload,
  windowsInstallerUrl,
  androidApkUrl,
  phone,
  onJoinValueChange,
  onJoinSubmit,
  onCreateRoom,
  onResumeOwnerSession,
  onOpenVideoSettings,
  onOpenFriendsMobile
}: LobbyStageProps) {
  return (
    <div className="lobby-stage">
      <div className="lobby-hero-card">
        <div className="lobby-brand-tile" aria-hidden="true">
          <BrandMark />
        </div>
        <h1>Inicie uma chamada</h1>
        <p className="lobby-subtitle">
          Voz, chat e compartilhamento de tela P2P com baixa latência, direto no computador ou celular.
        </p>

        <div className="lobby-primary-group">
          <button className="primary-action lobby-start-btn" type="button" onClick={onCreateRoom}>
            <Icon name="users" />
            Iniciar nova chamada
          </button>

          <div className="lobby-divider" aria-hidden="true">
            <span>ou entre com código</span>
          </div>

          <form onSubmit={onJoinSubmit} className={`unified-join-form lobby-join-form t-input-wrap ${joinEntryError ? 'is-error' : ''}`}>
            <div ref={joinInputShellRef} className={`t-input ${joinEntryError ? 'is-error' : ''}`}>
              <Icon name="link" />
              <input
                aria-label="Código ou link da chamada"
                aria-describedby="join-room-error"
                aria-invalid={joinEntryError}
                value={joinValue}
                onChange={event => onJoinValueChange(event.target.value)}
                placeholder="Cole o código ou link da sala"
                autoComplete="off"
                autoCapitalize="characters"
                enterKeyHint="go"
                spellCheck={false}
                maxLength={512}
              />
              <button type="submit" disabled={!joinValue.trim()}>
                Entrar
              </button>
            </div>
            <p id="join-room-error" className="t-error-msg" role="alert">
              {invalidEntryMessage}
            </p>
          </form>

          {hasSavedOwnerSession && (
            <button className="lobby-resume-btn" type="button" onClick={onResumeOwnerSession}>
              <Icon name="refresh" />
              Retomar sua última sala
            </button>
          )}
        </div>

        <div className="lobby-meta-row">
          <button type="button" className="lobby-preset-pill" onClick={onOpenVideoSettings}>
            <Icon name="settings" />
            <span>
              Até {maxParticipants} pessoas · {activeResolution}p · {activeFps} FPS ·{' '}
              {adaptiveBitrate ? 'Adaptativo' : bitrateLabel}
            </span>
            <Icon name="chevron" />
          </button>

          {phone && (
            <button type="button" className="lobby-friends-pill" onClick={onOpenFriendsMobile}>
              <Icon name="userPlus" />
              <span>Amigos</span>
            </button>
          )}
        </div>
      </div>

      {(showWindowsDownload || showAndroidDownload) && (
        <footer className="lobby-downloads-bar" aria-label="Aplicativos ScreenLink">
          <span className="lobby-downloads-label">Aplicativos nativos</span>
          <div className="lobby-downloads-links">
            {showWindowsDownload && (
              <a
                className="lobby-download-chip"
                href={windowsInstallerUrl}
                aria-label="Baixar ScreenLink para Windows em formato EXE"
              >
                <WindowsMark />
                <span>
                  <strong>Windows</strong>
                  <small>.exe · x64</small>
                </span>
                <Icon name="download" />
              </a>
            )}
            {showAndroidDownload && (
              <a
                className="lobby-download-chip"
                href={androidApkUrl}
                aria-label="Baixar ScreenLink para Android em formato APK"
              >
                <AndroidMark />
                <span>
                  <strong>Android</strong>
                  <small>.apk · 8+</small>
                </span>
                <Icon name="download" />
              </a>
            )}
          </div>
        </footer>
      )}
    </div>
  );
});
