import { useEffect, useState } from 'react';
import { MotionSwitch } from './UiControls';

type TrayState = {
  supported: boolean;
  enabled: boolean;
  outcome: 'ok' | 'cancelled' | 'busy' | 'unavailable' | 'error';
};
declare global {
  interface Window {
    screenLinkTray?: { get(): Promise<TrayState>; set(enabled: boolean): Promise<TrayState>; setRoomActive(active: boolean): Promise<void>; };
  }
}

export function TrayResidenceControl() {
  const api = window.screenLinkTray;
  const [state, setState] = useState<TrayState | null>(null);
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState('');
  useEffect(() => {
    let live = true;
    void api?.get().then(value => { if (live) setState(value); }).catch(() => {});
    return () => { live = false; };
  }, [api]);

  if (!state?.supported || !api) return null;
  async function toggle() {
    if (!api || !state || busy) return;
    setBusy(true);
    setFeedback('');
    try {
      const value = await api.set(!state.enabled);
      setState(value);
      if (value.outcome === 'error' || value.outcome === 'unavailable') setFeedback('Não foi possível alterar a preferência. Tente novamente.');
    } catch { setFeedback('Não foi possível alterar a preferência. Tente novamente.'); }
    finally { setBusy(false); }
  }

  return <div className="voice-settings">
    <button className="voice-setting" type="button" role="switch" aria-checked={state.enabled}
      disabled={busy} onClick={() => void toggle()}>
      <span><strong>Manter na bandeja ao fechar</strong>
        <small>Ao fechar a janela, o app continua aberto em segundo plano, inclusive nas chamadas. Use “Sair” na bandeja para encerrar de verdade.</small></span>
      <MotionSwitch on={state.enabled} compact />
    </button>
    {feedback && <p className="interface-sound-feedback" role="status">{feedback}</p>}
  </div>;
}
