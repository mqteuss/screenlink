import type { LocalReplyPreview } from './localMessageStore';

export const MAX_DM_ATTACHMENT_ITEMS = 8;

export async function submitDmPrefix<T>(
  items: readonly T[],
  canContinue: () => boolean,
  persist: (item: T, index: number) => Promise<boolean>,
  onAccepted: (item: T, index: number) => void
): Promise<void> {
  if (items.length > MAX_DM_ATTACHMENT_ITEMS) return;
  for (const [index, item] of items.entries()) {
    if (!canContinue() || !await persist(item, index)) break;
    onAccepted(item, index);
  }
}

export function canReportLatestDmViewport(input: {
  ready: boolean; hasNewer: boolean; obstructed: boolean; focused: boolean;
  visibility: DocumentVisibilityState; pixelsFromBottom: number;
}): boolean {
  return input.ready && !input.hasNewer && !input.obstructed && input.focused
    && input.visibility === 'visible' && Number.isFinite(input.pixelsFromBottom) && input.pixelsFromBottom <= 16;
}

export type DmAttachmentDraft = {
  id: string;
  file: File;
  previewUrl: string;
  kind: 'image' | 'video' | 'audio';
  name: string;
  sizeLabel: string;
};

export type DmComposerEntry = {
  draft: string;
  reply: LocalReplyPreview | null;
  media: DmAttachmentDraft[];
  sending: boolean;
};

const EMPTY: DmComposerEntry = { draft: '', reply: null, media: [], sending: false };

export function createDmComposerStore(disposePreview = (url: string) => URL.revokeObjectURL(url)) {
  const entries = new Map<string, DmComposerEntry>();
  const listeners = new Set<() => void>();
  let nextAttachmentId = 0;

  const get = (scope: string) => entries.get(scope) ?? EMPTY;
  const update = (scope: string, updater: (entry: DmComposerEntry) => DmComposerEntry) => {
    if (!scope) return;
    const before = get(scope);
    const after = updater(before);
    if (before === after) return;
    const remaining = new Set(after.media.map(item => item.id));
    for (const item of before.media) {
      if (!remaining.has(item.id)) disposePreview(item.previewUrl);
    }
    if (!after.draft && !after.reply && !after.media.length && !after.sending) entries.delete(scope);
    else entries.set(scope, after);
    for (const listener of listeners) listener();
  };
  const clear = () => {
    for (const entry of entries.values()) {
      for (const item of entry.media) disposePreview(item.previewUrl);
    }
    entries.clear();
    for (const listener of listeners) listener();
  };
  return {
    get,
    update,
    clear,
    allocateAttachmentId: () => String(++nextAttachmentId),
    subscribe: (listener: () => void) => {
      listeners.add(listener);
      return () => { listeners.delete(listener); };
    }
  };
}

export type DmComposerStore = ReturnType<typeof createDmComposerStore>;

export function acknowledgeDmComposerCommit(
  current: DmComposerEntry,
  snapshot: DmComposerEntry,
  acceptedId: string | null,
  consumesCaption: boolean
): DmComposerEntry {
  return {
    ...current,
    draft: consumesCaption && current.draft === snapshot.draft ? '' : current.draft,
    reply: consumesCaption && current.reply === snapshot.reply ? null : current.reply,
    media: acceptedId === null ? current.media : current.media.filter(item => item.id !== acceptedId)
  };
}
