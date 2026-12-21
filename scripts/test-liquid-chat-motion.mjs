// node scripts/test-liquid-chat-motion.mjs — local fixture rendered by the project's Chromium (Electron).
import { build } from 'vite';
import { createServer } from 'node:http';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { fileURLToPath } from 'node:url';
import { mkdtemp,readFile,rm } from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import electron from 'electron';
const root=fileURLToPath(new URL('../',import.meta.url));
const out=await build({root,configFile:false,logLevel:'error',build:{write:false,
  rolldownOptions:{input:path.join(root,'scripts','fixture-liquid-chat-motion.tsx')},cssCodeSplit:false}});
const files=Object.values([out].flat()).flatMap(o=>o.output);
const js=files.find(f=>f.type==='chunk'&&f.isEntry).fileName;
const css=files.find(f=>f.fileName.endsWith('.css')).fileName;
const server=createServer((req,res)=>{
  const route=new URL(req.url,'http://127.0.0.1').pathname.slice(1);
  const asset=files.find(f=>f.fileName===route);
  res.setHeader('Content-Security-Policy', "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; media-src blob:; font-src 'self'; connect-src 'self'");
  if (/^chat\/(emoji\.tsv|stickers\.txt|cat-\d+\.webp|NotoColorEmoji\.ttf)$/.test(route)) {
    readFile(path.join(root,'public',route)).then(data=>res.end(data),()=>res.writeHead(404).end());
    return;
  }
  if(!route){res.setHeader('Content-Type','text/html');res.end('<!doctype html><meta charset="UTF-8"><link rel="stylesheet" href="/'+css+'"><main id="root"></main><script type="module" src="/'+js+'"></script>');}
  else if(asset){res.setHeader('Content-Type',asset.fileName.endsWith('.css')?'text/css':'text/javascript');res.end(asset.code??asset.source);}
  else res.writeHead(404).end();
});
await new Promise(r=>server.listen(0,'127.0.0.1',r));
try{
  const profile=await mkdtemp(path.join(os.tmpdir(),'sl-glass-chat-'));
  try { const {stdout}=await promisify(execFile)(electron,[path.join(root,'scripts','run-liquid-chat-motion.cjs')],{windowsHide:true,timeout:55000,
    env:{...process.env,SL_GLASS_QA_ORIGIN:'http://127.0.0.1:'+server.address().port,SL_GLASS_QA_PROFILE:profile}});
  process.stdout.write(stdout);
  } catch (error) {
    console.error(await readFile(path.join(profile,'glass-qa.log'),'utf8').catch(()=>''));
    throw error;
  } finally {
    if(path.dirname(profile)===path.resolve(os.tmpdir()) && path.basename(profile).startsWith('sl-glass-chat-')){
      await rm(profile,{recursive:true,force:true,maxRetries:3,retryDelay:150}).catch(()=>{});
    }
  }
}finally{server.closeAllConnections();await new Promise(r=>server.close(r));}
