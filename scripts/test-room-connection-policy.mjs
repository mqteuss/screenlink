import assert from 'node:assert/strict';
import { test } from 'node:test';
import { canStartRoom, isConfirmedInviteJoin, isTerminalRoomFailure, RoomConnectionWindow, isCurrentPeerAnswer, shouldWaitForPeerAnswer, PEER_OFFER_ANSWER_MS, remotePeerInstanceChanged } from '../src/roomConnectionPolicy.ts';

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

test('a delayed answer on the same socket stays valid; an answer from a replaced socket does not', () => {
  const first = {};
  const replacement = {};
  assert.equal(isCurrentPeerAnswer('have-local-offer', first, first), true);
  assert.equal(isCurrentPeerAnswer('have-local-offer', replacement, first), false);
  assert.equal(isCurrentPeerAnswer('stable', replacement, replacement), false);
  assert.equal(isCurrentPeerAnswer('have-local-offer', null, replacement), false);
  assert.equal(shouldWaitForPeerAnswer(first, first, 500, 500 + PEER_OFFER_ANSWER_MS - 1), true);
  assert.equal(shouldWaitForPeerAnswer(first, replacement, 500, 501), false);
  assert.equal(shouldWaitForPeerAnswer(first, first, 500, 500 + PEER_OFFER_ANSWER_MS), false);
});

test('a new remote instance differs from ICE renegotiation on the same instance', () => {
  const sdp = (id, version) => 'v=0\r\no=- ' + id + ' ' + version + ' IN IP4 127.0.0.1\r\n';
  assert.equal(remotePeerInstanceChanged(sdp('1728390123456789012', 2), sdp('1728390123456789012', 3)), false);
  assert.equal(remotePeerInstanceChanged(sdp('1728390123456789012', 2), sdp('1728390123456789013', 2)), true);
  assert.equal(remotePeerInstanceChanged(sdp('12', 2), undefined), false);
});
