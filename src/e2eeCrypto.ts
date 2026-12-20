const E2EE_STORAGE_KEY = 'screenlink:e2ee-device:v1';
const E2EE_INFO_STRING = 'screenlink-e2ee-v1';
const MEDIA_AAD_PREFIX = 'screenlink-media-v1:';
const DEVICE_ID_REGEX = /^[A-Za-z0-9_-]{8,64}$/;
const AES_KEY_LENGTH = 32;
const AES_IV_LENGTH = 12;
const AES_TAG_BITS = 128;
const AES_TAG_BYTES = 16;

export type E2eeEnvelopeKind = 'dm' | 'dm-react' | 'dm-avatar';

export type E2eeEnvelope<T = unknown> = {
  kind: E2eeEnvelopeKind;
  payload: T;
};

export type E2eeLocalDevice = {
  deviceId: string;
  publicKeySpki: string;
  privateKey: CryptoKey;
};

export type E2eeGeneratedKeyPair = {
  publicKeySpki: string;
  privateKeyPkcs8: string;
  privateKey: CryptoKey;
};

export type E2eeEncryptedEnvelope = {
  epkSpki: string;
  ivB64: string;
  ciphertextB64: string;
};

type StoredE2eeDevice = {
  deviceId: string;
  publicKeySpki: string;
  privateKeyPkcs8: string;
};

const textEncoder = new TextEncoder();
const textDecoder = new TextDecoder();

let cachedDevicePromise: Promise<E2eeLocalDevice> | null = null;

function getSubtle(): SubtleCrypto {
  const subtle = globalThis.crypto?.subtle;
  if (!subtle) {
    throw new Error('Web Crypto SubtleCrypto indisponível neste ambiente.');
  }
  return subtle;
}

function toArrayBuffer(bytes: Uint8Array): ArrayBuffer {
  const copy = new Uint8Array(bytes.byteLength);
  copy.set(bytes);
  return copy.buffer;
}

export function bytesToBase64(bytes: Uint8Array): string {
  const chunkSize = 0x8000;
  let binary = '';
  for (let i = 0; i < bytes.length; i += chunkSize) {
    const slice = bytes.subarray(i, Math.min(i + chunkSize, bytes.length));
    binary += String.fromCharCode(...slice);
  }
  return globalThis.btoa(binary);
}

export function base64ToBytes(b64: string): Uint8Array {
  const binary = globalThis.atob(b64.trim());
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) {
    out[i] = binary.charCodeAt(i);
  }
  return out;
}

export function buildE2eeAad(
  senderId: string,
  recipientId: string,
  recipientDeviceId: string,
  messageId: string
): Uint8Array {
  return textEncoder.encode(`${senderId}:${recipientId}:${recipientDeviceId}:${messageId}`);
}

export function generateE2eeDeviceId(): string {
  if (typeof globalThis.crypto?.randomUUID === 'function') {
    return `dev_${globalThis.crypto.randomUUID().replace(/-/g, '').slice(0, 20)}`;
  }
  const rand = new Uint8Array(10);
  globalThis.crypto.getRandomValues(rand);
  let hex = '';
  for (let i = 0; i < rand.length; i += 1) {
    hex += rand[i]!.toString(16).padStart(2, '0');
  }
  return `dev_${hex}`;
}

async function hmacSha256(keyBytes: Uint8Array, dataBytes: Uint8Array): Promise<Uint8Array> {
  const subtle = getSubtle();
  const hmacKey = await subtle.importKey(
    'raw',
    toArrayBuffer(keyBytes),
    { name: 'HMAC', hash: 'SHA-256' },
    false,
    ['sign']
  );
  const sig = await subtle.sign('HMAC', hmacKey, toArrayBuffer(dataBytes));
  return new Uint8Array(sig);
}

/**
 * Exact 2-step HKDF-SHA256 matching Android JCA parity byte-for-byte:
 *   PRK = HMAC-SHA256(key = iv_12bytes, data = sharedSecret_32bytes)
 *   infoWithCounter = concat(utf8("screenlink-e2ee-v1"), Uint8Array([0x01]))
 *   aesKeyBytes = HMAC-SHA256(key = PRK, data = infoWithCounter)
 */
export async function deriveE2eeAesKeyBytes(
  sharedSecret: Uint8Array,
  iv: Uint8Array
): Promise<Uint8Array> {
  if (sharedSecret.byteLength !== 32) {
    throw new Error(`Shared secret inválido: esperado 32 bytes, recebido ${sharedSecret.byteLength}.`);
  }
  if (iv.byteLength !== AES_IV_LENGTH) {
    throw new Error(`IV inválido: esperado ${AES_IV_LENGTH} bytes, recebido ${iv.byteLength}.`);
  }
  const prk = await hmacSha256(iv, sharedSecret);
  const infoBytes = textEncoder.encode(E2EE_INFO_STRING);
  const infoWithCounter = new Uint8Array(infoBytes.byteLength + 1);
  infoWithCounter.set(infoBytes, 0);
  infoWithCounter[infoBytes.byteLength] = 0x01;
  return hmacSha256(prk, infoWithCounter);
}

async function importEcdhPublicKeySpki(spkiB64: string): Promise<CryptoKey> {
  const subtle = getSubtle();
  const spkiBytes = base64ToBytes(spkiB64);
  return subtle.importKey(
    'spki',
    toArrayBuffer(spkiBytes),
    { name: 'ECDH', namedCurve: 'P-256' },
    true,
    []
  );
}

async function importEcdhPrivateKeyPkcs8(pkcs8B64: string): Promise<CryptoKey> {
  const subtle = getSubtle();
  const pkcs8Bytes = base64ToBytes(pkcs8B64);
  return subtle.importKey(
    'pkcs8',
    toArrayBuffer(pkcs8Bytes),
    { name: 'ECDH', namedCurve: 'P-256' },
    false,
    ['deriveBits']
  );
}

export async function generateE2eeKeyPair(): Promise<E2eeGeneratedKeyPair> {
  const subtle = getSubtle();
  const pair = await subtle.generateKey(
    { name: 'ECDH', namedCurve: 'P-256' },
    true,
    ['deriveBits']
  );
  const spkiBuf = await subtle.exportKey('spki', pair.publicKey);
  const pkcs8Buf = await subtle.exportKey('pkcs8', pair.privateKey);
  return {
    publicKeySpki: bytesToBase64(new Uint8Array(spkiBuf)),
    privateKeyPkcs8: bytesToBase64(new Uint8Array(pkcs8Buf)),
    privateKey: pair.privateKey
  };
}

function readStoredDevice(): StoredE2eeDevice | null {
  try {
    if (typeof globalThis.localStorage === 'undefined') return null;
    const raw = globalThis.localStorage.getItem(E2EE_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<StoredE2eeDevice>;
    if (
      typeof parsed?.deviceId === 'string' &&
      DEVICE_ID_REGEX.test(parsed.deviceId) &&
      typeof parsed.publicKeySpki === 'string' &&
      parsed.publicKeySpki.length > 0 &&
      typeof parsed.privateKeyPkcs8 === 'string' &&
      parsed.privateKeyPkcs8.length > 0
    ) {
      return {
        deviceId: parsed.deviceId,
        publicKeySpki: parsed.publicKeySpki,
        privateKeyPkcs8: parsed.privateKeyPkcs8
      };
    }
    return null;
  } catch {
    return null;
  }
}

function writeStoredDevice(device: StoredE2eeDevice): void {
  try {
    if (typeof globalThis.localStorage === 'undefined') return;
    globalThis.localStorage.setItem(E2EE_STORAGE_KEY, JSON.stringify(device));
  } catch {
    // Sem localStorage (ex.: modo privado restrito ou testes Node) — mantém apenas em memória.
  }
}

export async function getOrCreateLocalE2eeDevice(
  override?: { deviceId?: string; keyPair?: E2eeGeneratedKeyPair }
): Promise<E2eeLocalDevice> {
  if (override?.keyPair) {
    const deviceId =
      override.deviceId && DEVICE_ID_REGEX.test(override.deviceId)
        ? override.deviceId
        : generateE2eeDeviceId();
    return {
      deviceId,
      publicKeySpki: override.keyPair.publicKeySpki,
      privateKey: override.keyPair.privateKey
    };
  }

  if (cachedDevicePromise) return cachedDevicePromise;

  cachedDevicePromise = (async () => {
    const stored = readStoredDevice();
    if (stored) {
      try {
        const privateKey = await importEcdhPrivateKeyPkcs8(stored.privateKeyPkcs8);
        return {
          deviceId: stored.deviceId,
          publicKeySpki: stored.publicKeySpki,
          privateKey
        };
      } catch {
        // Chave armazenada corrompida — regenera abaixo.
      }
    }

    const generated = await generateE2eeKeyPair();
    const deviceId = generateE2eeDeviceId();
    writeStoredDevice({
      deviceId,
      publicKeySpki: generated.publicKeySpki,
      privateKeyPkcs8: generated.privateKeyPkcs8
    });
    return {
      deviceId,
      publicKeySpki: generated.publicKeySpki,
      privateKey: generated.privateKey
    };
  })();

  try {
    return await cachedDevicePromise;
  } catch (error) {
    cachedDevicePromise = null;
    throw error;
  }
}

export async function encryptRelayEnvelope(params: {
  senderId: string;
  recipientId: string;
  recipientDeviceId: string;
  recipientPublicKeySpki: string;
  messageId: string;
  envelope: E2eeEnvelope;
}): Promise<E2eeEncryptedEnvelope> {
  const subtle = getSubtle();
  const recipientPublicKey = await importEcdhPublicKeySpki(params.recipientPublicKeySpki);

  const ephPair = await subtle.generateKey(
    { name: 'ECDH', namedCurve: 'P-256' },
    true,
    ['deriveBits']
  );
  const epkBuf = await subtle.exportKey('spki', ephPair.publicKey);
  const sharedBits = await subtle.deriveBits(
    { name: 'ECDH', public: recipientPublicKey },
    ephPair.privateKey,
    256
  );

  const iv = new Uint8Array(AES_IV_LENGTH);
  globalThis.crypto.getRandomValues(iv);

  const aesKeyBytes = await deriveE2eeAesKeyBytes(new Uint8Array(sharedBits), iv);
  const aesKey = await subtle.importKey(
    'raw',
    toArrayBuffer(aesKeyBytes),
    { name: 'AES-GCM' },
    false,
    ['encrypt']
  );

  const aad = buildE2eeAad(
    params.senderId,
    params.recipientId,
    params.recipientDeviceId,
    params.messageId
  );
  const plaintext = textEncoder.encode(JSON.stringify(params.envelope));
  const ciphertext = await subtle.encrypt(
    {
      name: 'AES-GCM',
      iv: toArrayBuffer(iv),
      additionalData: toArrayBuffer(aad),
      tagLength: AES_TAG_BITS
    },
    aesKey,
    toArrayBuffer(plaintext)
  );

  return {
    epkSpki: bytesToBase64(new Uint8Array(epkBuf)),
    ivB64: bytesToBase64(iv),
    ciphertextB64: bytesToBase64(new Uint8Array(ciphertext))
  };
}

function isValidEnvelopeKind(raw: unknown): raw is E2eeEnvelopeKind {
  return raw === 'dm' || raw === 'dm-react' || raw === 'dm-avatar';
}

export async function decryptRelayEnvelope(params: {
  senderId: string;
  recipientId: string;
  recipientDeviceId: string;
  messageId: string;
  epkSpki: string;
  ivB64: string;
  ciphertextB64: string;
  privateKey: CryptoKey;
}): Promise<E2eeEnvelope | null> {
  try {
    const subtle = getSubtle();
    const epkPublicKey = await importEcdhPublicKeySpki(params.epkSpki);
    const iv = base64ToBytes(params.ivB64);
    const ciphertext = base64ToBytes(params.ciphertextB64);
    if (iv.byteLength !== AES_IV_LENGTH || ciphertext.byteLength < 16) return null;

    const sharedBits = await subtle.deriveBits(
      { name: 'ECDH', public: epkPublicKey },
      params.privateKey,
      256
    );
    const aesKeyBytes = await deriveE2eeAesKeyBytes(new Uint8Array(sharedBits), iv);
    const aesKey = await subtle.importKey(
      'raw',
      toArrayBuffer(aesKeyBytes),
      { name: 'AES-GCM' },
      false,
      ['decrypt']
    );

    const aad = buildE2eeAad(
      params.senderId,
      params.recipientId,
      params.recipientDeviceId,
      params.messageId
    );
    const plainBuf = await subtle.decrypt(
      {
        name: 'AES-GCM',
        iv: toArrayBuffer(iv),
        additionalData: toArrayBuffer(aad),
        tagLength: AES_TAG_BITS
      },
      aesKey,
      toArrayBuffer(ciphertext)
    );

    const parsed = JSON.parse(textDecoder.decode(new Uint8Array(plainBuf))) as Record<string, unknown>;
    if (!parsed || typeof parsed !== 'object' || !isValidEnvelopeKind(parsed.kind)) {
      return null;
    }
    return {
      kind: parsed.kind,
      payload: parsed.payload
    };
  } catch {
    return null;
  }
}

export function buildMediaAad(mediaId: string): Uint8Array {
  return textEncoder.encode(`${MEDIA_AAD_PREFIX}${mediaId}`);
}

/**
 * Encrypts raw media bytes locally with a fresh random AES-256-GCM key and 12-byte IV.
 * Shared wire contract (screenlink-media-v1 — matches Android JCA byte-for-byte):
 *   - mediaKey: 32 random bytes (base64 -> relayKeyB64)
 *   - mediaIv:  12 random bytes (base64 -> relayIvB64)
 *   - aad:      utf8("screenlink-media-v1:${mediaId}")
 *   - output:   ciphertext || 16-byte GCM tag
 */
export async function encryptMediaBytes(
  mediaId: string,
  rawBytes: Uint8Array
): Promise<{ encryptedBytes: Uint8Array; relayKeyB64: string; relayIvB64: string }> {
  const cleanMediaId = typeof mediaId === 'string' ? mediaId.trim() : '';
  if (!cleanMediaId) {
    throw new Error('ID de mídia obrigatório para criptografia.');
  }
  if (!(rawBytes instanceof Uint8Array) || rawBytes.byteLength === 0) {
    throw new Error('Conteúdo de mídia vazio para criptografia.');
  }

  const subtle = getSubtle();
  const mediaKey = new Uint8Array(AES_KEY_LENGTH);
  const mediaIv = new Uint8Array(AES_IV_LENGTH);
  globalThis.crypto.getRandomValues(mediaKey);
  globalThis.crypto.getRandomValues(mediaIv);

  const aesKey = await subtle.importKey(
    'raw',
    toArrayBuffer(mediaKey),
    { name: 'AES-GCM' },
    false,
    ['encrypt']
  );

  const aad = buildMediaAad(cleanMediaId);
  const encryptedBuf = await subtle.encrypt(
    {
      name: 'AES-GCM',
      iv: toArrayBuffer(mediaIv),
      additionalData: toArrayBuffer(aad),
      tagLength: AES_TAG_BITS
    },
    aesKey,
    toArrayBuffer(rawBytes)
  );

  return {
    encryptedBytes: new Uint8Array(encryptedBuf),
    relayKeyB64: bytesToBase64(mediaKey),
    relayIvB64: bytesToBase64(mediaIv)
  };
}

/**
 * Decrypts AES-256-GCM media bytes encrypted under screenlink-media-v1.
 * Returns null cleanly on invalid inputs, mismatched AAD, or auth tag failure.
 */
export async function decryptMediaBytes(
  mediaId: string,
  encryptedBytes: Uint8Array,
  relayKeyB64: string,
  relayIvB64: string
): Promise<Uint8Array | null> {
  try {
    const cleanMediaId = typeof mediaId === 'string' ? mediaId.trim() : '';
    if (!cleanMediaId) return null;
    if (!(encryptedBytes instanceof Uint8Array) || encryptedBytes.byteLength <= AES_TAG_BYTES) {
      return null;
    }
    if (typeof relayKeyB64 !== 'string' || typeof relayIvB64 !== 'string') return null;

    const mediaKey = base64ToBytes(relayKeyB64);
    const mediaIv = base64ToBytes(relayIvB64);
    if (mediaKey.byteLength !== AES_KEY_LENGTH || mediaIv.byteLength !== AES_IV_LENGTH) {
      return null;
    }

    const subtle = getSubtle();
    const aesKey = await subtle.importKey(
      'raw',
      toArrayBuffer(mediaKey),
      { name: 'AES-GCM' },
      false,
      ['decrypt']
    );

    const aad = buildMediaAad(cleanMediaId);
    const plainBuf = await subtle.decrypt(
      {
        name: 'AES-GCM',
        iv: toArrayBuffer(mediaIv),
        additionalData: toArrayBuffer(aad),
        tagLength: AES_TAG_BITS
      },
      aesKey,
      toArrayBuffer(encryptedBytes)
    );

    return new Uint8Array(plainBuf);
  } catch {
    return null;
  }
}
