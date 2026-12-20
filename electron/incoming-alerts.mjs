// Narrow bridge: the renderer can select one fixed alert, never arbitrary text or links.
const labels = new Map([
  ['message', ['Nova mensagem', 'Abra o ScreenLink para ler.']],
  ['invite', ['Convite para chamada', 'Abra o ScreenLink para ver o convite.']]
]);

export function registerIncomingAlerts({ ipcMain, Notification, getWindow, isTrustedSender, now = Date.now }) {
  const active = new Map();
  const last = new Map();
  const trusted = (event, win) => win && !win.isDestroyed() && event.sender === win.webContents &&
    event.senderFrame === win.webContents.mainFrame && isTrustedSender(event);
  const close = () => {
    for (const notification of active.values()) notification.close();
    active.clear();
  };
  ipcMain.handle('screenlink:alerts:supported', event =>
    Boolean(trusted(event, getWindow()) && Notification.isSupported()));
  ipcMain.handle('screenlink:alerts:clear', event => { if (trusted(event, getWindow())) close(); });
  ipcMain.handle('screenlink:alerts:show', (event, kind) => {
    const win = getWindow();
    if (!trusted(event, win) || !labels.has(kind) || !Notification.isSupported() ||
        (win.isFocused() && !win.isMinimized())) return false;
    if (now() - (last.get(kind) ?? -Infinity) < 1000) return false;
    last.set(kind, now());
    active.get(kind)?.close();
    const [title, body] = labels.get(kind);
    const notification = new Notification({ title, body, silent: true });
    active.set(kind, notification);
    const forget = () => { if (active.get(kind) === notification) active.delete(kind); };
    notification.on('close', forget);
    notification.on('failed', forget);
    notification.on('click', () => {
      if (active.get(kind) !== notification || !trusted(event, win)) return;
      if (win.isMinimized()) win.restore();
      win.show();
      win.focus(); // Never auto-join, answer, enable media or open an external URL.
      notification.close();
    });
    notification.show();
    return true;
  });
  return () => {
    close();
    for (const suffix of ['supported', 'clear', 'show']) ipcMain.removeHandler('screenlink:alerts:' + suffix);
  };
}
