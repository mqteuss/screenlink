// Test-only Vite entry. No microphone, account, signaling or production data.
import React, { useCallback, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { MediaLightbox, type MediaLightboxItem } from '../src/components/MediaLightbox';
import { SelectionInk } from '../src/components/SelectionInk';
import { preferredScroll } from '../src/liquidMotion';
import '../src/visual-tokens.css'; import '../src/motion.css'; import '../src/room.css';
import '../src/home-parity.css'; import '../src/liquid-motion.css';
import '../src/liquid-shell-motion.css';
import { TopBar, type DrawerTab } from '../src/components/TopBar';
import { LobbyStage } from '../src/components/LobbyStage';
import OnboardingDialog from '../src/components/OnboardingDialog';
import { FriendsPanel } from '../src/components/FriendsPanel';
const url = 'data:image/svg+xml,' + encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="320" height="120"><rect width="320" height="120" fill="teal"/></svg>');
function Fixture() {
  const [media,setMedia] = useState<MediaLightboxItem|null>(null);
  const [tab,setTab] = useState('one');
  return <div className={'sl-shell unified-room-app ' + (location.search.includes('appReduce') ? 'animations-disabled' : '')}>
    <div role="tablist" className="sl-shared-tabs sl-glass-selection" style={{width:240}}>
      <SelectionInk selection={tab} />
      {['one','two','three'].map(id=><button role="tab" aria-selected={id===tab} key={id} onClick={()=>setTab(id)}>{id}</button>)}
    </div>
    <button id="source" style={{width:80,height:35}} onClick={e=>setMedia({url,kind:'image',name:'Synthetic',senderName:'QA',sentAt:1,source:e.currentTarget})}>Foto</button>
    <button id="scroll-choice" onClick={e=>{e.currentTarget.textContent=preferredScroll(e.currentTarget);}}>Scroll</button>
    <MediaLightbox item={media} onClose={()=>setMedia(null)}/>
  </div>;
}
function ShellFixture() {
  const [drawer,setDrawer] = useState<DrawerTab|null>(null);
  const [copied,setCopied] = useState<'link'|'code'|''>('');
  const [join,setJoin] = useState('');
  const [invalid,setInvalid] = useState(false);
  const [tutorial,setTutorial] = useState(false);
  const [step,setStep] = useState(0);
  const [authBusy,setBusy] = useState(false);
  const [authError,setError] = useState('');
  const [authNotice,setNotice] = useState('');
  const shellRef = useRef<HTMLDivElement>(null);
  const finish = useCallback(()=>setTutorial(false),[]);
  const reduce = location.search.includes('appReduce');
  const phone = innerWidth <= 600;
  const simulateAuth = async (email:string) => {
    setBusy(true); setError(''); setNotice('');
    await new Promise(resolve=>setTimeout(resolve,280));
    setBusy(false);
    if (email.startsWith('bad')) setError('Erro simulado');
    else setNotice('Confirmação simulada');
  };
  return <div className={'sl-shell unified-room-app ' + (reduce ? 'animations-disabled' : '')}>
    <TopBar inCall desktopApp phone={phone} roomLabel="ABC123" hasJoinCode hasInviteToken={false}
      copied={copied} connectionQuality="ready" connectionStatusLabel="Sala pronta" signalingConnected
      mediaLatency={null} latencyLabel="0" packetLossLabel="0%" connectedPeerCount={0} turnAvailable={false}
      participantCount={1} unreadMessages={1} incomingFriendRequests={0} onlineFriendsCount={0}
      drawerTab={drawer} profileName="QA" profileAvatar="orbit" speaking={false} isLeader
      hasUpdateBadge={false} animationsEnabled={!reduce}
      onCopy={setCopied} onOpenQr={()=>{throw Error('Disabled QR activated');}}
      onToggleDrawer={tab=>setDrawer(old=>old===tab?null:tab)} onOpenSettings={()=>{}} />
    <button type="button" id="tutorial" onClick={()=>setTutorial(true)}>Tutorial de teste</button>
    <LobbyStage joinValue={join} joinEntryError={invalid} invalidEntryMessage="Código inválido"
      joinInputShellRef={shellRef} hasSavedOwnerSession={false} signedIn={false} activeResolution={1080}
      activeFps={60} adaptiveBitrate bitrateLabel="" showWindowsDownload={false} showAndroidDownload={false}
      windowsInstallerUrl="" androidApkUrl="" phone={phone}
      onJoinValueChange={value=>{setJoin(value);setInvalid(false);}}
      onJoinSubmit={event=>{event.preventDefault();setInvalid(true);}}
      onCreateRoom={()=>{}} onResumeOwnerSession={()=>{}} onOpenVideoSettings={()=>{}} onOpenAuth={()=>{}}/>
    <FriendsPanel signedIn={false} cloudProfile={null}
      snapshot={{friends:[],incomingRequests:[],outgoingRequests:[]}}
      inRoom={false} invitedFriendIds={new Set()} authBusy={authBusy} authError={authError} authNotice={authNotice}
      onSignIn={simulateAuth} onSignUp={simulateAuth} onSignOut={async()=>{}}
      onSendFriendRequest={async()=>({ok:true,message:''})} onAcceptRequest={async()=>{}}
      onRemoveFriendship={async()=>{}} onInviteFriend={async()=>{}} onCopyUsername={()=>{}}
      copiedUsername={false}/>
    {tutorial && <OnboardingDialog open className="is-open" step={step} onStepChange={setStep} onFinish={finish}/>}
  </div>;
}

createRoot(document.getElementById('root')!).render(location.search.includes('shell') ? <ShellFixture/> : <Fixture/>);
