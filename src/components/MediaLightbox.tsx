import { memo, useCallback, useLayoutEffect, useRef, useState } from 'react';
import { motionReduced, sourceTransform } from '../liquidMotion';
import { Icon } from './Icons';

export interface MediaLightboxItem {
  url: string;
  kind: 'image' | 'video';
  name: string;
  senderName: string;
  sentAt: number;
  source?: HTMLElement | null;
}
const TIME = new Intl.DateTimeFormat('pt-BR', {
  day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit'
});

export interface MediaLightboxProps {
  item: MediaLightboxItem | null;
  onClose: () => void;
}

function Viewer({ item, onClose }: { item: MediaLightboxItem; onClose: () => void }) {
  const [zoomed, setZoomed] = useState(false);
  const dialog = useRef<HTMLDialogElement>(null);
  const media = useRef<HTMLDivElement>(null);
  const close = useRef<HTMLButtonElement>(null);
  const latestClose = useRef(onClose);
  const anim = useRef<Animation | null>(null);
  const entered = useRef(false);
  const closing = useRef(false);
  useLayoutEffect(() => { latestClose.current = onClose; }, [onClose]);

  const enter = useCallback(() => {
    const el = media.current;
    if (!el || !dialog.current?.open || entered.current || closing.current || !el.offsetHeight) return;
    entered.current = true;
    if (motionReduced(el) || !el.animate) return;
    const origin = sourceTransform(item.source, el);
    anim.current = el.animate([
      { transform: origin ?? 'scale(.97)', opacity: origin ? .62 : .85 },
      { transform: 'none', opacity: 1 }
    ], { duration: origin ? 270 : 155, easing: 'cubic-bezier(.2,.78,.22,1)' });
  }, [item.source]);

  const dismiss = () => {
    if (closing.current) return;
    const el = media.current;
    closing.current = true;
    // If the user closes during entry, reverse from the current presentation
    // instead of teleporting to the fully open pose first.
    const current = el && getComputedStyle(el);
    const from = { transform: current?.transform ?? 'none', opacity: current?.opacity ?? '1' };
    anim.current?.cancel();
    const origin = el && !zoomed && sourceTransform(item.source, el);
    if (!el || !origin || motionReduced(el) || !el.animate) { latestClose.current(); return; }
    const exit = el.animate([from, { transform: origin, opacity: .42 }],
      { duration: 155, easing: 'cubic-bezier(.42,0,.82,.35)', fill: 'forwards' });
    anim.current = exit;
    exit.finished.then(() => { if (dialog.current?.open) latestClose.current(); }, () => {});
  };

  useLayoutEffect(() => {
    const el = dialog.current;
    if (!el) return;
    const origin = item.source ?? (document.activeElement instanceof HTMLElement ? document.activeElement : null);
    el.showModal();
    close.current?.focus({ preventScroll: true });
    const reduced = window.matchMedia('(prefers-reduced-motion: reduce)');
    const check = () => {
      if (!motionReduced(el)) return;
      anim.current?.cancel();
      if (closing.current) latestClose.current();
    };
    reduced.addEventListener('change', check);
    const observer = new MutationObserver(check);
    const shell = el.closest('.sl-shell');
    if (shell) observer.observe(shell, { attributes: true, attributeFilter: ['class'] });
    if (media.current?.querySelector('img')?.complete ||
        (media.current?.querySelector('video')?.readyState ?? 0) >= 1) enter();
    return () => {
      reduced.removeEventListener('change', check); observer.disconnect();
      anim.current?.cancel(); entered.current = false; closing.current = false;
      el.close();
      if (origin?.isConnected) origin.focus({ preventScroll: true });
    };
  }, [enter, item.source]);

  return (
    <dialog ref={dialog} className="sl-lightbox" role="dialog" aria-modal="true"
      aria-label={item.name || (item.kind === 'video' ? 'Vídeo' : 'Foto')}
      onCancel={event => { event.preventDefault(); dismiss(); }}
      onKeyDown={event => {
        if (event.key === 'Escape') { event.preventDefault(); event.stopPropagation(); dismiss(); }
      }}
      onClick={event => { if (event.target === event.currentTarget) dismiss(); }}>
      <header className="sl-lightbox-bar">
        <div className="sl-lightbox-meta"><strong>{item.senderName}</strong>
          <small>{item.name ? item.name + ' · ' : ''}{TIME.format(item.sentAt)}</small>
        </div>
        <div className="sl-lightbox-actions">
          <a className="sl-lightbox-btn" href={item.url} download={item.name || (item.kind === 'video' ? 'video.mp4' : 'foto.jpg')}
            aria-label="Baixar arquivo" title="Baixar"><Icon name="download" /></a>
          <button ref={close} type="button" className="sl-lightbox-btn" onClick={dismiss}
            aria-label="Fechar visualização" title="Fechar (Esc)"><Icon name="x" /></button>
        </div>
      </header>
      <div className="sl-lightbox-stage" onClick={event => { if (event.target === event.currentTarget) dismiss(); }}>
        <div ref={media} className="sl-lightbox-geometry">
          {item.kind === 'image' ? (
            <button type="button" className="sl-lightbox-zoom" aria-label={zoomed ? 'Reduzir foto' : 'Ampliar foto'}
              aria-pressed={zoomed} onClick={() => setZoomed(value => !value)}>
              <img src={item.url} alt={item.name || 'Foto'} className={`sl-lightbox-image ${zoomed ? 'is-zoomed' : ''}`}
                onLoad={enter} draggable={false} />
            </button>
          ) : <video src={item.url} className="sl-lightbox-video" controls autoPlay playsInline onLoadedMetadata={enter} />}
        </div>
      </div>
    </dialog>
  );
}

export const MediaLightbox = memo(function MediaLightbox({ item, onClose }: MediaLightboxProps) {
  return item ? <Viewer key={item.url} item={item} onClose={onClose} /> : null;
});
