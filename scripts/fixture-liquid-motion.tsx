// Test-only Vite entry. No microphone, account, signaling or production data.
import React, { useState } from 'react';
import { createRoot } from 'react-dom/client';
import { MediaLightbox, type MediaLightboxItem } from '../src/components/MediaLightbox';
import { SelectionInk } from '../src/components/SelectionInk';
import { preferredScroll } from '../src/liquidMotion';
import '../src/visual-tokens.css'; import '../src/motion.css'; import '../src/room.css';
import '../src/home-parity.css'; import '../src/liquid-motion.css';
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
createRoot(document.getElementById('root')!).render(<Fixture/>);
