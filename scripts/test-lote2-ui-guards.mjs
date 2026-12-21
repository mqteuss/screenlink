import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const read = rel => readFileSync(path.join(ROOT, rel), 'utf8');

// 1. LobbyStage: keeps floating + speed-dial, accessible join modal focus trap & return-focus
{
  const lobby = read('src/components/LobbyStage.tsx');
  assert.match(lobby, /className=\{`sl-fab-main /, 'Must keep floating + speed-dial button');
  assert.match(lobby, /Nova chamada/, 'Must keep Nova chamada menu item');
  assert.match(lobby, /Código ou link/, 'Must keep Código ou link menu item');
  assert.match(lobby, /ArrowUp.*ArrowDown/, 'Speed-dial must support ArrowUp/ArrowDown keyboard nav');
  assert.match(lobby, /fabMainRef\.current\?\.focus\(\)/, 'Escape on speed-dial must return focus to .sl-fab-main');
  assert.match(lobby, /event\.key === 'Tab'/, 'Join modal must implement Tab/Shift+Tab focus trap');
  assert.match(lobby, /lastFocusedRef/, 'Join modal must save and restore focus to trigger');
  assert.match(lobby, /aria-describedby=\{joinEntryError \? 'join-room-error' : undefined\}/, 'Join input must link error message conditionally');
  assert.match(lobby, /id="join-room-error"[^>]*role="alert"[^>]*aria-live="assertive"/, 'Join error must be an assertive alert region');
  assert.match(lobby, /joinEntryError && <span[^>]*>\{invalidEntryMessage\}<\/span>/, 'Join error text must only render during error state');
}

// 2. OnboardingDialog: 3 truthful steps, preserved screen sharing promise, focus return, neutral charcoal CSS
{
  const onboarding = read('src/components/OnboardingDialog.tsx');
  const stepEyebrows = [...onboarding.matchAll(/eyebrow:\s*'([^']+)'/g)].map(m => m[1]);
  assert.deepEqual(stepEyebrows, ['Mensagens', 'Chamadas', 'Na chamada'], 'Onboarding must have 3 truthful steps');
  assert.match(onboarding, /SQLite local/, 'Step 1 must mention local SQLite history');
  assert.match(onboarding, /preview-fab-stack/, 'Step 2 mock must show bottom-right + speed-dial');
  assert.doesNotMatch(onboarding, /preview-start-button/, 'Step 2 mock must not show old inline start button');
  assert.match(onboarding, /Parar de compartilhar não encerra a chamada/, 'Step 3 must preserve exact stop-sharing contract');
  assert.match(onboarding, /previousFocusRef/, 'OnboardingDialog must save and restore focus on close');
  assert.match(onboarding, /currentActive === first \|\| currentActive === dialog/, 'Tab trap must handle Shift+Tab on dialog container');

  const onboardingCss = read('src/components/OnboardingDialog.css');
  assert.match(onboardingCss, /#171717/, 'Onboarding CSS must use neutral charcoal #171717');
  assert.match(onboardingCss, /#212121/, 'Onboarding CSS must use neutral charcoal #212121');
  assert.match(onboardingCss, /#2A2A2A/, 'Onboarding CSS must use neutral charcoal #2A2A2A');
  assert.match(onboardingCss, /prefers-reduced-motion:\s*reduce/, 'Onboarding CSS must respect prefers-reduced-motion');
  assert.match(onboardingCss, /:focus-visible/, 'Onboarding CSS must provide focus-visible rings');
}

// 3. TopBar: accessible connection disclosure + compact Convidar menu (no hover-only dead tooltip)
{
  const topbar = read('src/components/TopBar.tsx');
  assert.doesNotMatch(topbar, /topbar-connection-tooltip/, 'Hover-only connection tooltip must be replaced');
  assert.match(topbar, /aria-expanded=\{connectionOpen\}/, 'Connection pill must be a disclosure button');
  assert.match(topbar, /aria-controls="topbar-connection-popover"/, 'Connection pill must control #topbar-connection-popover');
  assert.match(topbar, /id="topbar-connection-popover"/, 'Connection popover must exist');
  assert.match(topbar, /Mídia P2P preservada enquanto a sinalização reconecta\./, 'Reconnect note must be honest and clear');
  assert.match(topbar, /Compartilhe o código ou link para conectar alguém\./, 'Empty-room note must be honest and clear');
  assert.match(topbar, /Latência/, 'Connection popover must show Latência row');
  assert.match(topbar, /Perda/, 'Connection popover must show Perda row');
  assert.match(topbar, /Pares P2P/, 'Connection popover must show Pares P2P row');
  assert.match(topbar, /Rota/, 'Connection popover must show Rota row');
  assert.match(topbar, /useCompactDesktop/, 'TopBar must adapt cleanly at <= 1120px');
  assert.match(topbar, /aria-haspopup="menu"/, 'Compact Convidar button must expose menu semantics');
  assert.match(topbar, /id="topbar-invite-menu"/, 'Compact invite menu must exist');
  assert.match(topbar, /inviteBtnRef\.current\?\.focus\(\)/, 'Escape in invite menu must restore focus');
  assert.match(topbar, /connectionBtnRef\.current\?\.focus\(\)/, 'Escape in connection popover must restore focus');

  const roomCss = read('src/room.css');
  assert.doesNotMatch(roomCss, /\.topbar-connection-tooltip/, 'Hover-only tooltip CSS must be removed');
  assert.match(roomCss, /\.topbar-connection-popover/, 'Connection popover CSS must exist');
  assert.match(roomCss, /\.topbar-invite-menu/, 'Compact invite menu CSS must exist');
  assert.match(roomCss, /\.sl-calls-preset-pill[\s\S]*?font-size:\s*11\.5px/, 'Preset pill must be visually quieter');
}

// 4. SettingsModal: remove redundant subtitles & duplicate version/resolution readouts
{
  const settings = read('src/components/SettingsModal.tsx');
  assert.doesNotMatch(settings, /<small>Entrada e saída<\/small>/, 'Dispositivos redundant subtitle must be removed');
  assert.doesNotMatch(settings, /<small>Este dispositivo<\/small>/, 'Volumes redundant subtitle must be removed');
  assert.doesNotMatch(settings, /<small>Microfone<\/small>/, 'Tratamento de voz redundant subtitle must be removed');
  assert.doesNotMatch(settings, /<small>Preferências locais<\/small>/, 'Movimento e guia redundant subtitle must be removed');
  assert.match(settings, /props\.automaticQuality \? 'Automático' : 'Manual'/, 'Qualidade header must show Automático/Manual without duplicating resolution/FPS');
  assert.match(settings, /\{props\.activeResolution\}p · até \{props\.activeFps\} FPS/, 'Resolution/FPS must still appear once inside switch copy');
  const versionMatches = settings.match(/Versão \{props\.desktopUpdate\.currentVersion\}/g) ?? [];
  assert.equal(versionMatches.length, 1, 'Versão X.Y.Z must appear exactly once in Aplicativo Desktop');
  assert.match(settings, /Rever guia rápido/, 'Rever guia rápido control must remain intact');
}

// 5. electron/loading.html: neutral startup copy
{
  const loading = read('electron/loading.html');
  assert.match(loading, /<h1>ScreenLink<\/h1>/, 'loading.html heading must be neutral ScreenLink');
  assert.match(loading, /<p>Abrindo o ScreenLink<\/p>/, 'loading.html subtitle must be Abrindo o ScreenLink');
  assert.doesNotMatch(loading, /Preparando sua sala/, 'loading.html must not assume launching into a room');
}

console.log('Lote 2 UI/UX PC guards passed (5/5).');
