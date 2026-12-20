import { useId, useState } from 'react';

export function PasswordField({ className, value, creating, onChange }: {
  className: string; value: string; creating: boolean; onChange: (value: string) => void;
}) {
  const id = useId();
  const [visible, setVisible] = useState(false);
  return (
    <div className={className + ' sl-password-field'}>
      <label htmlFor={id}>Senha</label>
      <div className="sl-password-control">
        <input id={id} type={visible ? 'text' : 'password'} name="password"
          value={value} onChange={e => onChange(e.target.value)}
          autoComplete={creating ? 'new-password' : 'current-password'}
          autoCapitalize="none" spellCheck={false}
          placeholder={creating ? 'Mínimo 6 caracteres' : 'Sua senha'} minLength={6} required />
        <button type="button" aria-controls={id}
          aria-label={visible ? 'Ocultar senha' : 'Mostrar senha'}
          onClick={() => setVisible(v => !v)}>
          <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round">
            {visible
              ? <path d="m3 3 18 18M9.5 5.4A11 11 0 0 1 12 5c6.5 0 10 7 10 7a20 20 0 0 1-3.3 4.3M6.2 6.8A19 19 0 0 0 2 12s3.5 7 10 7c1.7 0 3.2-.4 4.6-1.2M9.9 9.9a3 3 0 0 0 4.2 4.2" />
              : <><path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12Z" /><circle cx="12" cy="12" r="3" /></>}
          </svg>
        </button>
      </div>
    </div>
  );
}
