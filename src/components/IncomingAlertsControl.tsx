import { useEffect, useRef, useState } from 'react';
import { ALERT_PREF, alertPermission, clearSystemAlerts, type AlertPermission } from '../incomingAlerts';
import { MotionSwitch } from './UiControls';

function readEnabled() {
  try { return localStorage.getItem(ALERT_PREF) === 'true'; } catch { return false; }
}

export function IncomingAlertsControl() {
  const [permission, setPermission] = useState<AlertPermission>('default');
  const [selected, setSelected] = useState(readEnabled);
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState('');
  const revision = useRef(0);
  useEffect(() => {
    let live = true;
    function refresh() {
      const stamp = revision.current;
      void alertPermission().then(value => {
        if (live && revision.current === stamp) { setPermission(value); setSelected(readEnabled()); }
      });
    }
    refresh();
    window.addEventListener('focus', refresh);
    window.addEventListener('storage', refresh);
    return () => { live = false; window.removeEventListener('focus', refresh); window.removeEventListener('storage', refresh); };
  }, []);
  async function toggle() {
    if (busy) return;
    const disable = selected && permission === 'granted';
    revision.current++;
    setBusy(true);
    try {
      if (disable) {
        localStorage.setItem(ALERT_PREF, 'false');
        clearSystemAlerts();
        setSelected(false);
        setFeedback('Notificações desativadas.');
      } else {
        const result = await alertPermission(true);
        setPermission(result);
        localStorage.setItem(ALERT_PREF, String(result === 'granted'));
        setSelected(result === 'granted');
        setFeedback(result === 'granted' ? 'Notificações habilitadas. O sistema pode silenciá-las no modo Não perturbe.'
          : result === 'denied' ? 'Permissão bloqueada. Altere as permissões deste site no navegador.'
          : result === 'unsupported' ? 'Esta versão não oferece notificações do sistema.'
          : 'Permissão não concedida. Você pode ativar depois.');
      }
    } catch { setFeedback('Não foi possível salvar esta preferência.'); }
    finally { revision.current++; setBusy(false); }
  }
  const on = selected && permission === 'granted';
  return <div className="voice-settings">
    <button className="voice-setting" role="switch" type="button" aria-checked={on}
      disabled={busy || permission === 'unsupported'} onClick={() => void toggle()}>
      <span><strong>Notificações de mensagens e chamadas</strong>
        <small>{permission === 'unsupported' ? 'Indisponíveis nesta versão.' : 'Com o app aberto, inclusive em segundo plano. Sem mostrar o conteúdo da mensagem.'}</small></span>
      <MotionSwitch on={on} compact />
    </button>
    {feedback && <p className="interface-sound-feedback" role="status">{feedback}</p>}
  </div>;
}
