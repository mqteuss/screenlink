import { useLayoutEffect, useRef, type RefObject } from 'react';

/** Keyboard lifecycle for UI overlays that stay in the DOM only to animate out. */
export function useOverlayKeyboard(
  active: boolean,
  dialogRef: RefObject<HTMLElement | null>,
  dismiss: () => void,
  originRef?: RefObject<HTMLElement | null>
) {
  const dismissRef = useRef(dismiss);
  useLayoutEffect(() => { dismissRef.current = dismiss; }, [dismiss]);

  useLayoutEffect(() => {
    if (!active) return;
    const dialog = dialogRef.current;
    if (!dialog) return;
    const previous = originRef?.current ??
      (document.activeElement instanceof HTMLElement ? document.activeElement : null);
    const focusable = () => [...dialog.querySelectorAll<HTMLElement>(
      'button:not(:disabled), a[href], input:not(:disabled), select:not(:disabled), textarea:not(:disabled), [tabindex]:not([tabindex="-1"])'
    )].filter(el => el.tabIndex >= 0 && el.getClientRects().length > 0 && !el.closest('[inert]'));
    (dialog.querySelector<HTMLElement>('[data-initial-focus]') ?? focusable()[0] ?? dialog)
      .focus({ preventScroll: true });
    const onKey = (event: KeyboardEvent) => {
      if (event.defaultPrevented || event.isComposing) return;
      if (event.key === 'Escape') {
        event.preventDefault();
        event.stopPropagation();
        dismissRef.current();
      } else if (event.key === 'Tab') {
        const focus = document.activeElement;
        const targets = focusable();
        const first = targets[0];
        const last = targets.at(-1);
        const outside = !dialog.contains(focus) || focus === dialog;
        if (!first || outside || (event.shiftKey ? focus === first : focus === last)) {
          event.preventDefault();
          (event.shiftKey ? last ?? dialog : first ?? dialog).focus({ preventScroll: true });
        }
      }
    };
    document.addEventListener('keydown', onKey, true);
    return () => {
      document.removeEventListener('keydown', onKey, true);
      if (previous?.isConnected && !previous.closest('[inert]')) previous.focus({ preventScroll: true });
    };
  }, [active, dialogRef, originRef]);
}
