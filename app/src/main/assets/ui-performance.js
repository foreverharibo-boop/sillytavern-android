// Opt-in, bounded 15-second observation. No input text, messages, DOM scans or network requests.
(() => {
  if (window.__sillyFlightUiPerfV1) return;
  let result = null, running = false, frame = 0, timer = 0, observers = [], gaps = [], sources = new Map();
  let started = 0, previous = 0;
  const round = n => Math.round(n * 10) / 10;
  function label(value) {
    if (!value) return '앱·인라인 코드';
    try {
      const path = new URL(value, location.href).pathname;
      const extension = path.match(/\/extensions\/third-party\/([^/]+)\/([^/]+)$/);
      if (extension) return extension[1].slice(0, 60) + '/' + extension[2].slice(0, 80);
      return path.split('/').pop().slice(0, 80) || '공용 코드';
    } catch (_) { return '알 수 없는 코드'; }
  }
  function consume(list, type) {
    for (const entry of list.getEntries()) {
      if (!running) return;
      if (type === 'longtask') { result.longTasks++; result.longTaskMs += entry.duration; continue; }
      result.longFrames++;
      result.blockingMs += entry.blockingDuration || 0;
      for (const script of entry.scripts || []) {
        let key = label(script.sourceURL);
        if (!sources.has(key) && sources.size >= 24) key = '기타 코드';
        const row = sources.get(key) || {code:key, ms:0, layoutMs:0, calls:0};
        row.ms += script.duration || 0; row.layoutMs += script.forcedStyleAndLayoutDuration || 0; row.calls++;
        sources.set(key, row);
      }
    }
  }
  function snapshot() {
    if (!result) return null;
    const sorted = [...gaps].sort((a,b) => a-b);
    return {...result, running, elapsedMs:round((running ? performance.now() : result.endedAt) - started),
      frameGapP95Ms: sorted.length ? round(sorted[Math.ceil(sorted.length * .95)-1]) : null,
      maxFrameGapMs: sorted.length ? round(sorted.at(-1)) : null,
      longTaskMs:round(result.longTaskMs), blockingMs:round(result.blockingMs),
      sources:[...sources.values()].sort((a,b)=>b.ms-a.ms).slice(0,8).map(row=>({...row,ms:round(row.ms),layoutMs:round(row.layoutMs)}))};
  }
  function stop(reason = 'completed') {
    if (!running) return;
    for (const [observer,type] of observers) consume({getEntries:()=>observer.takeRecords()},type);
    running=false; result.endedAt=performance.now();result.reason=reason;
    cancelAnimationFrame(frame);clearTimeout(timer);
    observers.forEach(([observer])=>observer.disconnect());observers=[];
    document.removeEventListener('visibilitychange',visibility);
    window.removeEventListener('pagehide',pagehide);
  }
  function visibility() { if (document.hidden) stop('hidden'); }
  function pagehide() { stop('navigation'); }
  function tick(now) {
    if (!running) return;
    if (previous && gaps.length < 4000) gaps.push(now-previous);
    previous=now; result.frames++;frame=requestAnimationFrame(tick);
  }
  function start() {
    if (running || document.hidden) return false;
    started=performance.now();previous=0;gaps=[];sources=new Map();running=true;
    result={frames:0,longFrames:0,longTasks:0,longTaskMs:0,blockingMs:0,supported:[]};
    for (const type of ['long-animation-frame','longtask']) {
      if (!window.PerformanceObserver?.supportedEntryTypes?.includes(type)) continue;
      try {
        const observer=new PerformanceObserver(list=>consume(list,type));
        observer.observe({type,buffered:false});observers.push([observer,type]);result.supported.push(type);
      }catch(_){}
    }
    document.addEventListener('visibilitychange',visibility);window.addEventListener('pagehide',pagehide);
    frame=requestAnimationFrame(tick);timer=setTimeout(stop,15000);return true;
  }
  window.__sillyFlightUiPerfV1={start,snapshot,stop};
})();
