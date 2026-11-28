(() => {
  if (window.__sillyFlightProbeV1) return;
  const probe = {
    pageId: Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 8),
    startedAt: Date.now(), ticks: 0, lastTick: Date.now(), maxGapMs: 0,
    hookReady: false, generation: 'unknown', received: 0, rendered: 0,
    events: [], visibility: document.visibilityState,
  };
  function record(type) {
    probe.events.push({ type, at: Date.now(), visibility: document.visibilityState });
    if (probe.events.length > 40) probe.events.shift();
  }
  function hook() {
    if (probe.hookReady) return;
    try {
      const ctx = window.SillyTavern?.getContext?.();
      if (!ctx?.eventSource?.on || !ctx.eventTypes) return;
      const handlers = {
        GENERATION_STARTED: () => { probe.generation = 'running'; record('generation_started'); },
        GENERATION_ENDED: () => { probe.generation = 'ended'; record('generation_ended'); },
        GENERATION_STOPPED: () => { probe.generation = 'stopped'; record('generation_stopped'); },
        MESSAGE_RECEIVED: () => { probe.received++; record('message_received'); },
        CHARACTER_MESSAGE_RENDERED: () => { probe.rendered++; record('message_rendered'); },
      };
      for (const [key, handler] of Object.entries(handlers)) {
        if (ctx.eventTypes[key]) ctx.eventSource.on(ctx.eventTypes[key], handler);
      }
      probe.hookReady = true;
      record('hook_ready');
    } catch (_) { /* The probe never interrupts the page or extension. */ }
  }
  window.__sillyFlightProbeV1 = probe;
  setInterval(() => {
    const now = Date.now();
    probe.maxGapMs = Math.max(probe.maxGapMs, now - probe.lastTick);
    probe.lastTick = now;
    probe.ticks++;
    hook();
  }, 1000);
  document.addEventListener('visibilitychange', () => {
    probe.visibility = document.visibilityState;
    record('visibility_changed');
  });
  hook();
})();
