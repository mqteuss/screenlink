// Test-only UI, synthetic contacts, messages, files and oscillator. No real account or mic.
import React, { Profiler, StrictMode, useState } from 'react';
import { createRoot } from 'react-dom/client';
import '../src/visual-tokens.css';
import '../src/motion.css';
import '../src/room.css';
import '../src/home-parity.css';
import '../src/liquid-motion.css';
import { DirectChatPane } from '../src/components/DirectChatPane';
import { MessagingSidebar, type MergedConversationItem } from '../src/components/MessagingSidebar';
import type { LocalConversation, LocalMessage } from '../src/localMessageStore';

const now = Date.now();
const peers: LocalConversation[] = ['Ana QA', 'Bruno QA'].map((title, index) => ({
  id: 'fixture-' + index, kind: 'dm', peerUserId: 'peer-' + index, title, handle: 'fixture' + index,
  avatar: 'orbit', lastMessageText: '', lastMessageAt: now - index, unreadCount: 0, updatedAt: now
}));
const rows: LocalMessage[] = Array.from({ length: 160 }, (_, n) => ({
  id: 'row-' + n, conversationId: peers[0].id, senderId: n % 2 ? 'peer-0' : 'test-owner',
  senderName: n % 2 ? 'Ana QA' : 'Teste', text: 'Mensagem fictícia ' + n,
  sentAt: now - 1000 * (160 - n), system: false, delivery: n % 2 ? null : 'delivered'
}));
const controls = {
  writes: [] as Array<{ peer: string; text: string; name?: string }>,
  audios: [] as number[],
  renders: 0,
  failNextWrite: false,
  microphone: 'denied' as 'denied' | 'synthetic',
  stream: null as MediaStream | null,
  closeSource: null as (() => void) | null
};
Object.assign(window, { chatQA: controls });
Object.defineProperty(navigator.mediaDevices, 'getUserMedia', {
  value: async () => {
    if (controls.microphone === 'denied') throw new DOMException('Fixture denial', 'NotAllowedError');
    controls.closeSource?.();
    const context = new AudioContext();
    await context.resume();
    const source = context.createOscillator();
    const output = context.createMediaStreamDestination();
    source.connect(output);
    source.start();
    controls.stream = output.stream;
    controls.closeSource = () => { source.stop(); void context.close(); };
    return output.stream;
  }
});
const noop = () => {};
const noAsync = async () => {};
function Fixture() {
  const [selected, setSelected] = useState<MergedConversationItem | null>(null);
  const [messages, setMessages] = useState(rows);
  const [history, setHistory] = useState<'ready' | 'loading' | 'error'>('ready');
  Object.assign(controls, { setHistory });
  const phone = innerWidth < 769;
  const reduced = location.search.includes('appReduce');
  const activeItems = selected?.conversationId === peers[0].id ? messages : [];
  return <div className={'app room-app unified-room-app sl-shell view-' + (selected ? 'dm' : 'lobby') +
    (phone ? ' viewer-mode is-mobile-room is-phone-room' : '') + (reduced ? ' animations-disabled' : '')}>
    <MessagingSidebar activeView={selected ? 'dm' : 'lobby'} activeDmId={selected?.conversationId ?? null}
      signedIn cloudProfile={null} profileName="Test owner" profileAvatar="orbit" friends={[]} incomingRequests={[]}
      conversations={peers} inRoom={false} roomLabel="" participantCount={0} hasUpdateBadge={false} speaking={false}
      isLeader={false} desktopApp={!phone} onSelectLobby={() => setSelected(null)} onSelectDm={setSelected}
      onJumpToRoom={noop} onLeaveRoom={noop} onOpenAuth={noop} onOpenSettings={noop}
      onSendFriendRequest={async () => ({ ok: true, message: 'Pedido de teste' })}
      onAcceptRequest={noAsync} onRejectRequest={noAsync}/>
    <main className="sl-main-area">
    {selected && <Profiler id="chat" onRender={() => controls.renders++}>
      <DirectChatPane conversationId={selected.conversationId} peerUserId={selected.peerUserId}
        peerName={selected.title} peerHandle={selected.handle} peerAvatar="orbit" peerOnline
        selfUserId="test-owner" messages={activeItems} historyStatus={history} historyError="Falha simulada"
        inRoom={false} phone={phone} onBack={() => setSelected(null)} onCallPeer={noop}
        onRetryMessage={noop} onClearHistory={noAsync} onDeleteMessage={noop} onRequestMedia={noop}
        onRetryLoadHistory={() => setHistory('ready')}
        onToggleReaction={(message, emoji) => setMessages(old => old.map(row => row !== message ? row : {
          ...row, reactions: row.reactions?.[emoji]?.includes('test-owner') ? {} : { [emoji]: ['test-owner'] }
        }))}
        onSendAudio={async (_peer, blob) => {
          controls.audios.push(blob.size);
          controls.closeSource?.();
          controls.closeSource = null;
          return true;
        }}
        onSendMessage={async (peer, text, options) => {
          if (controls.failNextWrite) {
            controls.failNextWrite = false;
            return false;
          }
          controls.writes.push({ peer, text, name: options?.mediaFile?.name });
          return true;
        }}/>
    </Profiler>}
    </main>
  </div>;
}
createRoot(document.getElementById('root')!).render(<StrictMode><Fixture/></StrictMode>);
