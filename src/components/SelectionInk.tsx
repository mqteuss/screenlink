import { useLayoutEffect, useRef } from 'react';

/** One persistent, non-interactive selection shape. Measure only on selection/layout changes. */
export function SelectionInk({ selection }: { selection: string }) {
  const ref = useRef<HTMLSpanElement>(null);
  useLayoutEffect(() => {
    const ink = ref.current;
    const group = ink?.parentElement;
    const selected = group?.querySelector<HTMLElement>(':scope > [aria-selected="true"]');
    if (!ink || !group || !selected) return;
    const update = () => {
      // Physical offsets work in RTL as well, and don't include ancestor scale or scroll.
      ink.style.width = selected.offsetWidth + 'px';
      ink.style.height = selected.offsetHeight + 'px';
      ink.style.transform = `translate3d(${selected.offsetLeft}px,${selected.offsetTop}px,0)`;
    };
    update();
    // Don't fly in from the first tab when opening the dialog.
    const frame = requestAnimationFrame(() => { ink.dataset.ready = 'true'; });
    const observer = new ResizeObserver(update);
    observer.observe(group);
    for (const tab of group.querySelectorAll<HTMLElement>(':scope > [role="tab"]')) observer.observe(tab);
    return () => { cancelAnimationFrame(frame); observer.disconnect(); };
  }, [selection]);
  return <span ref={ref} aria-hidden="true" className="sl-selection-ink" />;
}
