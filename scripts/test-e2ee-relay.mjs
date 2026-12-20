import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import {
  base64ToBytes,
  buildE2eeAad,
  bytesToBase64,
  decryptRelayEnvelope,
  deriveE2eeAesKeyBytes,
  encryptRelayEnvelope,
  generateE2eeDeviceId,
  generateE2eeKeyPair,
  getOrCreateLocalE2eeDevice
} from '../src/e2eeCrypto.ts';

const DEVICE_ID_REGEX = /^[A-Za-z0-9_-]{8,64}$/;

// 1. Device ID format and override creation (Node without localStorage)
const generatedId = generateE2eeDeviceId();
assert.match(generatedId, DEVICE_ID_REGEX, 'generated deviceId must satisfy regex');

const aliceKeys = await generateE2eeKeyPair();
const bobKeys = await generateE2eeKeyPair();
const eveKeys = await generateE2eeKeyPair();

assert.ok(aliceKeys.publicKeySpki.length > 60, 'SPKI public key must be non-empty base64');
assert.ok(aliceKeys.privateKeyPkcs8.length > 60, 'PKCS8 private key must be non-empty base64');
assert.ok(bobKeys.publicKeySpki !== aliceKeys.publicKeySpki, 'key pairs must be distinct');

const bobDevice = await getOrCreateLocalE2eeDevice({
  deviceId: 'dev_bob_test_0001',
  keyPair: bobKeys
});
assert.equal(bobDevice.deviceId, 'dev_bob_test_0001');
assert.equal(bobDevice.publicKeySpki, bobKeys.publicKeySpki);

// 2. Round-trip base64 helper with >32KB payload (chunked path)
const bigBytes = new Uint8Array(40_000);
for (let i = 0; i < bigBytes.length; i += 1) {
  bigBytes[i] = i % 256;
}
assert.deepEqual(base64ToBytes(bytesToBase64(bigBytes)), bigBytes);

// 3. Exact 2-step HKDF-SHA256 parity check against node:crypto HMAC-SHA256
const sharedSecretVec = new Uint8Array(32);
for (let i = 0; i < 32; i += 1) sharedSecretVec[i] = i + 1;
const ivVec = new Uint8Array(12);
for (let i = 0; i < 12; i += 1) ivVec[i] = 0xa0 + i;

const derivedWebCrypto = await deriveE2eeAesKeyBytes(sharedSecretVec, ivVec);
const expectedPrk = createHmac('sha256', ivVec).update(sharedSecretVec).digest();
const infoWithCounter = Buffer.concat([
  Buffer.from('screenlink-e2ee-v1', 'utf8'),
  Buffer.from([0x01])
]);
const expectedAesKey = new Uint8Array(
  createHmac('sha256', expectedPrk).update(infoWithCounter).digest()
);
assert.equal(derivedWebCrypto.byteLength, 32, 'derived AES key must be 32 bytes (AES-256)');
assert.deepEqual(derivedWebCrypto, expectedAesKey, 'HKDF-SHA256 must match 2-step HMAC-SHA256 byte-for-byte');

// Verify AAD encoding
assert.equal(
  new TextDecoder().decode(buildE2eeAad('u1', 'u2', 'dev_abc12345', 'msg-42')),
  'u1:u2:dev_abc12345:msg-42'
);

// 4. Round-trip DM envelope (with Unicode, emoji, replyTo, media metadata)
const dmEnvelope = {
  kind: 'dm',
  payload: {
    id: 'dm-uuid-1234',
    senderId: 'user-alice',
    senderName: 'Alice São Paulo',
    senderHandle: 'alice.sp',
    senderAvatar: 'orbit',
    recipientId: 'user-bob',
    text: 'Olá! Áudio gravado e criptografado ponta a ponta 🔒🎙️',
    sentAt: 1766188800000,
    replyTo: { id: 'dm-prev-1', senderName: 'Bob', text: 'Oi!' },
    media: {
      id: 'm_12345_abc',
      kind: 'audio',
      mime: 'audio/webm',
      name: 'audio.webm',
      size: 18432,
      durationMs: 4200,
      totalChunks: 1
    }
  }
};

const encDm1 = await encryptRelayEnvelope({
  senderId: 'user-alice',
  recipientId: 'user-bob',
  recipientDeviceId: bobDevice.deviceId,
  recipientPublicKeySpki: bobDevice.publicKeySpki,
  messageId: 'dm-uuid-1234',
  envelope: dmEnvelope
});
const encDm2 = await encryptRelayEnvelope({
  senderId: 'user-alice',
  recipientId: 'user-bob',
  recipientDeviceId: bobDevice.deviceId,
  recipientPublicKeySpki: bobDevice.publicKeySpki,
  messageId: 'dm-uuid-1234',
  envelope: dmEnvelope
});
assert.notEqual(encDm1.epkSpki, encDm2.epkSpki, 'each message must use a fresh ephemeral ECDH key');
assert.notEqual(encDm1.ivB64, encDm2.ivB64, 'each message must use a fresh random IV');
assert.notEqual(encDm1.ciphertextB64, encDm2.ciphertextB64, 'ciphertexts must differ');
assert.ok(!encDm1.ciphertextB64.includes('Alice'), 'ciphertext must not leak plaintext');

const decDm = await decryptRelayEnvelope({
  senderId: 'user-alice',
  recipientId: 'user-bob',
  recipientDeviceId: bobDevice.deviceId,
  messageId: 'dm-uuid-1234',
  epkSpki: encDm1.epkSpki,
  ivB64: encDm1.ivB64,
  ciphertextB64: encDm1.ciphertextB64,
  privateKey: bobDevice.privateKey
});
assert.deepEqual(decDm, dmEnvelope);

// 5. Round-trip dm-react envelope
const reactEnvelope = {
  kind: 'dm-react',
  payload: {
    messageId: 'dm-uuid-1234',
    senderId: 'user-alice',
    recipientId: 'user-bob',
    emoji: '🔥'
  }
};
const reactMsgId = 'react:dm-uuid-1234:user-alice:1766188800123';
const encReact = await encryptRelayEnvelope({
  senderId: 'user-alice',
  recipientId: 'user-bob',
  recipientDeviceId: bobDevice.deviceId,
  recipientPublicKeySpki: bobDevice.publicKeySpki,
  messageId: reactMsgId,
  envelope: reactEnvelope
});
const decReact = await decryptRelayEnvelope({
  senderId: 'user-alice',
  recipientId: 'user-bob',
  recipientDeviceId: bobDevice.deviceId,
  messageId: reactMsgId,
  ...encReact,
  privateKey: bobDevice.privateKey
});
assert.deepEqual(decReact, reactEnvelope);

// 6. Round-trip dm-avatar envelope (large data URL)
const fakeAvatar = `data:image/png;base64,${'A'.repeat(24_000)}`;
const avatarEnvelope = {
  kind: 'dm-avatar',
  payload: {
    senderId: 'user-alice',
    recipientId: 'user-bob',
    avatar: fakeAvatar,
    updatedAt: 1766188800999
  }
};
const avatarMsgId = 'avatar:user-alice:1766188800999';
const encAvatar = await encryptRelayEnvelope({
  senderId: 'user-alice',
  recipientId: 'user-bob',
  recipientDeviceId: bobDevice.deviceId,
  recipientPublicKeySpki: bobDevice.publicKeySpki,
  messageId: avatarMsgId,
  envelope: avatarEnvelope
});
const decAvatar = await decryptRelayEnvelope({
  senderId: 'user-alice',
  recipientId: 'user-bob',
  recipientDeviceId: bobDevice.deviceId,
  messageId: avatarMsgId,
  ...encAvatar,
  privateKey: bobDevice.privateKey
});
assert.deepEqual(decAvatar, avatarEnvelope);

// 7. Wrong recipient private key fails cleanly -> null
const wrongKeyRes = await decryptRelayEnvelope({
  senderId: 'user-alice',
  recipientId: 'user-bob',
  recipientDeviceId: bobDevice.deviceId,
  messageId: 'dm-uuid-1234',
  ...encDm1,
  privateKey: eveKeys.privateKey
});
assert.equal(wrongKeyRes, null, 'wrong recipient key must return null');

// 8. AAD tamper rejection for every single field -> null
const aadCases = [
  { senderId: 'user-mallory', recipientId: 'user-bob', recipientDeviceId: bobDevice.deviceId, messageId: 'dm-uuid-1234' },
  { senderId: 'user-alice', recipientId: 'user-eve', recipientDeviceId: bobDevice.deviceId, messageId: 'dm-uuid-1234' },
  { senderId: 'user-alice', recipientId: 'user-bob', recipientDeviceId: 'dev_other_9999', messageId: 'dm-uuid-1234' },
  { senderId: 'user-alice', recipientId: 'user-bob', recipientDeviceId: bobDevice.deviceId, messageId: 'dm-uuid-9999' }
];
for (const aadCase of aadCases) {
  const res = await decryptRelayEnvelope({
    ...aadCase,
    ...encDm1,
    privateKey: bobDevice.privateKey
  });
  assert.equal(res, null, `tampered AAD must return null: ${JSON.stringify(aadCase)}`);
}

// 9. Ciphertext & IV bit-flip rejection -> null
const tamperedCt = base64ToBytes(encDm1.ciphertextB64);
tamperedCt[0] ^= 0x01;
assert.equal(
  await decryptRelayEnvelope({
    senderId: 'user-alice',
    recipientId: 'user-bob',
    recipientDeviceId: bobDevice.deviceId,
    messageId: 'dm-uuid-1234',
    epkSpki: encDm1.epkSpki,
    ivB64: encDm1.ivB64,
    ciphertextB64: bytesToBase64(tamperedCt),
    privateKey: bobDevice.privateKey
  }),
  null,
  'tampered ciphertext must return null'
);

const tamperedIv = base64ToBytes(encDm1.ivB64);
tamperedIv[tamperedIv.length - 1] ^= 0x80;
assert.equal(
  await decryptRelayEnvelope({
    senderId: 'user-alice',
    recipientId: 'user-bob',
    recipientDeviceId: bobDevice.deviceId,
    messageId: 'dm-uuid-1234',
    epkSpki: encDm1.epkSpki,
    ivB64: bytesToBase64(tamperedIv),
    ciphertextB64: encDm1.ciphertextB64,
    privateKey: bobDevice.privateKey
  }),
  null,
  'tampered IV must return null'
);

console.log('E2EE relay tests passed (screenlink-e2ee-v1): HKDF parity, dm/dm-react/dm-avatar round-trip, wrong key & AAD/ciphertext tamper rejection.');
