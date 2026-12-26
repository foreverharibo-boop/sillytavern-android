const test = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const code = fs.readFileSync(__dirname + '/../app/src/main/assets/reply-alerts.js', 'utf8');
function hash(text) { let h=0x811c9dc5; for(let i=0;i<text.length;i++)h=Math.imul(h^text.charCodeAt(i),0x01000193);return (h>>>0).toString(36); }
function harness(initial=[],late=false) {
 const messages=[], handlers={}, listeners={}, intervals=[];
 const ctx={chat:initial,event_types:{MESSAGE_RECEIVED:'received',CHARACTER_MESSAGE_RENDERED:'rendered',CHAT_CHANGED:'changed',GENERATION_STARTED:'started',GENERATION_STOPPED:'stopped',MESSAGE_SWIPED:'swiped'},eventSource:{on:(name,fn)=>(handlers[name]??=[]).push(fn)}};
 const window={addEventListener:(name,fn)=>listeners[name]=fn};window.top=window;
 if(!late)window.SillyTavern={getContext:()=>ctx};
 const sandbox={window,setInterval:fn=>intervals.push(fn),nativeToken:'token',Map,Number,String,Math,Array,JSON};
 const run=()=>vm.runInNewContext(code,sandbox);run();
 const emit=(name,...args)=>(handlers[name]||[]).forEach(fn=>fn(...args));
 const connect=()=>listeners.message({data:sandbox.nativeToken,ports:[{start(){},close(){},postMessage:s=>messages.push(JSON.parse(s))}]});
 const tick=()=>intervals.forEach(fn=>fn());
 const add=(mes='new private reply')=>{const id=ctx.chat.length;ctx.chat.push({mes,is_user:false,swipe_id:0,swipes:[mes],extra:{}});emit('received',id,'normal');return id;};
 const translated=(id,text='private translated reply',overrides={},stateKey='verba_current_translation')=>{const m=ctx.chat[id];const source=m.swipes?.[m.swipe_id]??m.mes;m.extra={display_text:text,[stateKey]:{translation:text,sourceHash:hash(source),swipeId:m.swipe_id,...overrides}};};
 const events=()=>messages.filter(m=>m.kind!=='ready');
 return {ctx,window,listeners,handlers,intervals,sandbox,run,emit,connect,tick,add,translated,events};
}
test('reply and verified Verba application are separate, once each, without message content',()=>{
 const h=harness();h.connect();const id=h.add();
 assert.deepEqual(h.events().map(x=>x.kind),['reply']);h.tick();h.emit('rendered',id);assert.equal(h.events().length,1);
 h.translated(id);h.tick();h.tick();h.emit('received',id,'normal');
 assert.deepEqual(h.events().map(x=>x.kind),['reply','translation']);
 assert.equal(h.events()[0].key,h.events()[1].key);
 assert.ok(!JSON.stringify(h.events()).includes('private'));
});
test('opening old chats and first greetings produces no alerts',()=>{
 const h=harness([{mes:'old',is_user:false,extra:{}}]);h.connect();h.emit('received',0,'normal');
 h.ctx.chat.push({mes:'hello'});h.emit('received',1,'first_message');h.tick();assert.equal(h.events().length,0);
 h.ctx.chat=[{mes:'another old chat'}];h.emit('changed');h.emit('received',0,'normal');h.tick();assert.equal(h.events().length,0);
});
test('ignores user/system/quiet/impersonation and malformed event ids',()=>{
 const h=harness();h.connect();
 for(const m of [{mes:'user',is_user:true},{mes:'system',is_system:true},{mes:''}]){h.ctx.chat.push(m);h.emit('received',h.ctx.chat.length-1,'normal');}
 h.ctx.chat.push({mes:'hidden'});for(const t of ['quiet','impersonate'])h.emit('received',3,t);
 for(const id of [-1,'3',{},Infinity])h.emit('received',id,'normal');assert.equal(h.events().length,0);
});
test('old translation, blank result, or display text alone is not completion',()=>{
 const h=harness();h.connect();const id=h.add();h.ctx.chat[id].extra.display_text='something';h.tick();
 h.translated(id,'old',{sourceHash:hash('different source')});h.tick();h.translated(id,'   ');h.tick();
 h.translated(id,'valid');h.ctx.chat[id].extra.display_text='not applied';h.tick();assert.equal(h.events().length,1);
 h.ctx.chat[id].extra.display_text='valid';h.tick();assert.equal(h.events().length,2);
});
test('swipe change discards old pending translation and new generated swipe gets new alerts',()=>{
 const h=harness();h.connect();const id=h.add();const m=h.ctx.chat[id];
 m.swipes.push('new swipe');m.swipe_id=1;h.translated(id);h.tick();assert.equal(h.events().length,1);
 h.emit('received',id,'swipe');assert.deepEqual(h.events().map(x=>x.kind),['reply','swipe','translation']);
});
test('source cleanup waits for matching final translation, and missing swipe is ignored',()=>{
 const h=harness();h.connect();const id=h.add();const m=h.ctx.chat[id];
 h.translated(id);m.swipes[0]='cleaned source';h.tick();assert.equal(h.events().length,1);
 h.translated(id);h.tick();assert.equal(h.events().length,2);
 m.swipe_id=9;h.emit('received',id,'swipe');assert.equal(h.events().length,2);
});
test('changing chat drops pending old translation and never alerts restored history',()=>{
 const h=harness();h.connect();const id=h.add();const old=h.ctx.chat;h.ctx.chat=[];h.emit('changed');
 old[id].extra={display_text:'done',verba_current_translation:{sourceHash:hash(old[id].mes),translation:'done',swipeId:0}};
 h.tick();h.ctx.chat=old;h.emit('changed');h.tick();assert.equal(h.events().length,1);
});
test('late ST context, channel handshake, and reinjection do not multiply handlers or alerts',()=>{
 const h=harness([],true);h.window.SillyTavern={getContext:()=>h.ctx};h.tick();h.add();assert.equal(h.events().length,0);
 h.connect();assert.equal(h.events().length,1);h.run();h.connect();h.tick();
 assert.equal(h.intervals.length,1);assert.equal(h.handlers.received.length,1);assert.equal(h.events().length,1);
});
test('accepts a verified record kept in the current swipe metadata',()=>{
 const h=harness();h.connect();const id=h.add();h.translated(id);
 const m=h.ctx.chat[id];m.swipe_info=[{extra:m.extra}];m.extra={};h.tick();assert.equal(h.events().length,2);
});

for (const stateKey of ['verba_current_translation', 'verba_deep_current_translation']) {
 test(`${stateKey}: applied translation emits once, including swipe metadata`,()=>{
  for (const inSwipe of [false,true]) {
   const h=harness();h.connect();const id=h.add();
   h.translated(id,'완료된 번역',{},stateKey);
   if(inSwipe){const m=h.ctx.chat[id];m.swipe_info=[{extra:m.extra}];m.extra={};}
   h.tick();h.emit('rendered',id);h.tick();
   assert.deepEqual(h.events().map(x=>x.kind),['reply','translation']);
   assert.equal(h.events()[0].key,h.events()[1].key);
   assert.ok(!JSON.stringify(h.events()).includes('완료된 번역'));
  }
 });
 test(`${stateKey}: rejects intermediate, stale, wrong-swipe and unapplied records`,()=>{
  const h=harness();h.connect();const id=h.add();
  for (const [text,overrides] of [['',{}],['   ',{}],['old',{sourceHash:'wrong'}],['other swipe',{swipeId:7}]]) {
   h.translated(id,text,overrides,stateKey);h.tick();
  }
  h.translated(id,'ready',{},stateKey);h.ctx.chat[id].extra.display_text='still translating';h.tick();
  assert.deepEqual(h.events().map(x=>x.kind),['reply']);
  h.ctx.chat[id].extra.display_text='ready';h.tick();
  assert.deepEqual(h.events().map(x=>x.kind),['reply','translation']);
 });
 test(`${stateKey}: discards pending translations after chat or swipe changes`,()=>{
  const h=harness();h.connect();const id=h.add();
  h.ctx.chat[id].swipes.push('new swipe');h.ctx.chat[id].swipe_id=1;
  h.translated(id,'new translation',{},stateKey);h.tick();
  assert.equal(h.events().length,1);
  h.emit('received',id,'swipe');assert.equal(h.events().length,3);
  const next=h.add('later reply');const old=h.ctx.chat;
  h.ctx.chat=[];h.emit('changed');
  old[next].extra={display_text:'done',[stateKey]:{translation:'done',sourceHash:hash('later reply'),swipeId:0}};
  h.tick();h.ctx.chat=old;h.emit('changed');h.tick();assert.equal(h.events().length,4);
 });
}
test('both translators and mirrored records never duplicate a completion alert',()=>{
 const h=harness();h.connect();const id=h.add();h.translated(id,'same');
 const m=h.ctx.chat[id];m.extra.verba_deep_current_translation={...m.extra.verba_current_translation};
 m.swipe_info=[{extra:{...m.extra}}];h.tick();h.tick();
 h.translated(id,'changed by other translator',{},'verba_deep_current_translation');h.tick();
 assert.deepEqual(h.events().map(x=>x.kind),['reply','translation']);
});

test('non-streaming swipe arrives before its slot is filled; one swipe and one translation notify',()=>{
 const h=harness();h.connect();const id=h.add();const m=h.ctx.chat[id];
 m.swipe_id=1;m.swipes.length=2;m.mes='new non-streaming answer';
 h.emit('received',id,'swipe');
 assert.deepEqual(h.events().map(x=>x.kind),['reply','swipe']);
 m.swipes[1]=m.mes;h.emit('received',id,'swipe');h.translated(id);h.tick();
 assert.deepEqual(h.events().map(x=>x.kind),['reply','swipe','translation']);
 m.swipe_id=0;h.emit('swiped',id);h.emit('rendered',id);h.tick();
 m.swipe_id=1;h.emit('swiped',id);h.tick();assert.equal(h.events().length,3);
});
test('cancelled swipe does not notify; next genuine generation can notify',()=>{
 const h=harness();h.connect();const id=h.add();const m=h.ctx.chat[id];
 h.emit('started','swipe',{},false);h.emit('stopped');
 m.swipes.push('partial');m.swipe_id=1;h.emit('received',id,'swipe');
 assert.equal(h.events().length,1);
 h.emit('started','swipe',{},false);m.swipes.push('complete');m.swipe_id=2;
 h.emit('received',id,'swipe');assert.equal(h.events()[1].kind,'swipe');
});
const simEvent=(id='run-1',operation='new')=>({detail:{version:1,source:'SimulationManager-Haribo',id,operation,name:'Alex',avatar:'',avatarKind:'file'}});
test('simulation completions are separate, once only across reinjection and chat changes',()=>{
 const h=harness();h.connect();h.listeners['simulation-manager:response-completed'](simEvent());
 h.ctx.chat=[];h.emit('changed');h.run();h.connect();
 h.listeners['simulation-manager:response-completed'](simEvent());
 for(const op of ['regenerate','continue','directed-continue','rp','part-regenerate','revision','multi-send'])
  h.listeners['simulation-manager:response-completed'](simEvent(op,op));
 assert.equal(h.events().length,8);assert.ok(h.events().every(e=>e.kind==='simulation'&&e.name==='Alex'));
 assert.equal(new Set(h.events().map(e=>e.key)).size,8);
 assert.ok(h.events().every(e=>!('operation' in e)&&!('id' in e)));
});
test('multi-send completions queued before bridge handshake survive chat switching',()=>{
 const h=harness();h.listeners['simulation-manager:response-completed'](simEvent());
 h.ctx.chat=[];h.emit('changed');h.connect();assert.equal(h.events().length,1);
});
test('unrelated or malformed simulation events never create an alert',()=>{
 const h=harness();h.connect();
 for(const patch of [{version:2},{source:'other'},{id:''},{id:'a'.repeat(81)},{operation:'failed'},{operation:'cancelled'}]){
  const e=simEvent();Object.assign(e.detail,patch);h.listeners['simulation-manager:response-completed'](e);
 }
 assert.equal(h.events().length,0);
});

test('idle untranslated replies never hash bodies, stale records hash once, source edits invalidate cache',()=>{
 const h=harness();h.connect();
 let work=0;
 const measuredMath=Object.create(Math);measuredMath.imul=(a,b)=>{work++;return Math.imul(a,b);};
 h.sandbox.Math=measuredMath;
 for(let i=0;i<64;i++)h.add('x'.repeat(10000)+i);
 for(let i=0;i<100;i++)h.tick();
 assert.equal(work,0,'untranslated replies must not repeatedly scan full bodies');
 const id=63, message=h.ctx.chat[id];
 h.translated(id,'stale',{sourceHash:'mismatch'});h.tick();
 const once=work;
 assert.equal(once,message.mes.length);
 for(let i=0;i<100;i++)h.tick();
 assert.equal(work,once,'unchanged stale record reuses its source hash');
 message.swipes[0]+='edited';h.tick();
 assert.equal(work,once+message.swipes[0].length,'source change invalidates the hash');
 h.translated(id);h.tick();h.tick();
 assert.equal(h.events().filter(e=>e.kind==='translation').length,1);
});

test('switching to a long restored history never hashes its message bodies',()=>{
 const h=harness();h.connect();let work=0;
 const measuredMath=Object.create(Math);measuredMath.imul=(a,b)=>{work++;return Math.imul(a,b);};h.sandbox.Math=measuredMath;
 h.ctx.chat=Array.from({length:1000},(_,i)=>({mes:'x'.repeat(10000)+i}));h.emit('changed');h.tick();
 assert.equal(work,0);h.emit('received',999,'normal');assert.equal(h.events().length,0);
});

test('completed translations stop polling the chat until there is another reply',()=>{
 const h=harness();h.connect();
 const id=h.add();h.translated(id);h.tick();
 let reads=0;
 h.window.SillyTavern.getContext=()=>{reads++;return h.ctx;};
 for(let i=0;i<3600;i++)h.tick();
 assert.equal(reads,0);
 const next=h.add('next reply');h.translated(next);h.tick();
 assert.deepEqual(h.events().map(x=>x.kind),['reply','translation','reply','translation']);
});
