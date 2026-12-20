export type IncomingAlertKind = 'message' | 'invite';
export const ALERT_PREF = 'screenlink.incoming-alerts.v1';
export type AlertPermission = 'granted' | 'default' | 'denied' | 'unsupported';

declare global {
  interface Window {
    screenLinkAlerts?: {
      supported(): Promise<boolean>;
      show(kind: IncomingAlertKind): Promise<boolean>;
      clear(): Promise<void>;
    };
  }
}

export function appIsForeground() {
  return document.visibilityState === 'visible' && document.hasFocus();
}
export function freshIncoming(sentAt: number, now = Date.now()) {
  return Number.isFinite(sentAt) && sentAt >= now - 120_000 && sentAt <= now + 60_000;
}
export function freshInvite(createdAt: string, expiresAt: string, now = Date.now()) {
  return freshIncoming(Date.parse(createdAt), now) && Date.parse(expiresAt) > now;
}

export async function alertPermission(request = false): Promise<AlertPermission> {
  if (window.screenLinkAlerts) {
    try { return await window.screenLinkAlerts.supported() ? 'granted' : 'unsupported'; }
    catch { return 'unsupported'; }
  }
  // Older desktop shells explicitly deny web notifications. Never prompt as if they supported it.
  if (window.screenLinkDesktop?.isDesktop || !window.isSecureContext || !('Notification' in window)) return 'unsupported';
  try {
    if (request && Notification.permission === 'default') return await Notification.requestPermission();
    return Notification.permission;
  } catch { return 'unsupported'; }
}

const visible = new Map<IncomingAlertKind, Notification>();
export function clearSystemAlerts() {
  for (const alert of visible.values()) alert.close();
  visible.clear();
  void window.screenLinkAlerts?.clear().catch(() => {});
}

export function showSystemAlert(kind: IncomingAlertKind) {
  if (appIsForeground()) return;
  try {
    if (localStorage.getItem(ALERT_PREF) !== 'true') return;
    if (window.screenLinkAlerts) {
      void window.screenLinkAlerts.show(kind).catch(() => {});
      return;
    }
    if (!('Notification' in window) || !window.isSecureContext || Notification.permission !== 'granted') return;
    // No sender, private text, room code, token, avatar URL, or device sound.
    visible.get(kind)?.close();
    const notification = new Notification(kind === 'invite' ? 'Convite para chamada' : 'Nova mensagem', {
      body: kind === 'invite' ? 'Abra o ScreenLink para ver o convite.' : 'Abra o ScreenLink para ler.',
      tag: 'screenlink-' + kind, icon: '/icons/icon-192.png', silent: true
    });
    visible.set(kind, notification);
    notification.onclick = () => {
      if (visible.get(kind) !== notification) return;
      window.focus();
      notification.close();
    };
    notification.onclose = () => { if (visible.get(kind) === notification) visible.delete(kind); };
  } catch { /* Notification availability must never interrupt persistence or delivery receipts. */ }
}

// The ledger covers reconnect/reload and cooperating tabs. Only opaque IDs and expiry are stored;
// it is intentionally separate from chat, read receipts, content and authorization.
const seen = new Map<string, number>();
export async function claimIncomingAlert(key: string, now = Date.now()): Promise<boolean> {
  const claim = () => {
    const store = 'screenlink.alert-ledger.v1';
    let disk: [string, number][] = [];
    try {
      const raw: unknown = JSON.parse(localStorage.getItem(store) || '[]');
      if (Array.isArray(raw)) disk = raw.slice(-160).filter((e): e is [string, number] => Array.isArray(e) &&
        typeof e[0] === 'string' && typeof e[1] === 'number' && e[1] > now);
    } catch { /* In-memory fallback when storage is unavailable. */ }
    for (const [id, expires] of seen) if (expires <= now) seen.delete(id);
    if (seen.has(key) || disk.some(([id]) => id === key)) return false;
    seen.set(key, now + 180_000);
    if (seen.size > 160) seen.delete(seen.keys().next().value!);
    try { localStorage.setItem(store, JSON.stringify([...disk.slice(-159), [key, now + 180_000]])); } catch { /* best effort */ }
    return true;
  };
  if (navigator.locks) {
    try { return await navigator.locks.request('screenlink-incoming-alert', claim); } catch { /* unavailable */ }
  }
  return claim();
}
