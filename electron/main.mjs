import { app, autoUpdater as nativeUpdater, BrowserWindow, dialog, ipcMain, Menu, nativeImage, Notification, powerSaveBlocker, session, shell, Tray } from 'electron';
import { readFileSync } from 'node:fs';
import { createServer as createNetServer } from 'node:net';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { registerDisplayMedia } from './display-picker.mjs';
import { mediaPermissionKind } from './media-permissions.mjs';
import { registerProfileIpc } from './profile-store.mjs';
import { registerMessagesDbIpc } from './messages-db.mjs';
import { registerTrayResidence, restoreScreenLink } from './tray-residence.mjs';
import { registerIncomingAlerts } from './incoming-alerts.mjs';
import { registerAutoUpdates } from './update-manager.mjs';

const ELECTRON_DIR = path.dirname(fileURLToPath(import.meta.url));
const APP_ROOT = path.resolve(ELECTRON_DIR, '..');
const PRELOAD_PATH = path.join(ELECTRON_DIR, 'preload.cjs');
const APP_ID = 'app.screenlink.desktop';
const DEFAULT_APP_URL = 'https://screenlink-jgnx.onrender.com/';
const ALLOWED_PERMISSIONS = new Set([
  'clipboard-sanitized-write',
  'display-capture',
  'fullscreen',
  'media'
]);

let mainWindow = null;
let trustedOrigin = '';
let appUrlToLoad = '';
let disposeProfileIpc = null;
let disposeMessagesDbIpc = null;
let disposeDisplayMedia = null;
let updateManager = null;
let disposeIncomingAlerts = null;
let trayResidence = null;
let powerSaveBlockerId = null;
let microphonePermissionState = 'prompt';
let microphonePermissionRequest = null;

app.commandLine.appendSwitch('autoplay-policy', 'no-user-gesture-required');
// Mantém a captura de tela em 60 FPS no Windows (evita o teto padrão de 50% de CPU do capturador
// WebRTC) e impede que o Chromium reduza a taxa de quadros quando o app fica atrás de outra janela.
app.commandLine.appendSwitch('webrtc-max-cpu-consumption-percentage', '100');
app.commandLine.appendSwitch('disable-renderer-backgrounding');
app.commandLine.appendSwitch('disable-background-timer-throttling');
app.commandLine.appendSwitch('disable-backgrounding-occluded-windows');
app.commandLine.appendSwitch('disable-features', 'CalculateNativeWinOcclusion');
app.setName('ScreenLink');
app.setAppUserModelId(APP_ID);

function originOf(value) {
  try {
    return new URL(value).origin;
  } catch {
    return '';
  }
}

function normalizeAppUrl(value) {
  if (!value) return '';
  try {
    const url = new URL(value);
    const loopback = url.hostname === 'localhost' || url.hostname === '127.0.0.1' || url.hostname === '[::1]';
    if (url.protocol !== 'https:' && !(url.protocol === 'http:' && loopback)) return '';
    return url.href;
  } catch {
    return '';
  }
}

function isTrustedUrl(value) {
  return Boolean(trustedOrigin) && originOf(value) === trustedOrigin;
}

function isSafeExternalUrl(value) {
  try {
    const url = new URL(value);
    return url.protocol === 'https:' || url.protocol === 'http:' || url.protocol === 'mailto:';
  } catch {
    return false;
  }
}

function isTrustedSender(event) {
  const frameUrl = event?.senderFrame?.url || event?.sender?.getURL?.() || '';
  return isTrustedUrl(frameUrl);
}

function requestMicrophonePermission() {
  if (microphonePermissionState === 'granted') return Promise.resolve(true);
  if (microphonePermissionState === 'denied') return Promise.resolve(false);
  if (microphonePermissionRequest) return microphonePermissionRequest;

  const options = {
    type: 'question',
    title: 'Permitir microfone',
    message: 'Permitir que o ScreenLink use seu microfone?',
    detail: 'O áudio é enviado diretamente aos participantes da chamada. O ScreenLink não grava a conversa.',
    buttons: ['Permitir', 'Agora não'],
    defaultId: 0,
    cancelId: 1,
    noLink: true
  };
  const prompt = mainWindow && !mainWindow.isDestroyed()
    ? dialog.showMessageBox(mainWindow, options)
    : dialog.showMessageBox(options);
  microphonePermissionRequest = prompt
    .then(result => {
      microphonePermissionState = result.response === 0 ? 'granted' : 'denied';
      return microphonePermissionState === 'granted';
    })
    .catch(() => {
      microphonePermissionState = 'denied';
      return false;
    })
    .finally(() => {
      microphonePermissionRequest = null;
    });
  return microphonePermissionRequest;
}

function probePort(port) {
  return new Promise(resolve => {
    const probe = createNetServer();
    probe.unref();
    probe.once('error', () => resolve(false));
    probe.listen({ host: '0.0.0.0', port, exclusive: true }, () => {
      probe.close(() => resolve(true));
    });
  });
}

async function findAvailablePort(firstPort = 8787, attempts = 40) {
  for (let offset = 0; offset < attempts; offset += 1) {
    const port = firstPort + offset;
    if (await probePort(port)) return port;
  }
  throw new Error('Nenhuma porta local livre foi encontrada para iniciar o ScreenLink.');
}

async function waitForHealth(origin, timeoutMs = 15_000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      const response = await fetch(`${origin}/health`, { cache: 'no-store' });
      if (response.ok) return;
    } catch {
      // O servidor local pode ainda estar carregando os módulos empacotados.
    }
    await new Promise(resolve => setTimeout(resolve, 150));
  }
  throw new Error('O servidor local do ScreenLink não respondeu a tempo.');
}

async function startBundledServer() {
  const port = await findAvailablePort();
  process.env.PORT = String(port);
  process.env.HOST = '0.0.0.0';
  process.env.SCREENLINK_EMBEDDED = '1';
  const localOrigin = `http://127.0.0.1:${port}`;
  await import(pathToFileURL(path.join(APP_ROOT, 'server.mjs')).href);
  await waitForHealth(localOrigin);
  return localOrigin;
}

async function waitForRemoteHealth(appUrl, timeoutMs = 55_000) {
  const healthUrl = new URL('/health', appUrl).href;
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      const response = await fetch(healthUrl, {
        cache: 'no-store',
        signal: AbortSignal.timeout(6_000)
      });
      if (response.ok) return;
    } catch {
      // O Render pode estar em cold start; a tela de abertura permanece visível.
    }
    await new Promise(resolve => setTimeout(resolve, 500));
  }
  throw new Error('O serviço público não respondeu a tempo.');
}

async function resolveAppUrl() {
  const configuredValue = String(process.env.SCREENLINK_APP_URL || '').trim();
  if (configuredValue.toLowerCase() === 'local') return startBundledServer();

  const remoteUrl = normalizeAppUrl(configuredValue || DEFAULT_APP_URL);
  if (!remoteUrl) throw new Error('SCREENLINK_APP_URL precisa ser HTTPS ou uma origem local segura.');
  try {
    await waitForRemoteHealth(remoteUrl);
    return remoteUrl;
  } catch (error) {
    console.warn('Serviço público indisponível; iniciando o modo local.', error);
    return startBundledServer();
  }
}

function configureSession() {
  const appSession = session.defaultSession;

  appSession.setPermissionCheckHandler((webContents, permission, requestingOrigin) => {
    const source = requestingOrigin || webContents?.getURL?.() || '';
    if (!ALLOWED_PERMISSIONS.has(permission) || !isTrustedUrl(source)) return false;
    if (permission === 'media') return microphonePermissionState !== 'denied';
    return true;
  });

  appSession.setPermissionRequestHandler((webContents, permission, callback, details) => {
    const source = details?.requestingUrl || webContents?.getURL?.() || '';
    if (!ALLOWED_PERMISSIONS.has(permission) || !isTrustedUrl(source)) {
      callback(false);
      return;
    }
    if (permission !== 'media') {
      callback(true);
      return;
    }

    const mediaKind = mediaPermissionKind(details);
    if (mediaKind === 'display') {
      callback(true);
      return;
    }
    if (mediaKind !== 'microphone') {
      callback(false);
      return;
    }
    void requestMicrophonePermission().then(callback);
  });

  disposeDisplayMedia = registerDisplayMedia({
    targetSession: appSession,
    getParentWindow: () => mainWindow,
    isTrustedSender,
    isTrustedRequest: request => {
      try {
        const isTopFrame = !request.frame || request.frame === request.frame.top;
        return isTopFrame && isTrustedUrl(request.securityOrigin);
      } catch {
        return false;
      }
    }
  });
}

function configureWindowSecurity(window) {
  window.webContents.on('preload-error', (_event, preloadPath, error) => {
    console.error(`Falha ao carregar o preload ${preloadPath}.`, error);
  });

  window.webContents.setWindowOpenHandler(({ url }) => {
    if (isSafeExternalUrl(url)) void shell.openExternal(url);
    return { action: 'deny' };
  });

  window.webContents.on('will-navigate', (event, url) => {
    if (isTrustedUrl(url)) return;
    event.preventDefault();
    if (isSafeExternalUrl(url)) void shell.openExternal(url);
  });

  window.webContents.on('will-attach-webview', event => event.preventDefault());
}

async function createMainWindow() {
  const window = new BrowserWindow({
    width: 1440,
    height: 900,
    minWidth: 920,
    minHeight: 620,
    show: false,
    title: 'ScreenLink',
    backgroundColor: '#212121',
    autoHideMenuBar: true,
    webPreferences: {
      preload: PRELOAD_PATH,
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      webSecurity: true,
      spellcheck: false,
      backgroundThrottling: false,
      devTools: !app.isPackaged
    }
  });

  window.webContents.setBackgroundThrottling(false);
  mainWindow = window;
  configureWindowSecurity(window);
  window.once('ready-to-show', () => window.show());
  window.on('close', event => trayResidence?.beforeClose(event, window));
  window.on('session-end', () => trayResidence?.beginQuit());
  window.on('show', () => trayResidence?.windowShown());
  window.webContents.on('did-navigate', () => trayResidence?.windowNavigated());
  window.on('closed', () => {
    if (mainWindow === window) mainWindow = null;
  });
  await window.loadFile(path.join(ELECTRON_DIR, 'loading.html'));
  return window;
}

function setCallPowerBehavior(active) {
  const started = powerSaveBlockerId !== null && powerSaveBlocker.isStarted(powerSaveBlockerId);
  if (active && !started) powerSaveBlockerId = powerSaveBlocker.start('prevent-app-suspension');
  else if (!active && started) {
    powerSaveBlocker.stop(powerSaveBlockerId);
    powerSaveBlockerId = null;
  }
}

async function bootstrap() {
  setCallPowerBehavior(true);
  configureSession();
  disposeIncomingAlerts = registerIncomingAlerts({ ipcMain, Notification, getWindow: () => mainWindow, isTrustedSender });
  disposeProfileIpc = registerProfileIpc({
    ipcMain,
    userDataDirectory: app.getPath('userData'),
    isTrustedSender
  });
  disposeMessagesDbIpc = registerMessagesDbIpc({
    ipcMain,
    getDbPath: () => path.join(app.getPath('userData'), 'screenlink-messages.sqlite'),
    isTrustedSender,
    openPath: targetPath => shell.openPath(targetPath),
    showItemInFolder: targetPath => shell.showItemInFolder(targetPath)
  });
  updateManager = registerAutoUpdates({
    ipcMain,
    app,
    getMainWindow: () => mainWindow,
    isTrustedSender
  });

  trayResidence = registerTrayResidence({
    app, nativeUpdater, ipcMain, Tray, Menu, isTrustedSender,
    icon: () => nativeImage.createFromBuffer(readFileSync(path.join(APP_ROOT, 'dist', 'icons', 'icon-192.png'))),
    getWindow: () => mainWindow,
    preferenceFile: path.join(app.getPath('userData'), 'screenlink-tray.json'),
    // Listening to messages in the tray must not keep the whole PC awake while idle.
    onResidentIdle: idle => setCallPowerBehavior(!idle),
    confirmEnable: async win => {
      const { response } = await dialog.showMessageBox(win, {
        type: 'question',
        title: 'Manter o ScreenLink na bandeja?',
        message: 'O ScreenLink continuará aberto em segundo plano.',
        detail: 'Fechar a janela não encerra conexões nem chamadas. Para sair de verdade, clique com o botão direito no ícone do ScreenLink na bandeja e escolha “Sair”.',
        buttons: ['Cancelar', 'Manter na bandeja'],
        defaultId: 0, cancelId: 0, noLink: true
      });
      return response === 1;
    }
  });

  const window = await createMainWindow();
  const appUrl = await resolveAppUrl();
  appUrlToLoad = appUrl;
  trustedOrigin = originOf(appUrl);
  if (!trustedOrigin) throw new Error('A origem do ScreenLink é inválida.');
  await window.loadURL(appUrl);
  updateManager.start();
}

const hasSingleInstanceLock = app.requestSingleInstanceLock();

if (!hasSingleInstanceLock) {
  app.quit();
} else {
  app.on('second-instance', () => {
    restoreScreenLink(mainWindow);
  });

  app.whenReady()
    .then(bootstrap)
    .catch(error => {
      console.error(error);
      dialog.showErrorBox('ScreenLink não iniciou', error instanceof Error ? error.message : String(error));
      app.quit();
    });
}

app.on('activate', () => {
  if (!mainWindow && appUrlToLoad) {
    void createMainWindow()
      .then(window => window.loadURL(appUrlToLoad))
      .catch(console.error);
  }
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});

app.on('will-quit', () => {
  setCallPowerBehavior(false);
  disposeDisplayMedia?.();
  disposeDisplayMedia = null;
  disposeProfileIpc?.();
  disposeProfileIpc = null;
  disposeMessagesDbIpc?.();
  disposeMessagesDbIpc = null;
  trayResidence?.dispose();
  trayResidence = null;
  disposeIncomingAlerts?.();
  updateManager?.dispose();
  updateManager = null;
});
