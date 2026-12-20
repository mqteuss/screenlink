import assert from 'node:assert/strict';
import test from 'node:test';
import {
  acknowledgeDmComposerCommit,
  canReportLatestDmViewport,
  createDmComposerStore,
  submitDmPrefix
} from '../src/dmComposerState.ts';

const media = id => ({ id, file: {}, previewUrl: 'blob:' + id, kind: 'image', name: id, sizeLabel: '1 KB' });

test('preserves ordered prefix and leaves failed attachment plus suffix staged', async () => {
  const disposed = [];
  const store = createDmComposerStore(url => disposed.push(url));
  const scope = 'owner::chat';
  store.update(scope, state => ({
    ...state, draft: 'legenda', reply: { id: 'quoted', senderName: 'Ana', text: 'Oi' },
    media: ['first', 'failure', 'last'].map(media)
  }));
  const snapshot = store.get(scope);
  const attempted = [];
  await submitDmPrefix(snapshot.media, () => true,
    async (item, index) => {
      attempted.push([item.id, index === 0 ? snapshot.draft : '', index === 0 ? snapshot.reply?.id : undefined]);
      return item.id !== 'failure';
    },
    (item, index) => store.update(scope,
      current => acknowledgeDmComposerCommit(current, snapshot, item.id, index === 0)));
  assert.deepEqual(attempted, [['first', 'legenda', 'quoted'], ['failure', '', undefined]]);
  assert.deepEqual(store.get(scope).media.map(item => item.id), ['failure', 'last']);
  assert.equal(store.get(scope).draft, '');
  assert.equal(store.get(scope).reply, null);
  assert.deepEqual(disposed, ['blob:first']);
});

test('receipt finishes after leaving without starting the next file or erasing a new draft', async () => {
  const store = createDmComposerStore(() => {});
  const scope = 'owner::chatA';
  store.update(scope, state => ({ ...state, draft: 'velho', media: ['one', 'two'].map(media) }));
  store.update('owner::chatB', state => ({ ...state, draft: 'outra conversa' }));
  const snapshot = store.get(scope);
  let active = true;
  await submitDmPrefix(snapshot.media, () => active, async item => {
    assert.equal(item.id, 'one');
    active = false;
    store.update(scope, state => ({ ...state, draft: 'novo', media: [...state.media, media('reselected')] }));
    return true; // durable insert returned just after the pane left
  }, (item, index) => store.update(scope,
    current => acknowledgeDmComposerCommit(current, snapshot, item.id, index === 0)));
  assert.equal(store.get(scope).draft, 'novo');
  assert.equal(store.get('owner::chatB').draft, 'outra conversa');
  assert.deepEqual(store.get(scope).media.map(item => item.id), ['two', 'reselected']);
});

test('rejects batches over eight before any I/O', async () => {
  await submitDmPrefix(Array.from({ length: 9 }, (_, i) => i), () => true,
    async () => assert.fail('must not persist'),
    () => assert.fail('must not acknowledge'));
});

test('read viewport requires focus, visible latest window and unobstructed bottom', () => {
  const ready = { ready: true, hasNewer: false, obstructed: false, focused: true, visibility: 'visible', pixelsFromBottom: 0 };
  assert.equal(canReportLatestDmViewport(ready), true);
  for (const patch of [
    { ready: false }, { hasNewer: true }, { obstructed: true }, { focused: false },
    { visibility: 'hidden' }, { pixelsFromBottom: 17 }
  ]) assert.equal(canReportLatestDmViewport({ ...ready, ...patch }), false);
});
