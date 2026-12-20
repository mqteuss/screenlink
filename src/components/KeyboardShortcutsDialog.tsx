import { memo, useEffect, useRef } from 'react';
import { DESKTOP_SHORTCUTS } from '../desktopShortcuts';
import { Icon } from './Icons';

export interface KeyboardShortcutsDialogProps {
  open: boolean;
  onClose: () => void;
}

const FOCUSABLE_SELECTOR =
  'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

export const KeyboardShortcutsDialog = memo(function KeyboardShortcutsDialog({
  open,
  onClose
}: KeyboardShortcutsDialogProps) {
  const dialogRef = useRef<HTMLElement>(null);
  const closeBtnRef = useRef<HTMLButtonElement>(null);
  const previousFocusRef = useRef<HTMLElement | null>(null);

  useEffect(() => {
    if (!open) return undefined;
    previousFocusRef.current = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const frame = window.requestAnimationFrame(() => {
      closeBtnRef.current?.focus({ preventScroll: true });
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
      if (focusable.length === 0) {
        event.preventDefault();
        dialog.focus({ preventScroll: true });
        return;
      }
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

    document.addEventListener('keydown', handleKeyDown, true);
    return () => {
      window.cancelAnimationFrame(frame);
      document.removeEventListener('keydown', handleKeyDown, true);
      previousFocusRef.current?.focus({ preventScroll: true });
      previousFocusRef.current = null;
    };
  }, [open, onClose]);

  if (!open) return null;

  return (
    <div
      className="sl-info-modal-backdrop sl-shortcuts-backdrop"
      role="presentation"
      onPointerDown={event => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <section
        ref={dialogRef}
        className="sl-info-modal sl-shortcuts-modal"
        role="dialog"
        aria-modal="true"
        aria-labelledby="shortcuts-dialog-title"
        tabIndex={-1}
      >
        <header className="sl-shortcuts-header">
          <div>
            <h2 id="shortcuts-dialog-title">Atalhos de teclado</h2>
            <p>Navegação rápida no desktop</p>
          </div>
          <button
            ref={closeBtnRef}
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
