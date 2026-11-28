const test = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const code = fs.readFileSync(__dirname+'/../app/src/main/assets/probe.js','utf8');
function harness(withContext=true) {
 let now=100000; const intervals=[],handlers={},listeners={};
 const context={eventTypes:{GENERATION_STARTED:'start',GENERATION_ENDED:'end',GENERATION_STOPPED:'stop',MESSAGE_RECEIVED:'received',CHARACTER_MESSAGE_RENDERED:'rendered'},eventSource:{on:(key,fn)=>{(handlers[key]??=[]).push(fn)}}};
 const window={};if(withContext)window.SillyTavern={getContext:()=>context};
 const sandbox={window,document:{visibilityState:'visible',addEventListener:(key,fn)=>listeners[key]=fn},Date:{now:()=>now},Math,setInterval:(fn)=>intervals.push(fn)};
 vm.runInNewContext(code,sandbox);
 return {sandbox,window,context,intervals,handlers,listeners,tick:(ms)=>{now+=ms;intervals.forEach(fn=>fn())},run:()=>vm.runInNewContext(code,sandbox)};
}
test('detects a long JS gap without counting it as successful work',()=>{
 const h=harness();h.tick(1000);h.sandbox.document.visibilityState='hidden';h.listeners.visibilitychange();h.tick(120000);
 assert.equal(h.window.__sillyFlightProbeV1.ticks,2);assert.equal(h.window.__sillyFlightProbeV1.maxGapMs,120000);
});
test('repeated injection does not duplicate timers or event hooks',()=>{
 const h=harness();const id=h.window.__sillyFlightProbeV1.pageId;h.run();h.tick(1000);
 assert.equal(h.intervals.length,1);assert.equal(h.handlers.received.length,1);assert.equal(h.window.__sillyFlightProbeV1.pageId,id);
});
test('hooks a late SillyTavern context and stores no message content',()=>{
 const h=harness(false);assert.equal(h.window.__sillyFlightProbeV1.hookReady,false);
 h.window.SillyTavern={getContext:()=>h.context};h.tick(1000);h.handlers.received[0]('PRIVATE TEXT');
 h.handlers.end[0]();assert.equal(h.window.__sillyFlightProbeV1.received,1);
 assert.equal(h.window.__sillyFlightProbeV1.generation,'ended');
 assert.ok(!JSON.stringify(h.window.__sillyFlightProbeV1).includes('PRIVATE TEXT'));
});
test('bounded event log and graceful non-SillyTavern page',()=>{
 const h=harness(false);h.tick(1000);assert.equal(h.window.__sillyFlightProbeV1.hookReady,false);
 for(let i=0;i<100;i++)h.listeners.visibilitychange();assert.equal(h.window.__sillyFlightProbeV1.events.length,40);
});
