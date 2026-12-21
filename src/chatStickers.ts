export const stickerName = 'screenlink-sticker.webp';
export const stickerSize = 384;

export function roomStickerIndex(text: string) {
  const match = /^🐾 \[Gato (\d{1,2}) · [^\]]+\]$/u.exec(text);
  const index = match ? Number(match[1]) - 1 : -1;
  return index >= 0 && index < 12 ? index : -1;
}

export async function drawSticker(file: Blob, shape: 'Inteira' | 'Quadrada' | 'Redonda', size = stickerSize) {
  const bitmap = await createImageBitmap(file);
  try {
    const canvas = document.createElement('canvas');
    canvas.width = canvas.height = size;
    const ctx = canvas.getContext('2d')!;
    if (shape === 'Redonda') {
      ctx.beginPath();
      ctx.arc(size / 2, size / 2, size / 2, 0, 2 * Math.PI);
      ctx.clip();
    }
    const scale = size / (shape === 'Inteira' ? Math.max : Math.min)(bitmap.width, bitmap.height);
    const w = bitmap.width * scale, h = bitmap.height * scale;
    ctx.imageSmoothingQuality = 'high';
    ctx.drawImage(bitmap, (size - w) / 2, (size - h) / 2, w, h);
    return canvas;
  } finally {
    bitmap.close();
  }
}

export async function prepareSticker(file: File) {
  const thumb = await drawSticker(file, 'Inteira', 96);
  return {
    name: stickerName, mime: 'image/webp', width: stickerSize, height: stickerSize,
    bytes: new Uint8Array(await file.arrayBuffer()), thumbBase64: thumb.toDataURL('image/webp', 0.85)
  };
}

export type SavedSticker = { id: string; owner: string; blob: Blob };

export function stickerLibrary(owner: string, change?: SavedSticker | string): Promise<SavedSticker[]> {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open('screenlink-stickers', 1);
    request.onupgradeneeded = () => {
      request.result.createObjectStore('stickers', { keyPath: ['owner', 'id'] }).createIndex('owner', 'owner');
    };
    request.onerror = () => reject(request.error);
    request.onsuccess = () => {
      const db = request.result;
      const tx = db.transaction('stickers', change ? 'readwrite' : 'readonly');
      const store = tx.objectStore('stickers');
      if (typeof change === 'string') store.delete([owner, change]);
      else if (change) store.put(change);
      const items = store.index('owner').getAll(owner);
      tx.oncomplete = () => resolve(items.result.reverse());
      tx.onabort = () => reject(tx.error);
      db.close();
    };
  });
}
