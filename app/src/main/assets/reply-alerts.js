// Invoked by native code as (function(nativeToken) { ... })(token).
// Records checked against Verba 0.6.151, Veereubaa 0.6.121 and Ginrba Lab 0.5.133.
(() => {
  if (window !== window.top) return;
  const existing = window.__sillyFlightAlertsV1;
  if (existing) { existing.reconnect(nativeToken); return; }
  let token = nativeToken, port = null, context = null, chat = null, sequence = 0;
  const tracked = new Map(), known = new Map(), queued = [];
  const simulationSeen = new Set();
  let swipeStopped = false;
  const simulationOperations = new Set(['new', 'regenerate', 'continue', 'directed-continue', 'rp', 'part-regenerate', 'revision', 'multi-send']);
  const translationKeys = ['verba_current_translation', 'verba_deep_current_translation'];
  const diagnostics = { hooked: false, bridgeReady: false, replies: 0, translations: 0, swipes: 0, simulations: 0, adapter: 'verba-record-v2', translationKeys };
  function sourceOf(message) {
    const id = message?.swipe_id;
    if (id !== undefined && id !== null && id !== '' && Array.isArray(message?.swipes)) {
      const index = Number(id);
      if (!Number.isInteger(index) || index < 0 || index >= message.swipes.length) return '';
      const raw = message.swipes[index];
      // Non-streaming ST emits MESSAGE_RECEIVED before filling the new swipe slot.
      if (raw == null) return String(message.mes || '');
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
  // Keep source references for duplicate detection; opening a chat must not hash its entire history.
  function version(message) { return { swipe: swipe(message), source: sourceOf(message) }; }
  function resetChat(next) {
    chat = next; tracked.clear(); known.clear(); swipeStopped = false;
    // A completed multi-send result belongs to its captured sender, even after a chat switch.
    for (let i = queued.length - 1; i >= 0; i--) if (queued[i].kind !== 'simulation') queued.splice(i, 1);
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
  function avatarSource(message, ctx, id) {
    try {
      // Use the rendered speaker in group chats, not the currently selected card.
      const image = document.querySelector(`.mes[mesid="${id}"] .avatar img`);
      if (image?.getAttribute('src')) return image.currentSrc || image.src;
      if (typeof message.force_avatar === 'string' && message.force_avatar) return message.force_avatar;
      let file = message.original_avatar;
      if (!file) {
        const speakers = (ctx.characters || []).filter(card => card.name === message.name);
        if (speakers.length === 1) file = speakers[0].avatar;
        else if (!ctx.groupId && !ctx.group_id) file = ctx.characters?.[ctx.characterId]?.avatar;
      }
      if (!file || file === 'none') return '';
      return typeof ctx.getThumbnailUrl === 'function'
        ? ctx.getThumbnailUrl('avatar', file)
        : `/thumbnail?type=avatar&file=${encodeURIComponent(file)}`;
    } catch (_) { return ''; }
  }
  function avatarThumbnail(source) {
    if (!source) return null;
    try {
      const url = new URL(source, location.href);
      if (url.origin !== location.origin || !['http:', 'https:'].includes(url.protocol)) return null;
      return new Promise(resolve => {
        const image = new Image();
        let settled = false;
        const finish = value => {
          if (settled) return;
          settled = true; clearTimeout(timer); image.onload = image.onerror = null;
          resolve(value);
        };
        const timer = setTimeout(() => { finish(''); image.src = ''; }, 800);
        image.onload = () => {
          try {
            const canvas = document.createElement('canvas'); canvas.width = canvas.height = 96;
            const draw = canvas.getContext('2d');
            if (!draw || !image.naturalWidth || !image.naturalHeight) { finish(''); return; }
            const side = Math.min(image.naturalWidth, image.naturalHeight);
            draw.drawImage(image, (image.naturalWidth-side)/2, (image.naturalHeight-side)/2, side, side, 0, 0, 96, 96);
            const data = canvas.toDataURL('image/png');
            finish(data.length <= 100000 ? data : '');
          } catch (_) { finish(''); }
        };
        image.onerror = () => finish('');
        image.src = url.href;
      });
    } catch (_) { return null; }
  }
  function sendJob(kind, id, job) {
    // Retain the avatar only until both notifications have been delivered.
    const finish = () => {
      if (kind === 'translation' && tracked.get(id) === job) tracked.delete(id);
    };
    if (!job.avatar) { send(kind, job.key, job.name); finish(); return; }
    const currentToken = token;
    job.avatar.then(avatar => {
      if (token !== currentToken || tracked.get(id) !== job || window.SillyTavern?.getContext?.()?.chat !== chat) return;
      send(kind, job.key, job.name, avatar);
      finish();
    });
  }
  function send(kind, key, name, avatar) {
    const item = { v: 1, token, kind, key };
    if (name) item.name = name;
    if (avatar) item.avatar = avatar;
    if (port) { try { port.postMessage(JSON.stringify(item)); } catch (_) { /* no replay on return */ } }
    else { queued.push(item); if (queued.length > 32) queued.shift(); }
  }
  window.addEventListener('message', event => {
    if (event.data !== token || !event.ports?.[0] || port) return;
    port = event.ports[0]; port.start?.(); diagnostics.bridgeReady = true;
    send('ready', 'ready');
    for (const item of queued.splice(0)) send(item.kind, item.key, item.name, item.avatar);
  });
  window.addEventListener('simulation-manager:response-completed', event => {
    try {
      const data = event.detail;
      if (data?.version !== 1 || data.source !== 'SimulationManager-Haribo'
        || typeof data.id !== 'string' || !/^[a-zA-Z0-9_-]{1,80}$/.test(data.id)
        || !simulationOperations.has(data.operation) || simulationSeen.has(data.id)) return;
      simulationSeen.add(data.id);
      while (simulationSeen.size > 512) simulationSeen.delete(simulationSeen.values().next().value);
      const name = senderName({ name: data.name }, {});
      let source = '';
      if (typeof data.avatar === 'string' && data.avatar && data.avatar !== 'none') {
        source = data.avatarKind === 'file'
          ? `/thumbnail?type=avatar&file=${encodeURIComponent(data.avatar)}` : data.avatar;
      }
      const key = String(++sequence), currentToken = token;
      const portrait = avatarThumbnail(source);
      diagnostics.simulations++;
      // Do not consult current chat/tracked here: multi-send may already be in another room.
      if (portrait) portrait.then(avatar => {
        if (token === currentToken) send('simulation', key, name, avatar);
      });
      else send('simulation', key, name);
    } catch (_) { /* observation only */ }
  });
  function received(id, type) {
    try {
      if (['first_message', 'quiet', 'impersonate'].includes(type)) return;
      if (type === 'swipe' && swipeStopped) return;
      const ctx = current();
      if (!Number.isInteger(id) || id < 0) return;
      const message = ctx?.chat?.[id];
      if (!message || message.is_user || message.is_system || !sourceOf(message).trim()) return;
      const signature = version(message);
      const previous = known.get(id);
      if (previous?.swipe === signature.swipe && previous.source === signature.source) return;
      known.set(id, signature);
      const key = String(++sequence);
      const name = senderName(message, ctx);
      const job = { key, name, signature, swipe: swipe(message), done: false,
        avatar: avatarThumbnail(avatarSource(message, ctx, id)) };
      tracked.set(id, job);
      while (tracked.size > 64) tracked.delete(tracked.keys().next().value);
      const kind = type === 'swipe' ? 'swipe' : 'reply';
      if (kind === 'swipe') diagnostics.swipes++; else diagnostics.replies++;
      sendJob(kind, id, job);
      scan(id);
    } catch (_) { /* never interrupt SillyTavern's event chain */ }
  }
  function scan(onlyId) {
    try {
      if (!tracked.size) return;
      const ctx = current();
      const jobs = Number.isInteger(onlyId) ? [[onlyId, tracked.get(onlyId)]] : tracked;
      for (const [id, job] of jobs) {
        if (!job || job.done) continue;
        const message = ctx?.chat?.[id];
        if (!message || message.is_user || message.is_system) { tracked.delete(id); continue; }
        const currentSwipe = swipe(message);
        if (currentSwipe !== job.swipe && !(job.swipe === null && currentSwipe === 0)) { tracked.delete(id); continue; }
        const extras = [message.extra, currentSwipe == null ? null : message.swipe_info?.[currentSwipe]?.extra];
        // Most pending replies have no applied translation. Do not read/hash their
        // bodies on every timer tick. Preserve polling for translators without events.
        let source;
        const record = extras.flatMap(extra => translationKeys.map(key => extra?.[key])).find(record => {
          if (!record || typeof record.translation !== 'string' || !record.translation.trim()
            || (record.swipeId != null && record.swipeId !== currentSwipe)
            || !extras.some(extra => extra?.display_text === record.translation)) return false;
          source ??= sourceOf(message);
          if (!source.trim()) return false;
          if (job.hashSource !== source) {
            job.hashSource = source;
            job.sourceHash = hash(source);
          }
          return record.sourceHash === job.sourceHash;
        });
        if (!record) continue; // No success from a spinner disappearing, generation end, or old display text.
        job.done = true; diagnostics.translations++; sendJob('translation', id, job);
      }
    } catch (_) { /* observation only */ }
  }
  function hook() {
    if (context) return;
    const ctx = current(), types = ctx?.eventTypes || ctx?.event_types;
    if (!ctx?.eventSource?.on || !types?.MESSAGE_RECEIVED) return;
    if (context === ctx.eventSource) return;
    // The public event source survives chat changes. Never multiply listeners.
    if (context) return;
    context = ctx.eventSource;
    context.on(types.MESSAGE_RECEIVED, received);
    if (types.GENERATION_STARTED) context.on(types.GENERATION_STARTED, (_type, _options, dryRun) => {
      if (!dryRun) swipeStopped = false;
    });
    if (types.GENERATION_STOPPED) context.on(types.GENERATION_STOPPED, () => { swipeStopped = true; });
    if (types.CHAT_CHANGED) context.on(types.CHAT_CHANGED, () => resetChat(window.SillyTavern?.getContext?.()?.chat));
    if (types.CHARACTER_MESSAGE_RENDERED) context.on(types.CHARACTER_MESSAGE_RENDERED, id => scan(id));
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
