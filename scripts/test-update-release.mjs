import test from 'node:test';
import assert from 'node:assert/strict';
import { portableUpdateState } from '../electron/update-release.mjs';

function release(v) {
  return { tag_name: 'v' + v, draft: false, prerelease: false, assets: [{
    name: 'ScreenLink-Portable-x64.exe', size: 42, browser_download_url:
      'https://github.com/mqteuss/screenlink/releases/download/v' + v + '/ScreenLink-Portable-x64.exe'
  }] };
}
test('equal, republished, and older versions never offer a download', () => {
  for (const v of ['1.0.21', '1.0.20', '0.99.99']) {
    const current = portableUpdateState('1.0.21', release(v));
    assert.equal(current.status, 'current');
    assert.equal(current.version, '');
  }
});
test('a newer version needs its own official portable asset', () => {
  const next = release('1.0.100');
  assert.equal(portableUpdateState('1.0.21', next).version, '1.0.100');
  assert.throws(() => portableUpdateState('1.0.21', { ...next, assets: [] }));
  assert.throws(() => portableUpdateState('1.0.21', { ...next, assets: release('1.0.21').assets }));
});
test('unconfirmed, malformed or non-stable releases are not a current or available result', () => {
  for (const bad of [undefined, {}, { ...release('1.0.21'), prerelease: true }, { ...release('2.0.0'), draft: true }, release('latest')]) {
    assert.throws(() => portableUpdateState('1.0.21', bad));
  }
});