export const MEDIA_CHUNK_BYTES = 48 * 1024;
export const MAX_VIDEO_BYTES = 12 * 1024 * 1024;
export const MAX_AUDIO_BYTES = 6 * 1024 * 1024;
export const MAX_AUDIO_DURATION_MS = 300_000;
export const MEDIA_CHUNK_PACING_MS = 35;

export const MAX_VIDEO_SIZE_ERROR = 'Vídeo muito grande (máx. 12 MB)';
export const MAX_AUDIO_SIZE_ERROR = 'Áudio muito grande (máx. 6 MB)';

const PHOTO_MAX_EDGE = 1600;
const PHOTO_QUALITY = 0.82;
const PHOTO_THUMB_MAX_EDGE = 120;
const PHOTO_THUMB_QUALITY = 0.45;
const VIDEO_THUMB_MAX_EDGE = 160;
const VIDEO_THUMB_QUALITY = 0.5;
const VIDEO_METADATA_TIMEOUT_MS = 4000;
const AUDIO_METADATA_TIMEOUT_MS = 3500;
const BASE64_CHUNK_SIZE = 0x8000;

export type PreparedPhotoMedia = {
  bytes: Uint8Array;
  mime: 'image/jpeg';
  width: number;
  height: number;
  thumbBase64: string;
  name: string;
  size: number;
};

export type PreparedVideoMedia = {
  bytes: Uint8Array;
  mime: string;
  width?: number;
  height?: number;
  durationMs?: number;
  thumbBase64?: string;
  name: string;
  size: number;
};

export type PreparedAudioMedia = {
  bytes: Uint8Array;
  kind: 'audio';
  mime: string;
  name: string;
  size: number;
  durationMs: number;
};

export function bytesToBase64(bytes: Uint8Array): string {
  if (bytes.byteLength === 0) return '';
  const parts: string[] = [];
  for (let offset = 0; offset < bytes.byteLength; offset += BASE64_CHUNK_SIZE) {
    const slice = bytes.subarray(offset, Math.min(offset + BASE64_CHUNK_SIZE, bytes.byteLength));
    let binary = '';
    for (let i = 0; i < slice.length; i += 1) {
      binary += String.fromCharCode(slice[i]!);
    }
    parts.push(binary);
  }
  return btoa(parts.join(''));
}

export function base64ToBytes(b64: string): Uint8Array {
  const clean = b64.replace(/\s+/g, '');
  if (!clean) return new Uint8Array(0);
  const binary = atob(clean);
  const len = binary.length;
  const out = new Uint8Array(len);
  for (let i = 0; i < len; i += 1) {
    out[i] = binary.charCodeAt(i);
  }
  return out;
}

export function sliceMediaIntoChunks(bytes: Uint8Array): string[] {
  if (bytes.byteLength === 0) return [];
  const chunks: string[] = [];
  for (let offset = 0; offset < bytes.byteLength; offset += MEDIA_CHUNK_BYTES) {
    const end = Math.min(offset + MEDIA_CHUNK_BYTES, bytes.byteLength);
    chunks.push(bytesToBase64(bytes.subarray(offset, end)));
  }
  return chunks;
}

export function assembleMediaChunks(chunks: string[]): Uint8Array {
  if (chunks.length === 0) return new Uint8Array(0);
  const decoded = chunks.map(chunk => base64ToBytes(chunk));
  let totalLength = 0;
  for (const part of decoded) {
    totalLength += part.byteLength;
  }
  const merged = new Uint8Array(totalLength);
  let offset = 0;
  for (const part of decoded) {
    merged.set(part, offset);
    offset += part.byteLength;
  }
  return merged;
}

export function formatMediaDuration(ms?: number): string {
  if (!ms || !Number.isFinite(ms) || ms <= 0) return '0:00';
  const totalSeconds = Math.max(0, Math.round(ms / 1000));
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  const sec = String(seconds).padStart(2, '0');
  if (hours > 0) {
    return `${hours}:${String(minutes).padStart(2, '0')}:${sec}`;
  }
  return `${minutes}:${sec}`;
}

export function formatMediaSize(bytes?: number): string {
  if (!bytes || !Number.isFinite(bytes) || bytes <= 0) return '';
  if (bytes < 1024) return `${Math.round(bytes)} B`;
  const kb = bytes / 1024;
  if (kb < 1024) return `${Math.round(kb)} KB`;
  return `${(kb / 1024).toFixed(1).replace('.', ',')} MB`;
}

function fitDimensions(width: number, height: number, maxEdge: number): { width: number; height: number } {
  if (width <= 0 || height <= 0) return { width: maxEdge, height: maxEdge };
  const longest = Math.max(width, height);
  if (longest <= maxEdge) return { width: Math.round(width), height: Math.round(height) };
  const scale = maxEdge / longest;
  return {
    width: Math.max(1, Math.round(width * scale)),
    height: Math.max(1, Math.round(height * scale))
  };
}

function loadImageElement(src: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.decoding = 'async';
    img.onload = () => resolve(img);
    img.onerror = () => reject(new Error('Não foi possível abrir a imagem.'));
    img.src = src;
  });
}

function canvasToJpegBytes(canvas: HTMLCanvasElement, quality: number): Promise<Uint8Array> {
  return new Promise((resolve, reject) => {
    canvas.toBlob(
      blob => {
        if (!blob) {
          try {
            const dataUrl = canvas.toDataURL('image/jpeg', quality);
            const comma = dataUrl.indexOf(',');
            resolve(base64ToBytes(comma >= 0 ? dataUrl.slice(comma + 1) : dataUrl));
          } catch (err) {
            reject(err instanceof Error ? err : new Error('Falha ao comprimir imagem.'));
          }
          return;
        }
        blob
          .arrayBuffer()
          .then(buffer => resolve(new Uint8Array(buffer)))
          .catch(reject);
      },
      'image/jpeg',
      quality
    );
  });
}

function ensureJpegFileName(rawName: string | undefined, fallback: string): string {
  const cleaned = (rawName || fallback).replace(/[\u0000-\u001f\u007f\\/]/g, '_').trim();
  const withoutExt = cleaned.replace(/\.[a-z0-9]{1,8}$/i, '');
  const base = (withoutExt || 'foto').slice(0, 140);
  return `${base}.jpg`;
}

export async function preparePhotoForSend(file: File | Blob, fileName?: string): Promise<PreparedPhotoMedia> {
  const objectUrl = URL.createObjectURL(file);
  try {
    const img = await loadImageElement(objectUrl);
    const naturalWidth = img.naturalWidth || img.width;
    const naturalHeight = img.naturalHeight || img.height;

    const mainDims = fitDimensions(naturalWidth, naturalHeight, PHOTO_MAX_EDGE);
    const mainCanvas = document.createElement('canvas');
    mainCanvas.width = mainDims.width;
    mainCanvas.height = mainDims.height;
    const mainCtx = mainCanvas.getContext('2d');
    if (!mainCtx) throw new Error('Canvas indisponível para processar imagem.');
    mainCtx.fillStyle = '#000';
    mainCtx.fillRect(0, 0, mainDims.width, mainDims.height);
    mainCtx.drawImage(img, 0, 0, mainDims.width, mainDims.height);
    const bytes = await canvasToJpegBytes(mainCanvas, PHOTO_QUALITY);

    const thumbDims = fitDimensions(naturalWidth, naturalHeight, PHOTO_THUMB_MAX_EDGE);
    const thumbCanvas = document.createElement('canvas');
    thumbCanvas.width = thumbDims.width;
    thumbCanvas.height = thumbDims.height;
    const thumbCtx = thumbCanvas.getContext('2d');
    let thumbBase64 = '';
    if (thumbCtx) {
      thumbCtx.fillStyle = '#000';
      thumbCtx.fillRect(0, 0, thumbDims.width, thumbDims.height);
      thumbCtx.drawImage(img, 0, 0, thumbDims.width, thumbDims.height);
      thumbBase64 = thumbCanvas.toDataURL('image/jpeg', PHOTO_THUMB_QUALITY);
    }

    const rawName = fileName ?? (file instanceof File ? file.name : undefined);
    const name = ensureJpegFileName(rawName, `foto-${Date.now()}.jpg`);

    return {
      bytes,
      mime: 'image/jpeg',
      width: mainDims.width,
      height: mainDims.height,
      thumbBase64,
      name,
      size: bytes.byteLength
    };
  } finally {
    URL.revokeObjectURL(objectUrl);
  }
}

function extractVideoMetaAndThumb(file: File): Promise<{
  width?: number;
  height?: number;
  durationMs?: number;
  thumbBase64?: string;
}> {
  return new Promise(resolve => {
    const url = URL.createObjectURL(file);
    const video = document.createElement('video');
    let settled = false;

    const finish = (result: { width?: number; height?: number; durationMs?: number; thumbBase64?: string }) => {
      if (settled) return;
      settled = true;
      window.clearTimeout(timer);
      video.pause();
      video.removeAttribute('src');
      video.load();
      URL.revokeObjectURL(url);
      resolve(result);
    };

    const captureFrame = () => {
      const width = video.videoWidth > 0 ? Math.round(video.videoWidth) : undefined;
      const height = video.videoHeight > 0 ? Math.round(video.videoHeight) : undefined;
      const durationMs =
        Number.isFinite(video.duration) && video.duration > 0 ? Math.round(video.duration * 1000) : undefined;
      let thumbBase64: string | undefined;

      if (width && height) {
        try {
          const thumbDims = fitDimensions(width, height, VIDEO_THUMB_MAX_EDGE);
          const canvas = document.createElement('canvas');
          canvas.width = thumbDims.width;
          canvas.height = thumbDims.height;
          const ctx = canvas.getContext('2d');
          if (ctx) {
            ctx.drawImage(video, 0, 0, thumbDims.width, thumbDims.height);
            const dataUrl = canvas.toDataURL('image/jpeg', VIDEO_THUMB_QUALITY);
            if (dataUrl.startsWith('data:image/jpeg;base64,')) {
              thumbBase64 = dataUrl;
            }
          }
        } catch {
          // Ignora falha de captura de frame e mantém metadados disponíveis.
        }
      }
      finish({ width, height, durationMs, thumbBase64 });
    };

    const timer = window.setTimeout(() => {
      captureFrame();
    }, VIDEO_METADATA_TIMEOUT_MS);

    video.muted = true;
    video.playsInline = true;
    video.preload = 'metadata';

    video.addEventListener(
      'loadeddata',
      () => {
        if (video.readyState >= 2) {
          const seekTarget = Number.isFinite(video.duration) && video.duration > 0.2 ? 0.1 : 0;
          if (seekTarget > 0) {
            try {
              video.currentTime = seekTarget;
              return;
            } catch {
              // Fallback direto para o frame atual.
            }
          }
          captureFrame();
        }
      },
      { once: true }
    );

    video.addEventListener('seeked', () => captureFrame(), { once: true });
    video.addEventListener('error', () => finish({}), { once: true });

    video.src = url;
    video.load();
  });
}

export async function prepareVideoForSend(file: File): Promise<PreparedVideoMedia> {
  if (file.size > MAX_VIDEO_BYTES) {
    throw new Error(MAX_VIDEO_SIZE_ERROR);
  }
  const buffer = await file.arrayBuffer();
  const bytes = new Uint8Array(buffer);
  if (bytes.byteLength > MAX_VIDEO_BYTES) {
    throw new Error(MAX_VIDEO_SIZE_ERROR);
  }
  if (bytes.byteLength === 0) {
    throw new Error('Vídeo vazio.');
  }

  const meta = await extractVideoMetaAndThumb(file);
  const rawMime = (file.type || 'video/mp4').split(';')[0]!.trim().toLowerCase();
  const mime = rawMime.startsWith('video/') ? rawMime : 'video/mp4';
  const name = (file.name || `video-${Date.now()}.mp4`).replace(/[\u0000-\u001f\u007f\\/]/g, '_').trim().slice(0, 160);

  return {
    bytes,
    mime,
    width: meta.width,
    height: meta.height,
    durationMs: meta.durationMs,
    thumbBase64: meta.thumbBase64,
    name: name || `video-${Date.now()}.mp4`,
    size: bytes.byteLength
  };
}

const AUDIO_MIME_EXT: Record<string, string> = {
  'audio/mp4': 'm4a',
  'audio/webm': 'webm',
  'audio/ogg': 'ogg',
  'audio/mpeg': 'mp3',
  'audio/wav': 'wav'
};

export function normalizeAudioMime(rawMime?: string): string {
  const base = (rawMime || '').split(';')[0]!.trim().toLowerCase();
  if (base === 'audio/mp4' || base === 'audio/m4a' || base === 'audio/x-m4a' || base === 'audio/aac') {
    return 'audio/mp4';
  }
  if (base === 'audio/webm' || base.includes('webm')) return 'audio/webm';
  if (base === 'audio/ogg' || base === 'audio/opus') return 'audio/ogg';
  if (base === 'audio/mpeg' || base === 'audio/mp3') return 'audio/mpeg';
  if (base === 'audio/wav' || base === 'audio/x-wav') return 'audio/wav';
  return 'audio/webm';
}

export function pickSupportedAudioRecorderMime(): { recorderMime: string; normalizedMime: string } {
  if (typeof MediaRecorder !== 'undefined' && typeof MediaRecorder.isTypeSupported === 'function') {
    if (MediaRecorder.isTypeSupported('audio/mp4')) {
      return { recorderMime: 'audio/mp4', normalizedMime: 'audio/mp4' };
    }
    if (MediaRecorder.isTypeSupported('audio/webm;codecs=opus')) {
      return { recorderMime: 'audio/webm;codecs=opus', normalizedMime: 'audio/webm' };
    }
    if (MediaRecorder.isTypeSupported('audio/webm')) {
      return { recorderMime: 'audio/webm', normalizedMime: 'audio/webm' };
    }
    if (MediaRecorder.isTypeSupported('audio/ogg;codecs=opus')) {
      return { recorderMime: 'audio/ogg;codecs=opus', normalizedMime: 'audio/ogg' };
    }
  }
  return { recorderMime: '', normalizedMime: 'audio/webm' };
}

function ensureAudioFileName(rawName: string | undefined, mime: string): string {
  const ext = AUDIO_MIME_EXT[mime] || 'm4a';
  const fallback = `audio-${Date.now()}.${ext}`;
  const cleaned = (rawName || fallback).replace(/[\u0000-\u001f\u007f\\/]/g, '_').trim();
  if (!cleaned) return fallback;
  const withoutExt = cleaned.replace(/\.[a-z0-9]{1,8}$/i, '').slice(0, 140);
  return `${withoutExt || `audio-${Date.now()}`}.${ext}`;
}

function extractAudioDurationMs(file: File | Blob): Promise<number> {
  return new Promise(resolve => {
    const url = URL.createObjectURL(file);
    const audio = document.createElement('audio');
    let settled = false;

    const finish = (durationMs: number) => {
      if (settled) return;
      settled = true;
      window.clearTimeout(timer);
      audio.pause();
      audio.removeAttribute('src');
      audio.load();
      URL.revokeObjectURL(url);
      resolve(durationMs);
    };

    const timer = window.setTimeout(() => finish(0), AUDIO_METADATA_TIMEOUT_MS);

    audio.preload = 'metadata';
    audio.addEventListener(
      'loadedmetadata',
      () => {
        if (Number.isFinite(audio.duration) && audio.duration > 0) {
          finish(Math.min(MAX_AUDIO_DURATION_MS, Math.round(audio.duration * 1000)));
        } else {
          finish(0);
        }
      },
      { once: true }
    );
    audio.addEventListener('error', () => finish(0), { once: true });
    audio.src = url;
    audio.load();
  });
}

export async function prepareAudioForSend(
  blob: Blob,
  durationMs: number,
  fileName?: string
): Promise<PreparedAudioMedia> {
  if (blob.size > MAX_AUDIO_BYTES) {
    throw new Error(MAX_AUDIO_SIZE_ERROR);
  }
  const buffer = await blob.arrayBuffer();
  const bytes = new Uint8Array(buffer);
  if (bytes.byteLength > MAX_AUDIO_BYTES) {
    throw new Error(MAX_AUDIO_SIZE_ERROR);
  }
  if (bytes.byteLength === 0) {
    throw new Error('Áudio vazio.');
  }

  const mime = normalizeAudioMime(blob.type);
  const safeDurationMs = Number.isFinite(durationMs) && durationMs > 0
    ? Math.min(MAX_AUDIO_DURATION_MS, Math.round(durationMs))
    : 0;
  const name = ensureAudioFileName(fileName, mime);

  return {
    bytes,
    kind: 'audio',
    mime,
    name,
    size: bytes.byteLength,
    durationMs: safeDurationMs
  };
}

export async function prepareAudioFileForSend(file: File): Promise<PreparedAudioMedia> {
  if (file.size > MAX_AUDIO_BYTES) {
    throw new Error(MAX_AUDIO_SIZE_ERROR);
  }
  const durationMs = await extractAudioDurationMs(file);
  return prepareAudioForSend(file, durationMs, file.name);
}
