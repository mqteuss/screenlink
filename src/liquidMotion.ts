/** Timing/geometry adaptations for ScreenLink, not Apple's renderer. */
export function motionReduced(element: Element | null) {
  return Boolean(element?.closest('.animations-disabled')) ||
    window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

export function preferredScroll(element: Element): ScrollBehavior {
  return motionReduced(element) ? 'instant' : 'smooth';
}

/** Measured source and destination, composited without sampling the video or page behind them. */
export function sourceTransform(source: Element | null | undefined, surface: HTMLElement) {
  if (!source?.isConnected) return null;
  const a = source.getBoundingClientRect();
  const b = surface.getBoundingClientRect();
  if (Math.min(a.width, a.height, b.width, b.height) < 1 ||
      a.bottom <= 0 || a.right <= 0 || a.top >= window.innerHeight || a.left >= window.innerWidth) return null;
  const x = a.left + a.width / 2 - b.left - b.width / 2;
  const y = a.top + a.height / 2 - b.top - b.height / 2;
  // Keep photos proportional even when a square thumbnail opens to a panorama.
  const s = Math.max(.06, Math.min(1, a.width / b.width, a.height / b.height));
  return `translate3d(${x}px,${y}px,0) scale(${s})`;
}
