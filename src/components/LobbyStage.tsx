import { memo, useEffect, useLayoutEffect, useRef, useState, type FormEvent, type RefObject } from 'react';
import { motionReduced, sourceTransform } from '../liquidMotion';
import { AndroidMark, BrandMark, Icon, WindowsMark } from './Icons';

export interface LobbyStageProps {
  desktopActions?: boolean;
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
  desktopActions = false,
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
  const [joinModalPresent, setJoinModalPresent] = useState(false);
  const joinInputRef = useRef<HTMLInputElement>(null);
  const joinModalRef = useRef<HTMLDivElement>(null);
  const fabWrapRef = useRef<HTMLDivElement>(null);
  const fabMainRef = useRef<HTMLButtonElement>(null);
  const fabMenuItemRefs = useRef<Array<HTMLButtonElement | null>>([]);
  const lastFocusedRef = useRef<HTMLElement | null>(null);
  const wasJoinModalOpenRef = useRef(false);
  const joinAnimationRef = useRef<Animation | null>(null);

  useLayoutEffect(() => {
    const surface = joinModalRef.current;
    if (!surface) return;
    if (motionReduced(surface) || !surface.animate) {
      if (!joinModalOpen) setJoinModalPresent(false);
      return;
    }
    // The persistent join button (or the collapsed +) is the animation origin.
    // Compute both boxes at rest, but start an interrupted animation where it actually was.
    const prior = joinAnimationRef.current;
    const current = prior && prior.playState !== 'finished' ? getComputedStyle(surface) : null;
    const fromCurrent = current ? { transform: current.transform, opacity: current.opacity } : undefined;
    prior?.cancel();
    surface.dataset.sourceEntry = 'true';
    const transform = sourceTransform(fabMainRef.current, surface) || 'translateY(8px) scale(.95)';
    const small = { transform, opacity: .12 };
    const full = { transform: 'none', opacity: 1 };
    const animation = surface.animate(
      [fromCurrent ?? (joinModalOpen ? small : full), joinModalOpen ? full : small],
      {
        duration: joinModalOpen ? 245 : 180,
        easing: joinModalOpen ? 'cubic-bezier(.20,.80,.18,1)' : 'cubic-bezier(.55,.15,.82,.45)'
      }
    );
    joinAnimationRef.current = animation;
    const reduceToClosed = () => {
      if (!joinModalOpen && joinAnimationRef.current === animation) setJoinModalPresent(false);
    };
    const preference = matchMedia('(prefers-reduced-motion: reduce)');
    const stopIfReduced = () => {
      if (!motionReduced(surface)) return;
      animation.cancel();
      reduceToClosed();
    };
    // A hidden or throttled window may not advance the compositor timeline.
    // Closing releases focus now and always removes the inert tree shortly after.
    const closeFallback = !joinModalOpen ? window.setTimeout(reduceToClosed, 230) : null;
    preference.addEventListener('change', stopIfReduced);
    const observer = new MutationObserver(stopIfReduced);
    const shell = surface.closest('.sl-shell');
    if (shell) observer.observe(shell, { attributes: true, attributeFilter: ['class'] });
    const stopWatching = () => {
      preference.removeEventListener('change', stopIfReduced); observer.disconnect();
      if (closeFallback !== null) window.clearTimeout(closeFallback);
    };
    animation.finished.then(() => { stopWatching(); reduceToClosed(); }, stopWatching);
    // Disjoint from the preference watcher so the next render can measure interrupted motion.
    return stopWatching;
  }, [joinModalOpen, joinModalPresent]);

  useEffect(() => () => { joinAnimationRef.current?.cancel(); }, []);

  const restoreFocusToTrigger = () => {
    const saved = lastFocusedRef.current;
    const canFocusSaved = Boolean(
      saved &&
      saved.isConnected &&
      !saved.hasAttribute('disabled') &&
      saved.getAttribute('tabindex') !== '-1' &&
      saved.offsetParent !== null
    );
    const target = canFocusSaved ? saved : fabMainRef.current;
    target?.focus();
    lastFocusedRef.current = null;
  };

  useEffect(() => {
    if (joinModalOpen) {
      wasJoinModalOpenRef.current = true;
      joinInputRef.current?.focus();
      const frame = window.requestAnimationFrame(() => {
        if (document.activeElement !== joinInputRef.current) {
          joinInputRef.current?.focus();
        }
      });
      return () => window.cancelAnimationFrame(frame);
    }
    if (wasJoinModalOpenRef.current) {
      wasJoinModalOpenRef.current = false;
      restoreFocusToTrigger();
    }
    return undefined;
  }, [joinModalOpen]);

  useEffect(() => {
    if (!speedDialOpen || joinModalOpen) return undefined;
    const handlePointerDown = (event: PointerEvent) => {
      const target = event.target as Node | null;
      if (target && fabWrapRef.current && !fabWrapRef.current.contains(target)) {
        setSpeedDialOpen(false);
      }
    };
    document.addEventListener('pointerdown', handlePointerDown);
    return () => document.removeEventListener('pointerdown', handlePointerDown);
  }, [joinModalOpen, speedDialOpen]);

  useEffect(() => {
    if (!speedDialOpen && !joinModalOpen) return undefined;
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        if (joinModalOpen) {
          setJoinModalOpen(false);
        } else {
          setSpeedDialOpen(false);
          fabMainRef.current?.focus();
        }
        return;
      }

      if (joinModalOpen && event.key === 'Tab') {
        const modal = joinModalRef.current;
        if (!modal) return;
        const focusable = Array.from(
          modal.querySelectorAll<HTMLElement>(
            'button:not(:disabled), [href], input:not(:disabled), select:not(:disabled), textarea:not(:disabled), [tabindex]:not([tabindex="-1"])'
          )
        ).filter(el => el.offsetParent !== null);
        if (!focusable.length) return;
        const first = focusable[0];
        const last = focusable[focusable.length - 1];
        const active = document.activeElement as HTMLElement | null;
        if (!active || !modal.contains(active)) {
          event.preventDefault();
          (event.shiftKey ? last : first).focus();
        } else if (event.shiftKey && (active === first || active === modal)) {
          event.preventDefault();
          last.focus();
        } else if (!event.shiftKey && active === last) {
          event.preventDefault();
          first.focus();
        }
        return;
      }

      if (speedDialOpen && !joinModalOpen && (event.key === 'ArrowUp' || event.key === 'ArrowDown')) {
        const items = fabMenuItemRefs.current.filter((item): item is HTMLButtonElement => Boolean(item));
        if (!items.length) return;
        event.preventDefault();
        const active = document.activeElement as HTMLElement | null;
        const currentIndex = items.findIndex(item => item === active);
        if (event.key === 'ArrowUp') {
          const nextIndex = currentIndex === -1 ? items.length - 1 : (currentIndex - 1 + items.length) % items.length;
          items[nextIndex].focus();
        } else {
          const nextIndex = currentIndex === -1 ? 0 : (currentIndex + 1) % items.length;
          items[nextIndex].focus();
        }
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
    const active = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const isInsideSpeedDialMenu = Boolean(active && fabWrapRef.current?.contains(active));
    lastFocusedRef.current = desktopActions || isInsideSpeedDialMenu || !active ? fabMainRef.current : active;
    setSpeedDialOpen(false);
    setJoinModalPresent(true);
    setJoinModalOpen(true);
  };

  return (
    <div className="lobby-stage sl-lobby-minimal sl-pane-enter">
      <div className="sl-calls-canvas">
        <div className="lobby-brand-tile sl-calls-emblem" aria-hidden="true">
          <BrandMark />
        </div>
        <h1 className="sl-calls-title">Chamadas</h1>
        {desktopActions && (
          <div className="sl-desktop-call-actions">
            <button type="button" className="sl-create-call" onClick={handleStartCall}>
              <Icon name="phone" />
              Nova chamada
            </button>
            <button type="button" className="sl-join-call" ref={fabMainRef} aria-haspopup="dialog" onClick={handleOpenJoinModal}>
              <Icon name="link" />
              Código ou link
            </button>
          </div>
        )}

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

        {!signedIn && !desktopActions && (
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

      {!desktopActions && (
        <>
          <div
            className={`sl-fab-scrim ${speedDialOpen ? 'is-open' : ''}`}
            aria-hidden={!speedDialOpen}
            onClick={() => setSpeedDialOpen(false)}
          />

          {/* Bottom-Right Speed-Dial + FAB */}
          <div ref={fabWrapRef} className={`sl-fab-wrap ${speedDialOpen ? 'is-open' : ''}`}>
            <div className="sl-fab-actions" inert={!speedDialOpen} role="menu" aria-label="Ações de chamada">
              <button
                ref={el => { fabMenuItemRefs.current[0] = el; }}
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
                ref={el => { fabMenuItemRefs.current[1] = el; }}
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
              ref={fabMainRef}
              type="button"
              className={`sl-fab-main ${speedDialOpen ? 'is-open' : ''}`}
              onClick={() => setSpeedDialOpen(open => !open)}
              aria-expanded={speedDialOpen}
              aria-haspopup="menu"
              aria-label={speedDialOpen ? 'Fechar ações' : 'Nova chamada ou entrar por código'}
              title={speedDialOpen ? 'Fechar' : 'Iniciar ou entrar em chamada'}
            >
              <Icon name="plus" />
            </button>
          </div>
        </>
      )}

      {/* Centered Minimalist Join Modal */}
      {joinModalPresent && (
        <div
          className="sl-join-modal-backdrop"
          data-expanded={joinModalOpen}
          inert={!joinModalOpen}
          aria-hidden={!joinModalOpen}
          role="dialog"
          aria-modal="true"
          aria-label="Entrar com código ou link"
          onClick={event => {
            if (event.target === event.currentTarget) setJoinModalOpen(false);
          }}
        >
          <div ref={joinModalRef} className="sl-join-modal">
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
                  aria-describedby={joinEntryError ? 'join-room-error' : undefined}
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
              <p id="join-room-error" className="t-error-msg" role="alert" aria-live="assertive">
                {joinEntryError && <span className="sl-shell-alert-copy" key={invalidEntryMessage}>{invalidEntryMessage}</span>}
              </p>
            </form>
          </div>
        </div>
      )}
    </div>
  );
});
