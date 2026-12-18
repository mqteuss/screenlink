import { memo, useId, type CSSProperties } from 'react';
import { Icon } from './Icons';

export const AVATARS = [
  { id: 'orbit', label: 'Órbita', colors: ['#8ee6ed', '#387f99'], face: 'robot' },
  { id: 'nova', label: 'Nova', colors: ['#ffcf91', '#9c5e7e'], face: 'fox' },
  { id: 'pixel', label: 'Pixel', colors: ['#a9d18e', '#397266'], face: 'frog' },
  { id: 'lumen', label: 'Lumen', colors: ['#dbb5ff', '#6656ac'], face: 'cat' },
  { id: 'byte', label: 'Byte', colors: ['#ffd0d0', '#a55367'], face: 'bear' },
  { id: 'echo', label: 'Echo', colors: ['#bfd0ff', '#91a9ef'], face: 'owl' }
] as const;

export function normalizeAvatar(value: unknown) {
  const avatar = String(value || '');
  if (AVATARS.some(item => item.id === avatar)) return avatar;
  if (/^data:image\/(?:jpeg|png|webp);base64,[a-z0-9+/=]+$/i.test(avatar) && avatar.length <= 32_000) return avatar;
  return 'orbit';
}

export const Avatar = memo(function Avatar({
  avatar,
  name,
  speaking = false,
  leader = false,
  online,
  size = 'normal'
}: {
  avatar: string;
  name: string;
  speaking?: boolean;
  leader?: boolean;
  online?: boolean;
  size?: 'xs' | 'small' | 'normal' | 'large';
}) {
  const gradientId = `avatar-bg-${useId().replace(/:/g, '')}`;
  const isCustom = /^data:image\/(?:jpeg|png|webp);base64,/i.test(avatar);
  const preset = AVATARS.find(item => item.id === avatar) ?? AVATARS[0];

  return (
    <span
      className={`preset-avatar avatar-${size} ${isCustom ? 'custom-avatar' : ''} ${speaking ? 'is-speaking' : ''}`}
      style={!isCustom ? ({ '--avatar-a': preset.colors[0], '--avatar-b': preset.colors[1] } as CSSProperties) : undefined}
      title={name}
    >
      {isCustom ? (
        <img src={avatar} alt="" draggable={false} />
      ) : (
        <svg viewBox="0 0 64 64" aria-hidden="true">
          <circle cx="32" cy="32" r="31" fill={`url(#${gradientId})`} opacity=".98" />
          <defs>
            <linearGradient id={gradientId} x1="10" y1="8" x2="54" y2="58">
              <stop stopColor="var(--avatar-a)" />
              <stop offset="1" stopColor="var(--avatar-b)" />
            </linearGradient>
          </defs>
          {preset.face === 'robot' && (
            <>
              <rect x="14" y="16" width="36" height="34" rx="13" fill="rgba(5,25,32,.78)" />
              <circle cx="25" cy="32" r="4" fill="var(--avatar-a)" />
              <circle cx="39" cy="32" r="4" fill="var(--avatar-a)" />
              <path d="M25 41c4 3 10 3 14 0" fill="none" stroke="#fff" strokeWidth="2.4" strokeLinecap="round" />
            </>
          )}
          {preset.face === 'fox' && (
            <>
              <path d="M13 17 25 22h14l12-5-5 31H18l-5-31Z" fill="rgba(85,36,35,.76)" />
              <path d="m22 32 10 14 10-14" fill="#fff0d5" />
              <circle cx="24" cy="30" r="3" />
              <circle cx="40" cy="30" r="3" />
            </>
          )}
          {preset.face === 'frog' && (
            <>
              <circle cx="21" cy="23" r="9" fill="#d9f3b8" />
              <circle cx="43" cy="23" r="9" fill="#d9f3b8" />
              <ellipse cx="32" cy="36" rx="21" ry="17" fill="#7db779" />
              <circle cx="21" cy="23" r="3" />
              <circle cx="43" cy="23" r="3" />
              <path d="M24 41c5 3 11 3 16 0" fill="none" stroke="#173c35" strokeWidth="2.5" strokeLinecap="round" />
            </>
          )}
          {preset.face === 'cat' && (
            <>
              <path d="m14 23 5-13 10 9h6l10-9 5 13-4 29H18l-4-29Z" fill="rgba(45,32,81,.76)" />
              <path d="M23 31h5M36 31h5M28 42c3 2 5 2 8 0" fill="none" stroke="#fff" strokeWidth="2.6" strokeLinecap="round" />
            </>
          )}
          {preset.face === 'bear' && (
            <>
              <circle cx="18" cy="20" r="8" fill="#784b52" />
              <circle cx="46" cy="20" r="8" fill="#784b52" />
              <circle cx="32" cy="34" r="20" fill="#a96f70" />
              <circle cx="25" cy="31" r="3" />
              <circle cx="39" cy="31" r="3" />
              <ellipse cx="32" cy="40" rx="7" ry="5" fill="#eed0bc" />
            </>
          )}
          {preset.face === 'owl' && (
            <g>
              <path d="M15.2 17.1c4.9-4.9 11.1-5.1 16.8-1 5.7-4.1 11.9-3.9 16.8 1 4.8 4.8 5.3 15.3 1.6 22.5C47.2 46 41.4 50 32 50s-15.2-4-18.4-10.4c-3.7-7.2-3.2-17.7 1.6-22.5Z" fill="#4d5f8f" />
              <circle cx="24.2" cy="29.3" r="10.1" fill="#f5f7ff" />
              <circle cx="24.2" cy="29.3" r="3.15" fill="#05070b" />
              <circle cx="39.8" cy="29.3" r="10.1" fill="#f5f7ff" />
              <circle cx="39.8" cy="29.3" r="3.15" fill="#05070b" />
              <path d="m28.4 39.2 7.2-.05-3.55 5.25Z" fill="#f3c86f" />
            </g>
          )}
        </svg>
      )}
      {leader && (
        <span className="avatar-crown" aria-label="Líder da sala">
          <Icon name="crown" />
        </span>
      )}
      {typeof online === 'boolean' && (
        <i className={`avatar-presence-dot ${online ? 'is-online' : ''}`} aria-hidden="true" />
      )}
    </span>
  );
});
