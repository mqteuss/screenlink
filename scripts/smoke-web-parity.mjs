import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import { existsSync, readdirSync } from 'node:fs';
import { mkdtemp, readFile } from 'node:fs/promises';
import { createServer } from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { promisify } from 'node:util';

// Purpose-built QA fixture: a real dist bundle, anonymous browser, no remote services.
const runFile = promisify(execFile);
const root = fileURLToPath(new URL('../', import.meta.url));
const dist = path.resolve(process.env.SCREENLINK_QA_DIST || path.join(root, 'dist'));
const packageDirs = [process.env['ProgramFiles(x86)'], process.env.ProgramFiles, process.env.LOCALAPPDATA].filter(Boolean);
const browserCache = path.join(process.env.LOCALAPPDATA || '', 'ms-playwright');
const cachedHeadlessShells = process.env.LOCALAPPDATA && existsSync(browserCache)
  ? readdirSync(browserCache).filter(name => /^chromium_headless_shell-[0-9]+$/.test(name))
    .sort((a, b) => b.localeCompare(a, undefined, { numeric: true }))
    .map(name => path.join(browserCache, name, 'chrome-headless-shell-win64', 'chrome-headless-shell.exe'))
  : [];
const browser = [
  process.env.SCREENLINK_QA_BROWSER,
  ...cachedHeadlessShells,
  ...packageDirs.flatMap(dir => [
    path.join(dir, 'Microsoft', 'Edge', 'Application', 'msedge.exe'),
    path.join(dir, 'Google', 'Chrome', 'Application', 'chrome.exe')
  ])
].find(candidate => candidate && path.isAbsolute(candidate) && existsSync(candidate));
assert(browser, 'Use an existing Chromium/Edge binary or set SCREENLINK_QA_BROWSER to its absolute path.');
assert(existsSync(path.join(dist, 'index.html')), 'Build dist first: npm run build.');

const indexHtml = await readFile(path.join(dist, 'index.html'), 'utf8');
const mimeTypes = new Map([
  ['.js', 'text/javascript'], ['.css', 'text/css'], ['.html', 'text/html'], ['.svg', 'image/svg+xml'],
  ['.png', 'image/png'], ['.webp', 'image/webp'], ['.ico', 'image/x-icon'],
  ['.woff', 'font/woff'], ['.woff2', 'font/woff2'], ['.wasm', 'application/wasm'],
  ['.json', 'application/json'], ['.webmanifest', 'application/manifest+json']
]);
const viewports = [1440, 320];
const csp = "default-src 'self'; connect-src 'self'; form-action 'self'; frame-src 'self'; " +
  "img-src 'self' data: blob:; media-src 'self' blob:; style-src 'self' 'unsafe-inline'; " +
  "script-src 'self' 'wasm-unsafe-eval'; worker-src 'self' blob:; object-src 'none'; base-uri 'none'";

function browserFixture() {
  const issue = (message) => { throw new Error(message); };
  const startedAt = performance.now();
  const wait = async (probe, name) => {
    for (;;) {
      const value = probe();
      if (value) return value;
      if (performance.now() - startedAt > 7500) issue(name);
      await new Promise(resolve => setTimeout(resolve, 24));
    }
  };
  const by = selector => document.querySelector(selector);
  const label = element => (element.getAttribute('aria-label') || element.innerText || element.title || '').trim();
  const visible = element => Boolean(element && element.getClientRects().length && getComputedStyle(element).visibility !== 'hidden');
  const button = (match, container = document) =>
    [...container.querySelectorAll('button,[role="button"],[role="menuitem"]')]
      .find(element => visible(element) && element.tabIndex >= 0 && !element.disabled
        && !element.closest('[inert],[aria-hidden="true"]') && match.test(label(element)));
  const shell = '.sl-shell';
  const heading = () => [...document.querySelectorAll('h1,h2')].find(e => visible(e) && /^Chamadas$/i.test(e.innerText.trim()));
  const modal = () => [...document.querySelectorAll('[role="dialog"]')].find(
    e => visible(e) && /código|entrar em chamada/i.test(e.getAttribute('aria-label') || e.innerText)
  );
  const publish = value => {
    const octets = new TextEncoder().encode(JSON.stringify(value));
    parent.document.documentElement.dataset.qaResult = [...octets].map(octet => octet.toString(16).padStart(2, '0')).join('');
  };
  function inViewport(element, name) {
    const rect = element?.getBoundingClientRect();
    if (!rect || rect.width <= 0 || rect.left < -2 || rect.right > innerWidth + 2) {
      issue(name + ' fora da largura ' + innerWidth);
    }
    return { x: Math.round(rect.x), width: Math.round(rect.width) };
  }
  async function run() {
    await wait(() => by(shell), 'app did not mount');
    if (!heading()) {
      const calls = await wait(() => button(/^Chamadas$/i) || button(/^Nova chamada ou entrar por código$/i, by('.sl-sidebar') || document), 'Calls navigation not found');
      inViewport(calls, 'Chamadas');
      calls.click();
    }
    await wait(heading, 'Calls did not open');
    let opener = button(/^(Entrar com )?código ou link$/i);
    let restoreFocus = opener;
    if (!opener) {
      const fab = await wait(() => by('.sl-fab-main') || button(/Nova chamada|Entrar por código|Ações de chamada/i), 'Call launcher not found');
      inViewport(fab, 'Ações de chamada');
      fab.click();
      opener = await wait(() => button(/Código ou link/i, by('.sl-fab-actions') || document), 'Join action not found');
      restoreFocus = fab;
    }
    const launcherBounds = inViewport(opener, 'Código ou link');
    opener.focus();
    opener.click();

    const dialog = await wait(modal, 'Join dialog did not open');
    const input = await wait(() => dialog.querySelector('input'), 'Code input not found');
    const fieldBounds = inViewport(input, 'Campo de código');
    await wait(() => document.activeElement === input, 'Modal did not focus the code field');
    const setValue = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
    setValue.call(input, '!');
    input.dispatchEvent(new Event('input', { bubbles: true }));
    const submit = await wait(() => dialog.querySelector('button[type="submit"]:not([disabled])'), 'Join button did not enable');
    inViewport(submit, 'Entrar');
    submit.click();
    await wait(() => [...dialog.querySelectorAll('[role="alert"]')].some(node => node.innerText.trim()), 'No alert for invalid code');
    if (!modal()) issue('Invalid input caused navigation');

    document.activeElement.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', code: 'Escape', bubbles: true }));
    await wait(() => !modal(), 'Escape did not dismiss the dialog');
    await wait(() => document.activeElement === restoreFocus || restoreFocus.contains(document.activeElement), 'Focus not restored');
    const navSelector = '[aria-label="Navegação principal"]';
    const homeNav = by(navSelector);
    if (!homeNav && new URLSearchParams(location.search).get('nav') === 'required') issue('Home navigation missing');
    let home = null;
    if (homeNav) {
      if (document.querySelectorAll(navSelector).length !== 1) issue('Duplicate home navigation');
      const conversations = button(/^Conversas/i, homeNav);
      const calls = button(/^Chamadas$/i, homeNav);
      if (!conversations || !calls) issue('Missing Home destinations');
      await wait(() => calls.getAttribute('aria-current') === 'page', 'Calls not marked current');
      if (getComputedStyle(homeNav).backgroundColor !== 'rgb(0, 0, 0)') issue('Home navigation is not AMOLED');
      const pill = by('.sl-home-nav-pill');
      if (!pill) issue('Missing Home navigation selection indicator');
      const transition = getComputedStyle(pill).transitionProperty;
      if (transition !== 'transform' && transition !== 'none') issue('Selection indicator animates more than its transform');
      if ([conversations, calls].some(target => target.getBoundingClientRect().height < 44)) issue('Home touch target below 44 pixels');
      inViewport(homeNav, 'Navegação principal');
      conversations.focus();
      conversations.click();
      await wait(() => button(/^Conversas/i, by(navSelector) || document)?.getAttribute('aria-current') === 'page', 'Conversations not marked current');
      await wait(() => document.activeElement === conversations, 'Home did not retain focus on Conversations');
      if (document.documentElement.scrollWidth > innerWidth + 2) issue('Horizontal overflow on Home');
      const selectedPane = by(innerWidth <= 768 ? '.sl-sidebar' : '.sl-home-conversations');
      const motionAllowed = !matchMedia('(prefers-reduced-motion: reduce)').matches && !by('.animations-disabled');
      if (!motionAllowed && (getComputedStyle(selectedPane).animationName !== 'none' || transition !== 'none')) issue('Reduced motion ignored');
      if (motionAllowed && getComputedStyle(selectedPane).animationName !== 'sl-enter-tab-content') issue('Tab content does not move');
      const openSettings = await wait(() => button(/^Configurações$/i, by('.sl-sidebar')), 'Settings entry unavailable');
      openSettings.click();
      const password = await wait(() => by('input[name="password"]'), 'Password missing');
      if (password.type !== 'password' || password.autocomplete !== 'current-password') issue('Password not masked/autofillable');
      const setPassword = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
      setPassword.call(password, 'sample-local-only');
      password.dispatchEvent(new Event('input', { bubbles: true }));
      const eye = button(/^Mostrar senha$/i);
      if (!eye || eye.getAttribute('aria-controls') !== password.id) issue('Missing password control');
      eye.click();
      await wait(() => password.type === 'text' && password.value === 'sample-local-only', 'Reveal discarded the password');
      const hide = button(/^Ocultar senha$/i); hide.click();
      await wait(() => password.type === 'password', 'Password not concealed');
      const signUp = [...document.querySelectorAll('.sl-auth-tabs button')].find(b => /Criar conta/.test(b.textContent));
      signUp.click();
      await wait(() => by('input[autocomplete="new-password"]')?.type === 'password', 'Sign-up password missing');
      const audioTab = [...document.querySelectorAll('.settings-nav-item')].find(b => /Áudio/.test(b.textContent));
      audioTab.click();
      const gain = await wait(() => by('#settings-input-volume'), 'Audio controls did not mount');
      const out = by('#settings-output-volume');
      if (!out || gain.max !== '150' || out.max !== '100') issue('Volume limits changed');
      setPassword.call(gain, '75');
      gain.dispatchEvent(new Event('input', { bubbles: true }));
      await wait(() => gain.getAttribute('aria-valuetext') === '75%' && gain.style.getPropertyValue('--sl-volume-fill') === '50%', 'Volume value and fill disagree');
      home = { navCount: 1, navigation: ['calls', 'conversations'], transition, movingContent: motionAllowed, credentialToggle: true, gainPercent: 75 };
    }
    publish({ ok: true, width: innerWidth, launcherBounds, fieldBounds, invalidCodeAlert: true, escapeRestoredFocus: true, home });
  }
  void run().catch(error => publish({
    ok: false,
    width: innerWidth,
    error: error.message,
    formDiagnostic: { alertText: by('#join-room-error')?.textContent, className: by('#join-room-error')?.parentElement.className, invalid: by('[aria-label="Código ou link"]')?.getAttribute('aria-invalid'), readyState: document.readyState },
    buttons: [...document.querySelectorAll('button')].filter(visible).map(e => [label(e), e.tabIndex, e.getAttribute('aria-expanded')]).slice(0, 28)
  }));
}

const frameScript = "localStorage.setItem('screenlink-onboarding-v1','complete');\n(" + browserFixture + ")();";
const server = createServer(async (req, res) => {
  res.setHeader('Content-Security-Policy', csp);
  res.setHeader('Permissions-Policy', 'camera=(), microphone=(), display-capture=(), geolocation=()');
  res.setHeader('Cache-Control', 'no-store');
  const pathname = new URL(req.url, 'http://127.0.0.1').pathname;
  const reply = (type, body) => {
    res.setHeader('Content-Type', type + '; charset=utf-8');
    res.end(body);
  };
  try {
    if (req.method !== 'GET') { res.writeHead(405).end(); return; }
    if (pathname.startsWith('/qa-viewport/')) {
      const width = Number(pathname.split('/').at(-1));
      if (!viewports.includes(width)) { res.writeHead(404).end(); return; }
      const query = process.env.SCREENLINK_QA_REQUIRE_HOME_NAV === '1' ? '?nav=required' : '';
      reply('text/html', '<!doctype html><title>ScreenLink local QA</title><iframe title="ScreenLink QA" style="display:block;border:0;width:' + width + 'px;height:800px" src="/qa-app' + query + '"></iframe>');
      return;
    }
    if (pathname === '/qa-app') {
      reply('text/html', indexHtml.replace('</head>', '<script src="/qa-flow.js"></script></head>'));
      return;
    }
    if (pathname === '/qa-flow.js') { reply('text/javascript', frameScript); return; }
    if (pathname === '/runtime-config') {
      reply('application/json', JSON.stringify({ viewerOrigin: 'http://127.0.0.1:' + server.address().port, mode: 'p2p-mesh', turnEnabled: false }));
      return;
    }
    const absolute = path.resolve(dist, '.' + decodeURIComponent(pathname));
    if (!absolute.startsWith(dist + path.sep)) { res.writeHead(404).end(); return; }
    const mime = mimeTypes.get(path.extname(absolute));
    if (!mime) { res.writeHead(404).end(); return; }
    reply(mime, await readFile(absolute));
  } catch {
    res.writeHead(404).end();
  }
});

await new Promise((resolve, reject) => {
  server.once('error', reject);
  server.listen(0, '127.0.0.1', resolve);
});
try {
  for (const width of viewports) {
    const profile = await mkdtemp(path.join(os.tmpdir(), 'screenlink-browser-qa-'));
    const url = 'http://127.0.0.1:' + server.address().port + '/qa-viewport/' + width;
    const { stdout, stderr } = await runFile(browser, [
      ...(process.env.SCREENLINK_QA_REDUCED_MOTION === '1' ? ['--force-prefers-reduced-motion'] : []),
      '--headless=new', '--disable-gpu', '--disable-background-networking', '--disable-extensions',
      '--no-first-run', '--no-default-browser-check', '--disable-sync', '--disable-translate',
      '--user-data-dir=' + profile, '--window-size=1600,900', '--virtual-time-budget=8500', '--dump-dom', url
    ], { timeout: 35_000, windowsHide: true, maxBuffer: 2_000_000 });
    const hex = stdout.match(/data-qa-result="([a-f0-9]+)"/)?.[1];
    if (!hex && process.env.SCREENLINK_QA_DEBUG === '1') console.error({ stdout: stdout.slice(0, 600), stderr: stderr.slice(0, 500) });
    assert(hex, 'No browser verdict at ' + width + ' px. Check local assets and browser startup.');
    const result = JSON.parse(Buffer.from(hex, 'hex').toString());
    assert.equal(result.ok, true, JSON.stringify(result));
    assert.equal(result.width, width, JSON.stringify(result));
    console.log('PASS browser Calls smoke', JSON.stringify(result));
  }
} finally {
  server.closeAllConnections();
  await new Promise(resolve => server.close(resolve));
}
