export type DmLoadStatus = 'idle' | 'loading' | 'ready' | 'error';

export type DmDraftReplyPreview = {
  id: string;
  senderName: string;
  text: string;
};

export type DmDraftEntry = {
  draft: string;
  replyTarget: DmDraftReplyPreview | null;
};

export type DmDraftRegistry = {
  get: (scopeKey: string) => DmDraftEntry;
  set: (scopeKey: string, entry: DmDraftEntry) => void;
  restoreFailedDraft: (scopeKey: string, failedText: string) => { restored: boolean; entry: DmDraftEntry };
  clearAccount: (accountId: string | null | undefined) => void;
  clearAll: () => void;
};

export type AsyncRequestGuard = {
  begin: (scopeKey: string) => { token: number; scopeKey: string };
  isCurrent: (token: number, currentScopeKey: string | null | undefined) => boolean;
  invalidate: () => void;
};

export type ScreenDeliveryStatus = 'idle' | 'local-only' | 'delivering' | 'partial';

export type ScreenDeliveryInput = {
  capturing: boolean;
  hasSourceAudio: boolean;
  connectedPeerIds: string[];
  failedVideoPeerIds: string[];
  failedAudioPeerIds: string[];
};

export type ScreenDeliveryState = {
  status: ScreenDeliveryStatus;
  sourceAudioActive: boolean;
  failedVideoCount: number;
  failedAudioCount: number;
  summaryLabel: string;
};

export function normalizeDmAccountId(accountId: string | null | undefined): string {
  return (accountId || 'guest').trim() || 'guest';
}

export function makeDmScopeKey(
  accountId: string | null | undefined,
  conversationId: string | null | undefined
): string {
  return `${normalizeDmAccountId(accountId)}::${(conversationId || '').trim()}`;
}

export function createDraftRegistry(): DmDraftRegistry {
  const entries = new Map<string, DmDraftEntry>();

  const cloneEntry = (entry?: DmDraftEntry): DmDraftEntry => ({
    draft: entry?.draft ?? '',
    replyTarget: entry?.replyTarget ? { ...entry.replyTarget } : null
  });

  const get = (scopeKey: string): DmDraftEntry => {
    if (!scopeKey) return { draft: '', replyTarget: null };
    return cloneEntry(entries.get(scopeKey));
  };

  const set = (scopeKey: string, entry: DmDraftEntry): void => {
    if (!scopeKey) return;
    const draft = entry.draft ?? '';
    const replyTarget = entry.replyTarget ? { ...entry.replyTarget } : null;
    if (!draft && !replyTarget) {
      entries.delete(scopeKey);
      return;
    }
    entries.set(scopeKey, { draft, replyTarget });
  };

  const restoreFailedDraft = (
    scopeKey: string,
    failedText: string
  ): { restored: boolean; entry: DmDraftEntry } => {
    const current = get(scopeKey);
    if (!scopeKey || !failedText || current.draft.length > 0) {
      return { restored: false, entry: current };
    }
    const next: DmDraftEntry = { draft: failedText, replyTarget: current.replyTarget };
    set(scopeKey, next);
    return { restored: true, entry: cloneEntry(next) };
  };

  const clearAccount = (accountId: string | null | undefined): void => {
    const prefix = `${normalizeDmAccountId(accountId)}::`;
    for (const key of entries.keys()) {
      if (key.startsWith(prefix)) {
        entries.delete(key);
      }
    }
  };

  const clearAll = (): void => {
    entries.clear();
  };

  return {
    get,
    set,
    restoreFailedDraft,
    clearAccount,
    clearAll
  };
}

export function createAsyncRequestGuard(): AsyncRequestGuard {
  let latestToken = 0;
  let activeScopeKey: string | null = null;

  const begin = (scopeKey: string): { token: number; scopeKey: string } => {
    latestToken += 1;
    activeScopeKey = scopeKey;
    return { token: latestToken, scopeKey };
  };

  const isCurrent = (token: number, currentScopeKey: string | null | undefined): boolean => {
    if (token !== latestToken) return false;
    if (activeScopeKey === null || !currentScopeKey) return false;
    return activeScopeKey === currentScopeKey;
  };

  const invalidate = (): void => {
    latestToken += 1;
    activeScopeKey = null;
  };

  return {
    begin,
    isCurrent,
    invalidate
  };
}

export function evaluateScreenDeliveryState(input: ScreenDeliveryInput): ScreenDeliveryState {
  if (!input.capturing) {
    return {
      status: 'idle',
      sourceAudioActive: false,
      failedVideoCount: 0,
      failedAudioCount: 0,
      summaryLabel: ''
    };
  }

  const connected = new Set(input.connectedPeerIds.filter(Boolean));
  const sourceAudioActive = Boolean(input.hasSourceAudio);

  if (connected.size === 0) {
    return {
      status: 'local-only',
      sourceAudioActive,
      failedVideoCount: 0,
      failedAudioCount: 0,
      summaryLabel: sourceAudioActive
        ? 'Captura local ativa · aguardando participantes'
        : 'Captura local ativa · sem áudio da fonte'
    };
  }

  const failedVideo = new Set(input.failedVideoPeerIds.filter(id => connected.has(id)));
  const failedAudio = new Set(input.failedAudioPeerIds.filter(id => connected.has(id)));

  if (failedVideo.size > 0) {
    return {
      status: 'partial',
      sourceAudioActive,
      failedVideoCount: failedVideo.size,
      failedAudioCount: failedAudio.size,
      summaryLabel: 'Envio parcial · reconectando'
    };
  }

  return {
    status: 'delivering',
    sourceAudioActive,
    failedVideoCount: 0,
    failedAudioCount: failedAudio.size,
    summaryLabel: (!sourceAudioActive || failedAudio.size > 0)
      ? 'Transmitindo tela · sem áudio da fonte'
      : 'Transmitindo tela e áudio'
  };
}
