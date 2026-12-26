const test=require('node:test');const assert=require('node:assert/strict');const fs=require('node:fs');const vm=require('node:vm');
const code=fs.readFileSync(__dirname+'/../app/src/main/assets/ui-performance.js','utf8');
function harness(){
 let clock=100, rafId=0;const raf=new Map(),timers=new Map(),listeners=new Map(),observers=[];
 class Observer{
  static supportedEntryTypes=['long-animation-frame','longtask'];
  constructor(callback){this.callback=callback;this.disconnected=false;observers.push(this);}
  observe(o){this.type=o.type;}takeRecords(){return [];}disconnect(){this.disconnected=true;}
 }
 const on=(k,f)=>listeners.set(k,f),off=(k,f)=>{if(listeners.get(k)===f)listeners.delete(k)};
 const document={hidden:false,addEventListener:on,removeEventListener:off};
 const window={PerformanceObserver:Observer,addEventListener:on,removeEventListener:off};
 const context={window,document,location:{href:'https://example.test/chat?private=secret'},PerformanceObserver:Observer,URL,performance:{now:()=>clock},
  requestAnimationFrame:fn=>{raf.set(++rafId,fn);return rafId},cancelAnimationFrame:id=>raf.delete(id),
  setTimeout:(fn,ms)=>{timers.set(1,{fn,ms});return 1},clearTimeout:id=>timers.delete(id)};
 vm.runInNewContext(code,context);return {api:window.__sillyFlightUiPerfV1,document,window,raf,timers,listeners,observers,
  advance(ms){clock+=ms;const pending=[...raf.values()];raf.clear();for(const fn of pending)fn(clock)}};
}
test('measurement is idle until requested and cleans up after a bounded run',()=>{
 const h=harness();assert.equal(h.api.snapshot(),null);assert.equal(h.observers.length,0);assert.equal(h.raf.size,0);
 assert.equal(h.api.start(),true);assert.equal(h.api.start(),false);assert.equal(h.timers.get(1).ms,15000);
 h.advance(16);h.advance(16);h.advance(80);h.timers.get(1).fn();
 const report=h.api.snapshot();assert.equal(report.running,false);assert.equal(report.maxFrameGapMs,80);
 assert.equal(report.frames,3);assert.equal(h.raf.size,0);assert.equal(h.timers.size,0);assert.equal(h.listeners.size,0);
 assert.ok(h.observers.every(o=>o.disconnected));
});
test('slow script grouping removes origins, query strings and fragments; hiding stops recording',()=>{
 const h=harness();h.api.start();const observer=h.observers.find(o=>o.type==='long-animation-frame');
 observer.callback({getEntries:()=>[{blockingDuration:30,scripts:[{sourceURL:'https://private.example/scripts/extensions/third-party/archive/index.js?token=SECRET#PERSONAL',duration:60,forcedStyleAndLayoutDuration:40}]}]});
 const report=h.api.snapshot();assert.equal(report.sources[0].code,'archive/index.js');assert.equal(report.sources[0].layoutMs,40);
 assert.equal(/SECRET|PERSONAL|private\.example/.test(JSON.stringify(report)),false);
 h.document.hidden=true;h.listeners.get('visibilitychange')();assert.equal(h.api.snapshot().reason,'hidden');assert.equal(h.raf.size,0);
 assert.equal(h.api.start(),false);
});
