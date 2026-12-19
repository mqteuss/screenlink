import { memo, useEffect, useRef, useState, type FormEvent, type RefObject } from 'react';
import { AndroidMark, BrandMark, Icon, WindowsMark } from './Icons';

export interface LobbyStageProps {
  joinValue: string;
  joinEntryError: boolean;
  invalidEntryMessage: string;
  joinInputShellRef: RefObject<HTMLDivElement | null>;
  hasSavedOwnerSession: boolean;
  savedRoomLabel?: string;
  signedIn: boolean;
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
  onOpenAuth: () => void;
}

export const LobbyStage = memo(function LobbyStage({
  joinValue,
  joinEntryError,
  invalidEntryMessage,
  joinInputShellRef,
  hasSavedOwnerSession,
  savedRoomLabel,
  signedIn,
  activeResolution,
  activeFps,
  adaptiveBitrate,
  bitrateLabel,
  showWindowsDownload,
  showAndroidDownload,
  windowsInstallerUrl,
  androidApkUrl,
  onJoinValueChange,
  onJoinSubmit,
  onCreateRoom,
  onResumeOwnerSession,
  onOpenVideoSettings,
  onOpenAuth
}: LobbyStageProps) {
  const [speedDialOpen, setSpeedDialOpen] = useState(false);
  const [joinModalOpen, setJoinModalOpen] = useState(false);
  const joinInputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (joinModalOpen) {
      const frame = window.requestAnimationFrame(() => joinInputRef.current?.focus());
      return () => window.cancelAnimationFrame(frame);
    }
    return undefined;
  }, [joinModalOpen]);

  useEffect(() => {
    if (!speedDialOpen && !joinModalOpen) return undefined;
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        if (joinModalOpen) setJoinModalOpen(false);
        else setSpeedDialOpen(false);
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [joinModalOpen, speedDialOpen]);

  const handleStartCall = () => {
    setSpeedDialOpen(false);
    onCreateRoom();
  };

  const handleOpenJoinModal = () => {
    setSpeedDialOpen(false);
    setJoinModalOpen(true);
  };

  return (
    <div className="lobby-stage sl-lobby-minimal sl-pane-enter">
      <div className="sl-calls-canvas">
        <div className="lobby-brand-tile sl-calls-emblem" aria-hidden="true">
          <BrandMark />
        </div>
        <h1 className="sl-calls-title">Chamadas</h1>

        {hasSavedOwnerSession && (
          <button className="sl-calls-resume-pill" type="button" onClick={onResumeOwnerSession}>
            <Icon name="refresh" />
            <span>{savedRoomLabel ? `Retomar ${savedRoomLabel}` : 'Retomar chamada'}</span>
          </button>
        )}

        <button type="button" className="lobby-preset-pill sl-calls-preset-pill" onClick={onOpenVideoSettings}>
          <Icon name="settings" />
          <span>
            {activeResolution}p · {activeFps} FPS · {adaptiveBitrate ? 'Adaptativo' : bitrateLabel}
          </span>
        </button>

        {!signedIn && (
          <p className="sl-lobby-guest-note">
            Modo convidado ·{' '}
            <button type="button" className="sl-lobby-guest-link" onClick={onOpenAuth}>
              Entrar
            </button>
          </p>
        )}
      </div>

      {(showWindowsDownload || showAndroidDownload) && (
        <footer className="lobby-downloads-bar" aria-label="Aplicativos ScreenLink">
          <div className="lobby-downloads-links">
            {showWindowsDownload && (
              <a
                className="lobby-download-chip"
                href={windowsInstallerUrl}
                aria-label="Baixar ScreenLink para Windows"
              >
                <WindowsMark />
                <span><strong>Windows</strong></span>
                <Icon name="download" />
              </a>
            )}
            {showAndroidDownload && (
              <a
                className="lobby-download-chip"
                href={androidApkUrl}
                aria-label="Baixar ScreenLink para Android"
              >
                <AndroidMark />
                <span><strong>Android</strong></span>
                <Icon name="download" />
              </a>
            )}
          </div>
        </footer>
      )}

      {/* Speed-Dial Scrim */}
      <div
        className={`sl-fab-scrim ${speedDialOpen ? 'is-open' : ''}`}
        aria-hidden={!speedDialOpen}
        onClick={() => setSpeedDialOpen(false)}
      />

      {/* Bottom-Right Speed-Dial + FAB */}
      <div className={`sl-fab-wrap ${speedDialOpen ? 'is-open' : ''}`}>
        <div className="sl-fab-actions" role="menu" aria-label="Ações de chamada">
          <button
            type="button"
            role="menuitem"
            className="sl-fab-action is-second"
            tabIndex={speedDialOpen ? 0 : -1}
            onClick={handleOpenJoinModal}
          >
            <span className="sl-fab-action-label">Código ou link</span>
            <span className="sl-fab-action-icon" aria-hidden="true">
              <Icon name="link" />
            </span>
          </button>

          <button
            type="button"
            role="menuitem"
            className="sl-fab-action is-first"
            tabIndex={speedDialOpen ? 0 : -1}
            onClick={handleStartCall}
          >
            <span className="sl-fab-action-label">Nova chamada</span>
            <span className="sl-fab-action-icon is-primary" aria-hidden="true">
              <Icon name="phone" />
            </span>
          </button>
        </div>

        <button
          type="button"
          className={`sl-fab-main ${speedDialOpen ? 'is-open' : ''}`}
          onClick={() => setSpeedDialOpen(open => !open)}
          aria-expanded={speedDialOpen}
          aria-label={speedDialOpen ? 'Fechar ações' : 'Nova chamada ou entrar por código'}
          title={speedDialOpen ? 'Fechar' : 'Iniciar ou entrar em chamada'}
        >
          <Icon name="plus" />
        </button>
      </div>

      {/* Centered Minimalist Join Modal */}
      {joinModalOpen && (
        <div
          className="sl-join-modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-label="Entrar com código ou link"
          onClick={event => {
            if (event.target === event.currentTarget) setJoinModalOpen(false);
          }}
        >
          <div className="sl-join-modal">
            <header className="sl-join-modal-header">
              <strong>Entrar em chamada</strong>
              <button
                type="button"
                className="sl-dm-icon-btn"
                onClick={() => setJoinModalOpen(false)}
                aria-label="Fechar"
              >
                <Icon name="x" />
              </button>
            </header>

            <form
              onSubmit={onJoinSubmit}
              className={`unified-join-form lobby-join-form t-input-wrap ${joinEntryError ? 'is-error' : ''}`}
            >
              <div ref={joinInputShellRef} className={`t-input ${joinEntryError ? 'is-error' : ''}`}>
                <Icon name="link" />
                <input
                  ref={joinInputRef}
                  aria-label="Código ou link"
                  aria-describedby="join-room-error"
                  aria-invalid={joinEntryError}
                  value={joinValue}
                  onChange={event => onJoinValueChange(event.target.value)}
                  placeholder="Código ou link"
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
          </div>
        </div>
      )}
    </div>
  );
});
