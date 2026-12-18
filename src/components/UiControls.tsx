import { memo, useEffect, useRef, useState, type CSSProperties } from 'react';
import { Icon } from './Icons';

export function reducedInterfaceMotion() {
  return window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

export function motionMilliseconds(property: string, fallback: number) {
  const raw = window.getComputedStyle(document.documentElement).getPropertyValue(property).trim();
  const value = Number.parseFloat(raw);
  if (!Number.isFinite(value)) return fallback;
  return raw.endsWith('s') && !raw.endsWith('ms') ? value * 1000 : value;
}

export const MotionText = memo(function MotionText({ value, enabled }: { value: string; enabled: boolean }) {
  const [displayed, setDisplayed] = useState(value);
  const displayedRef = useRef(value);
  const [phase, setPhase] = useState('');
  const elementRef = useRef<HTMLSpanElement>(null);

  useEffect(() => {
    if (value === displayedRef.current) return undefined;
    if (!enabled || reducedInterfaceMotion()) {
      displayedRef.current = value;
      setDisplayed(value);
      setPhase('');
      return undefined;
    }

    let frame: number | null = null;
    setPhase('is-exit');
    const timer = window.setTimeout(() => {
      displayedRef.current = value;
      setDisplayed(value);
      setPhase('is-enter-start');
      frame = window.requestAnimationFrame(() => {
        if (elementRef.current) void elementRef.current.offsetHeight;
        setPhase('');
      });
    }, motionMilliseconds('--text-swap-dur', 150));

    return () => {
      window.clearTimeout(timer);
      if (frame !== null) window.cancelAnimationFrame(frame);
    };
  }, [enabled, value]);

  return <span ref={elementRef} className={`t-text-swap ${phase}`}>{displayed}</span>;
});

export const MotionSwitch = memo(function MotionSwitch({ on, compact = false }: { on: boolean; compact?: boolean }) {
  if (compact) return <i className="t-toggle" data-on={on ? 'true' : 'false'}><b className="t-toggle-thumb" /></i>;
  return <span className="toggle-row-switch t-toggle" data-on={on ? 'true' : 'false'}><i className="t-toggle-thumb" /></span>;
});

export function SegmentedSelector<T extends number>({
  label,
  suffix,
  options,
  value,
  disabled = false,
  fullWidth = false,
  onChange
}: {
  label: string;
  suffix: string;
  options: T[];
  value: T;
  disabled?: boolean;
  fullWidth?: boolean;
  onChange: (value: T) => void;
}) {
  const activeIndex = Math.max(0, options.indexOf(value));
  return (
    <fieldset className={`profile-fieldset ${fullWidth ? 'is-full-width' : ''}`}>
      <legend>
        <span>{label}</span>
        {suffix && <small>{suffix}</small>}
      </legend>
      <div
        className="segmented-control"
        style={{ '--active-index': activeIndex, '--option-count': options.length } as CSSProperties}
      >
        {options.map(option => (
          <button
            key={option}
            className={option === value ? 'is-active' : ''}
            type="button"
            disabled={disabled}
            onClick={() => onChange(option)}
          >
            {option}{label === 'Resolução' ? 'p' : ''}
          </button>
        ))}
      </div>
    </fieldset>
  );
}

/**
 * Inline accordion device selector: expands downward inside its own container
 * so it NEVER overflows or clips against viewport/stage edges.
 */
export const InlineDeviceSelector = memo(function InlineDeviceSelector({
  label,
  input = false,
  devices,
  value,
  onChange
}: {
  label: string;
  input?: boolean;
  devices: MediaDeviceInfo[];
  value: string;
  onChange: (deviceId: string) => void;
}) {
  const kind = input ? 'audioinput' : 'audiooutput';
  const [open, setOpen] = useState(false);
  const available = devices.filter(device => device.kind === kind);
  const selected = available.find(device => device.deviceId === value);

  return (
    <div className={`inline-device-picker ${open ? 'is-open' : ''}`}>
      <button
        type="button"
        className="inline-device-trigger"
        onClick={() => setOpen(current => !current)}
        aria-expanded={open}
      >
        <Icon name={kind === 'audioinput' ? 'microphone' : 'volume'} />
        <span>
          <strong>{label}</strong>
          <small>{selected?.label || 'Padrão do sistema'}</small>
        </span>
        <Icon name="chevronDown" />
      </button>
      {open && (
        <div className="inline-device-list" role="listbox" aria-label={label}>
          {[{ deviceId: '', label: 'Padrão do sistema' }, ...available].map((device, index) => {
            const active = device.deviceId === value;
            return (
              <button
                key={`${device.deviceId || 'default'}-${index}`}
                type="button"
                role="option"
                aria-selected={active}
                className={active ? 'is-selected' : ''}
                onClick={() => {
                  onChange(device.deviceId);
                  setOpen(false);
                }}
              >
                <Icon name={kind === 'audioinput' ? 'microphone' : 'volume'} />
                <span>{device.label || `${label} ${index + 1}`}</span>
                {active && <Icon name="check" />}
              </button>
            );
          })}
        </div>
      )}
    </div>
  );
});
