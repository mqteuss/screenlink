import assert from 'node:assert/strict';
import { createDecipheriv, createHmac } from 'node:crypto';
import {
  base64ToBytes,
  buildE2eeAad,
  buildMediaAad,
  bytesToBase64,
  decryptMediaBytes,
  decryptRelayEnvelope,
  deriveE2eeAesKeyBytes,
  encryptMediaBytes,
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

// 10. Signal-style media relay AES-256-GCM (screenlink-media-v1)
const sampleMediaId = 'm_1766188800000_bin99';
const sampleBinary = new Uint8Array(65_537);
for (let i = 0; i < sampleBinary.length; i += 1) {
  sampleBinary[i] = (i * 31 + 17) & 0xff;
}

const encMedia1 = await encryptMediaBytes(sampleMediaId, sampleBinary);
const encMedia2 = await encryptMediaBytes(sampleMediaId, sampleBinary);
const keyBytes = base64ToBytes(encMedia1.relayKeyB64);
const ivBytes = base64ToBytes(encMedia1.relayIvB64);
assert.equal(keyBytes.byteLength, 32, 'media key must be 32 bytes (AES-256)');
assert.equal(ivBytes.byteLength, 12, 'media IV must be 12 bytes (GCM nonce)');
assert.equal(encMedia1.encryptedBytes.byteLength, sampleBinary.byteLength + 16, 'ciphertext must include 16-byte GCM tag');
assert.notEqual(encMedia1.relayKeyB64, encMedia2.relayKeyB64, 'each media encryption must use a fresh random key');
assert.notEqual(encMedia1.relayIvB64, encMedia2.relayIvB64, 'each media encryption must use a fresh random IV');

// Verify wire-format parity with node:crypto AES-256-GCM (ciphertext || 16-byte tag, AAD = utf8("screenlink-media-v1:${mediaId}"))
assert.equal(
  new TextDecoder().decode(buildMediaAad(sampleMediaId)),
  `screenlink-media-v1:${sampleMediaId}`
);
const nodeDecipher = createDecipheriv('aes-256-gcm', keyBytes, ivBytes, { authTagLength: 16 });
nodeDecipher.setAAD(Buffer.from(`screenlink-media-v1:${sampleMediaId}`, 'utf8'));
nodeDecipher.setAuthTag(encMedia1.encryptedBytes.subarray(encMedia1.encryptedBytes.byteLength - 16));
const nodePlain = new Uint8Array(
  Buffer.concat([
    nodeDecipher.update(encMedia1.encryptedBytes.subarray(0, encMedia1.encryptedBytes.byteLength - 16)),
    nodeDecipher.final()
  ])
);
assert.deepEqual(nodePlain, sampleBinary, 'encrypted media must match standard AES-256-GCM ciphertext||tag format');

const decMedia = await decryptMediaBytes(
  sampleMediaId,
  encMedia1.encryptedBytes,
  encMedia1.relayKeyB64,
  encMedia1.relayIvB64
);
assert.deepEqual(decMedia, sampleBinary, 'media round-trip must recover exact binary bytes');

// Wrong mediaId AAD rejection -> null
assert.equal(
  await decryptMediaBytes('m_other_aad', encMedia1.encryptedBytes, encMedia1.relayKeyB64, encMedia1.relayIvB64),
  null,
  'wrong mediaId AAD must return null'
);

// Tampered ciphertext rejection -> null
const tamperedMediaCt = new Uint8Array(encMedia1.encryptedBytes);
tamperedMediaCt[10] ^= 0x04;
assert.equal(
  await decryptMediaBytes(sampleMediaId, tamperedMediaCt, encMedia1.relayKeyB64, encMedia1.relayIvB64),
  null,
  'tampered media ciphertext must return null'
);

// Tampered auth tag rejection -> null
const tamperedMediaTag = new Uint8Array(encMedia1.encryptedBytes);
tamperedMediaTag[tamperedMediaTag.byteLength - 1] ^= 0x01;
assert.equal(
  await decryptMediaBytes(sampleMediaId, tamperedMediaTag, encMedia1.relayKeyB64, encMedia1.relayIvB64),
  null,
  'tampered media GCM tag must return null'
);

// Validation edge cases -> null
assert.equal(await decryptMediaBytes('', encMedia1.encryptedBytes, encMedia1.relayKeyB64, encMedia1.relayIvB64), null);
assert.equal(await decryptMediaBytes(sampleMediaId, new Uint8Array(16), encMedia1.relayKeyB64, encMedia1.relayIvB64), null);
assert.equal(await decryptMediaBytes(sampleMediaId, encMedia1.encryptedBytes, bytesToBase64(new Uint8Array(16)), encMedia1.relayIvB64), null);
assert.equal(await decryptMediaBytes(sampleMediaId, encMedia1.encryptedBytes, encMedia1.relayKeyB64, bytesToBase64(new Uint8Array(8))), null);

console.log('E2EE relay tests passed (screenlink-e2ee-v1 + screenlink-media-v1): HKDF parity, dm/dm-react/dm-avatar round-trip, media AES-256-GCM round-trip, wrong key & AAD/ciphertext tamper rejection.');
