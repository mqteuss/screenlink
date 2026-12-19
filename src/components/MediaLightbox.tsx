import { memo, useEffect, useState } from 'react';
import { Icon } from './Icons';

export interface MediaLightboxItem {
  url: string;
  kind: 'image' | 'video';
  name: string;
  senderName: string;
  sentAt: number;
}

const LIGHTBOX_TIME_FORMAT = new Intl.DateTimeFormat('pt-BR', {
  day: '2-digit',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit'
});

export interface MediaLightboxProps {
  item: MediaLightboxItem | null;
  onClose: () => void;
}

export const MediaLightbox = memo(function MediaLightbox({ item, onClose }: MediaLightboxProps) {
  const [zoomed, setZoomed] = useState(false);

  useEffect(() => {
    setZoomed(false);
  }, [item?.url]);

  useEffect(() => {
    if (!item) return undefined;
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        onClose();
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [item, onClose]);

  if (!item) return null;

  const formattedTime = LIGHTBOX_TIME_FORMAT.format(item.sentAt);
  const downloadName = item.name || (item.kind === 'video' ? 'video.mp4' : 'foto.jpg');

  return (
    <div
      className="sl-lightbox"
      role="dialog"
      aria-modal="true"
      aria-label={item.name || (item.kind === 'video' ? 'Vídeo' : 'Foto')}
      onClick={event => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <header className="sl-lightbox-bar">
        <div className="sl-lightbox-meta">
          <strong>{item.senderName}</strong>
          <small>
            {item.name ? `${item.name} · ` : ''}
            {formattedTime}
          </small>
        </div>

        <div className="sl-lightbox-actions">
          <a
            className="sl-lightbox-btn"
            href={item.url}
            download={downloadName}
            aria-label="Baixar arquivo"
            title="Baixar"
          >
            <Icon name="download" />
          </a>
          <button
            type="button"
            className="sl-lightbox-btn"
            onClick={onClose}
            aria-label="Fechar visualização"
            title="Fechar (Esc)"
          >
            <Icon name="x" />
          </button>
        </div>
      </header>

      <div
        className="sl-lightbox-stage"
        onClick={event => {
          if (event.target === event.currentTarget) onClose();
        }}
      >
        {item.kind === 'image' ? (
          <img
            src={item.url}
            alt={item.name || 'Foto'}
            className={`sl-lightbox-image ${zoomed ? 'is-zoomed' : ''}`}
            onClick={() => setZoomed(current => !current)}
            draggable={false}
          />
        ) : (
          <video
            src={item.url}
            className="sl-lightbox-video"
            controls
            autoPlay
            playsInline
          />
        )}
      </div>
    </div>
  );
});
