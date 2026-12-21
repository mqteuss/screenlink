import { memo, useEffect, useMemo, useRef, useState, type HTMLAttributes, type RefObject } from 'react';
import { drawSticker, stickerLibrary, stickerName, type SavedSticker } from '../chatStickers';
import './EmojiPicker.css';

const groups = ['Carinhas e emoções', 'Pessoas e corpo', 'Componentes', 'Animais e natureza',
  'Comida e bebida', 'Viagens e lugares', 'Atividades', 'Objetos', 'Símbolos', 'Bandeiras', 'Recentes'];
const icons = ['😀','👋','🏻','🐻','🍎','🚗','⚽','💡','❤️','🏁','🕓'];
const shapes = ['Inteira', 'Quadrada', 'Redonda'] as const;
const normalize = (s: string) => s.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().trim();
type Entry = { group: number; glyph: string; title: string; search: string };
let catalog: Promise<Entry[]> | undefined;
function loadCatalog() {
  return catalog ??= fetch('/chat/emoji.tsv').then(async response => {
    if (!response.ok) throw Error();
    return (await response.text()).trimEnd().split(/\r?\n/).map(line => {
      const [group, glyph, title, words] = line.split('\t');
      return { group: Number(group), glyph, title, search: normalize([glyph,title,words].join(' ')) };
    });
  }).catch(error => { catalog = undefined; throw error; });
}

export interface EmojiPickerProps {
  panelRef: RefObject<HTMLElement | null>;
  phone: boolean;
  sheetProps: HTMLAttributes<HTMLElement>;
  onSelect: (emoji: string) => void;
  owner?: string;
  onSticker?: (file: File) => Promise<boolean>;
  onRoomSticker?: (text: string) => boolean;
}

function useBlobUrl(blob?: Blob) {
  const [url, setUrl] = useState('');
  useEffect(() => {
    if (!blob) return;
    const next = URL.createObjectURL(blob);
    setUrl(next);
    return () => URL.revokeObjectURL(next);
  }, [blob]);
  return url;
}

function PersonalSticker({ item, send, remove }: {item: SavedSticker; send: () => void; remove: () => void}) {
  const url = useBlobUrl(item.blob);
  return <div className="sl-personal">
    <button type="button" onClick={send}><img src={url || undefined} alt="Enviar minha figurinha" /></button>
    <button type="button" aria-label="Excluir figurinha" onClick={remove}>×</button>
  </div>;
}

function Stickers({ owner, onSticker, onRoomSticker }: Pick<EmojiPickerProps, 'owner'|'onSticker'|'onRoomSticker'>) {
  const [pack, setPack] = useState<string[]>([]);
  const [mine, setMine] = useState<SavedSticker[]>([]);
  const [photo, setPhoto] = useState<File>();
  const [shape, setShape] = useState<typeof shapes[number]>('Inteira');
  const [preview, setPreview] = useState<Blob>();
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const url = useBlobUrl(preview);
  const input = useRef<HTMLInputElement>(null);
  useEffect(() => {
    let active = true;
    fetch('/chat/stickers.txt').then(r => r.ok ? r.text() : Promise.reject())
      .then(t => { if (active) setPack(t.trim().split(/\r?\n/)); })
      .catch(() => setError('Pacote indisponível.'));
    if (owner) void stickerLibrary(owner).then(items => { if (active) setMine(items); })
      .catch(() => setError('Não foi possível carregar suas figurinhas.'));
    return () => { active = false; };
  }, [owner]);

  useEffect(() => {
    if (!photo) return;
    let active = true;
    drawSticker(photo, shape).then(canvas => canvas.toBlob(blob => {
      if (!active) return;
      if (blob?.type === 'image/webp') setPreview(blob);
      else setError('Não foi possível criar a figurinha.');
    }, 'image/webp', .95)).catch(() => { if (active) setError('Escolha uma imagem válida.'); });
    return () => { active = false; };
  }, [photo, shape]);

  async function act(task: () => Promise<void>) {
    if (busy) return;
    setError('');
    setBusy(true);
    try { await task(); }
    catch { setError('Não foi possível concluir. Tente novamente.'); }
    finally { setBusy(false); }
  }
  async function send(blob: Blob) {
    if (!await onSticker?.(new File([blob], stickerName, { type: 'image/webp' }))) setError('Falha ao enviar a figurinha.');
  }
  return <div className="sl-stickers">
    {error && <div role="alert">{error}</div>}
    {photo ? <div className="sl-sticker-preview">
      {preview && url ? <img src={url} alt="Prévia sem bordas" /> : <span>Prévia</span>}
      <div>{shapes.map(s => <button type="button" key={s} aria-pressed={s === shape}
        onClick={() => { if (s !== shape) { setPreview(undefined); setShape(s); } }}>{s}</button>)}</div>
      <div><button type="button" onClick={() => setPhoto(undefined)}>Cancelar</button>
      <button type="button" disabled={!preview || busy} onClick={() => void act(async () => {
        if (!owner || !preview) return;
        setMine(await stickerLibrary(owner, { owner, id: Date.now().toString(), blob: preview }));
        setPhoto(undefined);
      })}>Salvar figurinha</button></div>
    </div> : <>
      {owner && onSticker && <>
        <input ref={input} type="file" hidden accept="image/png,image/webp,image/jpeg" onChange={e => {
          setPreview(undefined); setShape('Inteira'); setError(''); setPhoto(e.target.files?.[0]);
        }} />
        <button type="button" className="sl-create-sticker" onClick={() => input.current?.click()}>＋ Criar figurinha</button>
        {mine.length > 0 && <div className="sl-sticker-grid">{mine.map(item =>
          <PersonalSticker key={item.id} item={item} send={() => void act(() => send(item.blob))}
            remove={() => void act(async () => { setMine(await stickerLibrary(owner, item.id)); })} />)}</div>}
      </>}
      <strong>Gatinhos</strong>
      <div className="sl-sticker-grid">{pack.map((title, i) => {
        const src = '/chat/cat-' + i + '.webp';
        return <button type="button" key={title} title={title} disabled={busy} onClick={() => void act(async () => {
          if (onRoomSticker) { if (!onRoomSticker('🐾 [Gato ' + (i + 1) + ' · ' + title + ']')) setError('Falha ao enviar.'); return; }
          const r = await fetch(src);
          if (!r.ok) throw Error();
          await send(await r.blob());
        })}><img src={src} alt={title} /></button>;
      })}</div>
    </>}
  </div>;
}

const EmojiPicker = memo(function EmojiPicker({ panelRef, phone, sheetProps, onSelect, ...props }: EmojiPickerProps) {
  const [stickers, setStickers] = useState(false);
  const [rows, setRows] = useState<Entry[]>([]);
  const [failed, setFailed] = useState(false);
  const [query, setQuery] = useState('');
  const [group, setGroup] = useState(0);
  const [limit, setLimit] = useState(120);
  const key = 'screenlink-recent-emoji-' + (props.owner || 'room');
  const [recent, setRecent] = useState<string[]>(() => {
    try { const items = JSON.parse(localStorage.getItem(key) || '[]'); return Array.isArray(items) ? items : []; }
    catch { return []; }
  });
  useEffect(() => { void loadCatalog().then(setRows).catch(() => setFailed(true)); }, []);
  const term = normalize(query);
  const matches = useMemo(() => term ? rows.filter(row => row.search.includes(term))
    : group === 10 ? recent.flatMap(glyph => rows.filter(r => r.glyph === glyph))
    : rows.filter(row => row.group === group), [rows, term, group, recent]);

  return <section ref={panelRef} className={phone ? 'emoji-picker is-sheet' : 'emoji-picker'} role="dialog" aria-modal={phone || undefined}
    aria-label="Emojis e figurinhas" {...sheetProps}>
    <div className="emoji-picker-handle" aria-hidden="true" />
    <div className="sl-picker-tabs">
      <button type="button" aria-pressed={!stickers} onClick={() => setStickers(false)}>Emojis</button>
      <button type="button" aria-pressed={stickers} onClick={() => setStickers(true)}>Figurinhas</button>
    </div>
    {stickers ? <Stickers key={props.owner} {...props} /> : <>
      <input className="sl-picker-search" aria-label="Buscar emoji" placeholder="Buscar emoji" value={query}
        onChange={e => { setQuery(e.target.value); setLimit(120); }} />
      <nav className="sl-picker-groups" aria-label="Categorias de emojis">
        {[10,0,1,2,3,4,5,6,7,8,9].map(i => <button type="button" key={i} aria-label={groups[i]} title={groups[i]}
          aria-pressed={!term && i === group} onClick={() => { setQuery(''); setGroup(i); setLimit(120); }}>{icons[i]}</button>)}
      </nav>
      <strong>{term ? 'Resultados' : groups[group]} · {matches.length}</strong>
      <div className="emoji-picker-grid" key={group + ':' + term} onScroll={e => {
        const el = e.currentTarget;
        if (el.scrollHeight - el.scrollTop - el.clientHeight < 100 && limit < matches.length) setLimit(limit + 120);
      }}>
        {!matches.length && <p>{failed ? 'Catálogo indisponível.' : !rows.length ? 'Carregando…' : 'Nenhum emoji encontrado.'}</p>}
        {matches.slice(0,limit).map(row => <button type="button" key={row.glyph} title={row.title} aria-label={row.title}
          onClick={() => {
            const next = [row.glyph, ...recent.filter(g => g !== row.glyph)].slice(0, 36);
            setRecent(next);
            try { localStorage.setItem(key, JSON.stringify(next)); } catch { /* armazenamento opcional */ }
            onSelect(row.glyph);
          }}>{row.glyph}</button>)}
      </div>
    </>}
  </section>;
});
export default EmojiPicker;
