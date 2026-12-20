import assert from 'node:assert/strict';
import { test } from 'node:test';
import { canStartRoom, isConfirmedInviteJoin, isTerminalRoomFailure, RoomConnectionWindow } from '../src/roomConnectionPolicy.ts';

test('opening or replacing sockets cannot renew the original 25s handshake window', () => {
  let now = 1000;
  const window = new RoomConnectionWindow(() => now);
  assert.equal(window.begin('joining'), 25_000);
  now += 8_000;
  assert.equal(window.begin('joining'), 17_000);
  now += 17_000;
  assert.equal(window.remaining(), 0);
  assert.equal(window.begin('joining'), 0);
  window.reset();
  assert.equal(window.begin('joining'), 25_000);
});

test('room ready releases join budget; automatic recovery gets one 30s window', () => {
  let now = 0;
  const window = new RoomConnectionWindow(() => now);
  window.begin('joining');
  now += 1_000;
  window.reset();
  assert.equal(window.remaining(), null);
  assert.equal(window.begin('recovering'), 30_000);
  now += 22_000;
  assert.equal(window.begin('recovering'), 8_000);
  now += 8_000;
  assert.equal(window.remaining(), 0);
});

test('only the matching account/sala/logical generation can accept an incoming room invite', () => {
  const accept = { id: 'inv', roomId: 'r', ownerId: 'u', generation: 9 };
  assert.equal(isConfirmedInviteJoin(accept, 'u', 9, 'r'), true);
  assert.equal(isConfirmedInviteJoin(accept, 'another-account', 9, 'r'), false);
  assert.equal(isConfirmedInviteJoin(accept, 'u', 10, 'r'), false);
  assert.equal(isConfirmedInviteJoin(accept, 'u', 9, 'other-room'), false);
  assert.equal(isConfirmedInviteJoin(null, 'u', 9, 'r'), false);
});

test('new room and incoming social invite cannot replace a live or pending room', () => {
  assert.equal(canStartRoom(false, false), true);
  assert.equal(canStartRoom(true, false), false);
  assert.equal(canStartRoom(false, true), false);
});

test('recovering guests may wait for their room, fatal admissions do not auto-retry', () => {
  assert.equal(isTerminalRoomFailure('ROOM_NOT_FOUND', true, false), false);
  assert.equal(isTerminalRoomFailure('ROOM_NOT_FOUND', true, true), true);
  assert.equal(isTerminalRoomFailure('ROOM_NOT_FOUND', false, false), true);
  assert.equal(isTerminalRoomFailure('HOST_OFFLINE', true, false), true);
  assert.equal(isTerminalRoomFailure('ROOM_FULL', true, false), true);
  assert.equal(isTerminalRoomFailure('CHAT_RATE_LIMIT', true, false), false);
});
