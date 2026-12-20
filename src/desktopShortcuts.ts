export type ShortcutEventLike = {
  key: string;
  ctrlKey?: boolean;
  metaKey?: boolean;
  altKey?: boolean;
  shiftKey?: boolean;
  isComposing?: boolean;
  repeat?: boolean;
};

export type ShortcutTargetLike = {
  tagName?: string;
  isContentEditable?: boolean;
  getAttribute?: (name: string) => string | null;
} | null | undefined;

export type DesktopShortcutAction =
  | 'prev-conversation'
  | 'next-conversation'
  | 'focus-composer'
  | 'focus-sidebar-search'
  | 'open-dm-search'
  | 'toggle-help';

export type DesktopShortcutItem = {
  id: DesktopShortcutAction;
  keys: string[];
  label: string;
  description: string;
};

export const DESKTOP_SHORTCUTS: readonly DesktopShortcutItem[] = [
  {
    id: 'focus-sidebar-search',
    keys: ['Ctrl', 'K'],
    label: 'Buscar conversas',
    description: 'Foca a busca de conversas e amigos na barra lateral'
  },
  {
    id: 'open-dm-search',
    keys: ['Ctrl', 'F'],
    label: 'Buscar na conversa',
    description: 'Abre e foca a busca em todo o histórico local da conversa ativa'
  },
  {
    id: 'prev-conversation',
    keys: ['Alt', '↑'],
    label: 'Conversa anterior',
    description: 'Alterna para a conversa acima na lista lateral'
  },
  {
    id: 'next-conversation',
    keys: ['Alt', '↓'],
    label: 'Próxima conversa',
    description: 'Alterna para a conversa abaixo na lista lateral'
  },
  {
    id: 'focus-composer',
    keys: ['Alt', 'C'],
    label: 'Focar mensagem',
    description: 'Move o cursor diretamente para o campo de envio da conversa'
  },
  {
    id: 'toggle-help',
    keys: ['Ctrl', '/'],
    label: 'Atalhos de teclado',
    description: 'Abre ou fecha este guia (ou pressione ? fora de campos de texto)'
  }
];

const EDITABLE_TAGS = new Set(['INPUT', 'TEXTAREA', 'SELECT']);
const NATIVE_TEXT_EDIT_KEYS = new Set(['a', 'c', 'v', 'x', 'z', 'y']);

export function isEditableTarget(target: ShortcutTargetLike): boolean {
  if (!target || typeof target !== 'object') return false;
  const tag = typeof target.tagName === 'string' ? target.tagName.toUpperCase() : '';
  if (EDITABLE_TAGS.has(tag)) return true;
  if (target.isContentEditable) return true;
  const attr = typeof target.getAttribute === 'function' ? target.getAttribute('contenteditable') : null;
  return attr === 'true' || attr === '';
}

export function shouldIgnoreGlobalShortcut(
  target: ShortcutTargetLike,
  event: ShortcutEventLike,
  options: { modalOpen?: boolean } = {}
): boolean {
  if (!event || event.isComposing) return true;

  const key = event.key || '';
  const lower = key.toLowerCase();
  const hasCtrlOrMeta = Boolean(event.ctrlKey || event.metaKey);
  const hasAlt = Boolean(event.altKey);
  const editable = isEditableTarget(target);

  // Never intercept native text-editing shortcuts.
  if (hasCtrlOrMeta && !hasAlt && NATIVE_TEXT_EDIT_KEYS.has(lower)) {
    return true;
  }

  // Never intercept cursor arrows inside inputs without Alt.
  if (editable && !hasAlt && !hasCtrlOrMeta && (key === 'ArrowLeft' || key === 'ArrowRight' || key === 'ArrowUp' || key === 'ArrowDown')) {
    return true;
  }

  // Bare keys (e.g. '?', '/') must never fire while typing or when a modal is open.
  if (!hasCtrlOrMeta && !hasAlt) {
    if (editable || options.modalOpen) return true;
  }

  return false;
}

export function resolveDesktopShortcutAction(
  target: ShortcutTargetLike,
  event: ShortcutEventLike,
  context: {
    phone?: boolean;
    modalOpen?: boolean;
    shortcutsOpen?: boolean;
    inDmView?: boolean;
  } = {}
): DesktopShortcutAction | null {
  if (context.phone) return null;
  if (shouldIgnoreGlobalShortcut(target, event, { modalOpen: context.modalOpen })) {
    return null;
  }

  const key = event.key || '';
  const lower = key.toLowerCase();
  const hasCtrlOrMeta = Boolean(event.ctrlKey || event.metaKey);
  const hasAlt = Boolean(event.altKey);
  const anyOtherModalOpen = Boolean(context.modalOpen && !context.shortcutsOpen);

  // Toggle help dialog: Ctrl+/ (or Cmd+/) or bare '?' outside inputs when no other modal is open.
  if (hasCtrlOrMeta && !hasAlt && key === '/') {
    if (anyOtherModalOpen) return null;
    return 'toggle-help';
  }
  if (!hasCtrlOrMeta && !hasAlt && key === '?') {
    if (anyOtherModalOpen) return null;
    return 'toggle-help';
  }

  // All remaining shortcuts are blocked while any modal is open.
  if (context.modalOpen || context.shortcutsOpen) return null;

  if (hasCtrlOrMeta && !hasAlt && !event.shiftKey && lower === 'k') {
    return 'focus-sidebar-search';
  }

  if (hasCtrlOrMeta && !hasAlt && !event.shiftKey && lower === 'f' && context.inDmView) {
    return 'open-dm-search';
  }

  if (hasAlt && !hasCtrlOrMeta && !event.shiftKey && key === 'ArrowUp') {
    return 'prev-conversation';
  }

  if (hasAlt && !hasCtrlOrMeta && !event.shiftKey && key === 'ArrowDown') {
    return 'next-conversation';
  }

  if (hasAlt && !hasCtrlOrMeta && !event.shiftKey && lower === 'c' && context.inDmView) {
    return 'focus-composer';
  }

  return null;
}
