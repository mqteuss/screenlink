import { memo, useRef } from 'react';
import { useOverlayKeyboard } from './useOverlayKeyboard';
import { DESKTOP_SHORTCUTS } from '../desktopShortcuts';
import { Icon } from './Icons';

export interface KeyboardShortcutsDialogProps {
  open: boolean;
  motionClass: string;
  onClose: () => void;
}

export const KeyboardShortcutsDialog = memo(function KeyboardShortcutsDialog({
  open,
  motionClass,
  onClose
}: KeyboardShortcutsDialogProps) {
  const dialogRef = useRef<HTMLElement>(null);
  useOverlayKeyboard(open, dialogRef, onClose);

  return (
    <div
      className={`sl-info-modal-backdrop sl-shortcuts-backdrop motion-overlay ${motionClass}`}
      inert={!open}
      role="presentation"
      onPointerDown={event => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <section
        ref={dialogRef}
        className={`sl-info-modal sl-shortcuts-modal t-modal ${motionClass}`}
        inert={!open}
        role="dialog"
        aria-modal={open || undefined}
        aria-labelledby="shortcuts-dialog-title"
        tabIndex={-1}
      >
        <header className="sl-shortcuts-header">
          <div>
            <h2 id="shortcuts-dialog-title">Atalhos de teclado</h2>
            <p>Navegação rápida no desktop</p>
          </div>
          <button
            data-initial-focus
            type="button"
            className="sl-info-modal-close is-inline"
            onClick={onClose}
            aria-label="Fechar atalhos de teclado"
          >
            <Icon name="x" />
          </button>
        </header>

        <ul className="sl-shortcuts-list">
          {DESKTOP_SHORTCUTS.map(shortcut => (
            <li key={shortcut.id} className="sl-shortcuts-row">
              <div className="sl-shortcuts-copy">
                <strong>{shortcut.label}</strong>
                <small>{shortcut.description}</small>
              </div>
              <div className="sl-shortcuts-keys" aria-label={shortcut.keys.join(' + ')}>
                {shortcut.keys.map((key, idx) => (
                  <span key={`${shortcut.id}-${key}-${idx}`} className="sl-shortcuts-key-wrap">
                    {idx > 0 && <span className="sl-shortcuts-plus" aria-hidden="true">+</span>}
                    <kbd className="sl-shortcuts-kbd">{key}</kbd>
                  </span>
                ))}
              </div>
            </li>
          ))}
        </ul>

        <footer className="sl-shortcuts-footer">
          <small>Pressione <kbd className="sl-shortcuts-kbd">Esc</kbd> para fechar</small>
        </footer>
      </section>
    </div>
  );
});
