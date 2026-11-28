// Invoked by native code as (function(nativeToken) { ... })(token).
// Adapter checked against Verba 0.6.149: applyTranslation/currentRecord in index.js.
(() => {
  if (window !== window.top) return;
  const existing = window.__sillyFlightAlertsV1;
  if (existing) { existing.reconnect(nativeToken); return; }
  let token = nativeToken, port = null, context = null, chat = null, sequence = 0;
  const tracked = new Map(), known = new Map(), queued = [];
  const diagnostics = { hooked: false, bridgeReady: false, replies: 0, translations: 0, adapter: 'verba-record-v1' };
  function sourceOf(message) {
    const id = message?.swipe_id;
    if (id !== undefined && id !== null && id !== '' && Array.isArray(message?.swipes)) {
      const index = Number(id);
      if (!Number.isInteger(index) || index < 0) return '';
      const raw = message.swipes[index];
      return typeof raw === 'string' ? raw : String(raw?.mes ?? raw?.text ?? raw?.content ?? raw?.message ?? '');
    }
    return String(message?.mes || '');
  }
  function hash(value) {
    let result = 0x811c9dc5;
    for (let i = 0; i < value.length; i++) result = Math.imul(result ^ value.charCodeAt(i), 0x01000193);
    return (result >>> 0).toString(36);
  }
  function swipe(message) { return message?.swipe_id == null || message.swipe_id === '' ? null : Number(message.swipe_id); }
  function version(message) { return `${swipe(message) ?? 'none'}:${hash(sourceOf(message))}`; }
  function resetChat(next) {
    chat = next; tracked.clear(); known.clear(); queued.length = 0;
    if (Array.isArray(chat)) chat.forEach((message, id) => known.set(id, version(message)));
  }
  function current() {
    const ctx = window.SillyTavern?.getContext?.();
    if (ctx?.chat !== chat) resetChat(ctx?.chat);
    return ctx;
  }
  function senderName(message, ctx) {
    // Prefer the actual speaker (also correct in group chats), not the selected card.
    const name = typeof message?.name === 'string' && message.name.trim()
      ? message.name : (typeof ctx?.name2 === 'string' ? ctx.name2 : '');
    return name.replace(/[\u0000-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069]/g, ' ').trim().slice(0, 80) || 'SillyTavern';
  }
  function send(kind, key, name) {
    const item = { v: 1, token, kind, key };
    if (name) item.name = name;
    if (port) { try { port.postMessage(JSON.stringify(item)); } catch (_) { /* no replay on return */ } }
    else { queued.push(item); if (queued.length > 32) queued.shift(); }
  }
  window.addEventListener('message', event => {
    if (event.data !== token || !event.ports?.[0] || port) return;
    port = event.ports[0]; port.start?.(); diagnostics.bridgeReady = true;
    send('ready', 'ready');
    for (const item of queued.splice(0)) send(item.kind, item.key, item.name);
  });
  function received(id, type) {
    try {
      if (['first_message', 'quiet', 'impersonate'].includes(type)) return;
      const ctx = current();
      if (!Number.isInteger(id) || id < 0) return;
      const message = ctx?.chat?.[id];
      if (!message || message.is_user || message.is_system || !sourceOf(message).trim()) return;
      const signature = version(message);
      if (known.get(id) === signature) return;
      known.set(id, signature);
      const key = String(++sequence);
      const name = senderName(message, ctx);
      tracked.set(id, { key, name, signature, swipe: swipe(message), done: false });
      while (tracked.size > 64) tracked.delete(tracked.keys().next().value);
      diagnostics.replies++; send('reply', key, name);
      scan();
    } catch (_) { /* never interrupt SillyTavern's event chain */ }
  }
  function scan() {
    try {
      const ctx = current();
      for (const [id, job] of tracked) {
        if (job.done) continue;
        const message = ctx?.chat?.[id];
        if (!message || message.is_user || message.is_system) { tracked.delete(id); continue; }
        const currentSwipe = swipe(message);
        if (currentSwipe !== job.swipe && !(job.swipe === null && currentSwipe === 0)) { tracked.delete(id); continue; }
        const source = sourceOf(message);
        if (!source.trim()) continue;
        const sourceHash = hash(source);
        const extras = [message.extra, currentSwipe == null ? null : message.swipe_info?.[currentSwipe]?.extra];
        const record = extras.map(extra => extra?.verba_current_translation).find(record =>
          record && record.sourceHash === sourceHash && typeof record.translation === 'string' && record.translation.trim()
          && (record.swipeId == null || record.swipeId === currentSwipe)
          && extras.some(extra => extra?.display_text === record.translation));
        if (!record) continue; // No success from a spinner disappearing, generation end, or old display text.
        job.done = true; diagnostics.translations++; send('translation', job.key, job.name);
      }
    } catch (_) { /* observation only */ }
  }
  function hook() {
    const ctx = current(), types = ctx?.eventTypes || ctx?.event_types;
    if (!ctx?.eventSource?.on || !types?.MESSAGE_RECEIVED) return;
    if (context === ctx.eventSource) return;
    // The public event source survives chat changes. Never multiply listeners.
    if (context) return;
    context = ctx.eventSource;
    context.on(types.MESSAGE_RECEIVED, received);
    if (types.CHAT_CHANGED) context.on(types.CHAT_CHANGED, () => resetChat(window.SillyTavern?.getContext?.()?.chat));
    if (types.CHARACTER_MESSAGE_RENDERED) context.on(types.CHARACTER_MESSAGE_RENDERED, scan);
    diagnostics.hooked = true;
  }
  window.__sillyFlightAlertsV1 = {
    diagnostics,
    reconnect(nextToken) {
      try { port?.close(); } catch (_) {}
      token = nextToken; port = null; queued.length = 0; diagnostics.bridgeReady = false;
    },
  };
  hook();
  setInterval(() => { hook(); scan(); }, 1000);
})();
