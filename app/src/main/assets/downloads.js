// Run in the configured main-frame origin, with a per-document nativeToken.
(() => {
  if (window !== window.top) return;
  if (window.__sillyFlightDownloadsV1) { window.__sillyFlightDownloadsV1.reconnect(nativeToken); return; }
  const MAX = 64 * 1024 * 1024, CHUNK = 48 * 1024;
  let token = nativeToken, port = null, busy = false, sequence = 0, touchedImage = null, menuImage = null;
  const pending = new Map();
  function dismissNotice() {
    const box = document.getElementById('__flight_download_notice');
    if (box) { clearTimeout(box.timer); box.unsubscribe?.(); box.remove(); }
  }
  function notify(text) {
    let box = document.getElementById('__flight_download_notice');
    if (!box) { box = document.createElement('div'); box.id = '__flight_download_notice'; document.body.append(box); }
    box.textContent = text;
    box.style.cssText = 'position:fixed;z-index:2147483647;bottom:28px;left:50%;transform:translateX(-50%);max-width:85vw;padding:12px 18px;border:1px solid;border-radius:14px;font:14px/1.5 system-ui;pointer-events:none';
    box.unsubscribe?.();
    box.unsubscribe = window.__sillyFlightPaletteV1.subscribe(palette => {
      box.style.backgroundColor = palette.surface; box.style.color = palette.ink; box.style.borderColor = palette.line;
    });
    clearTimeout(box.timer); box.timer = setTimeout(dismissNotice, 6000);
  }
  function request(kind, values) {
    return new Promise((resolve, reject) => {
      if (!port) { reject(Error('앱 저장 기능 연결을 기다린 뒤 다시 눌러 주세요.')); return; }
      const req = String(++sequence);
      const timer = setTimeout(() => { pending.delete(req); reject(Error('저장 준비 시간이 초과되었습니다. 다시 눌러 주세요.')); }, 60000);
      pending.set(req, {resolve,reject,timer});
      try { port.postMessage(JSON.stringify({v:1,token,req,kind,...values})); }
      catch (_) { clearTimeout(timer); pending.delete(req); reject(Error('저장 연결이 끊겼습니다. 다시 눌러 주세요.')); }
    });
  }
  window.addEventListener('message', event => {
    if (event.data !== token || !event.ports?.[0] || port) return;
    port = event.ports[0];
    port.onmessage = event => {
      let reply; try { reply = JSON.parse(event.data); } catch (_) { return; }
      const item = pending.get(reply.req); if (!item) return;
      pending.delete(reply.req); clearTimeout(item.timer);
      if (reply.ok) item.resolve(); else item.reject(Error(reply.error || '파일을 저장하지 못했습니다.'));
    };
    port.start?.();
  });
  function allowed(url) {
    try { const u = new URL(url, location.href); return ['http:','https:','blob:','data:'].includes(u.protocol) && !u.username && !u.password; }
    catch (_) { return false; }
  }
  function dispositionName(value) {
    const utf = /filename\*\s*=\s*UTF-8''([^;]+)/i.exec(value || '');
    if (utf) { try { return decodeURIComponent(utf[1].trim()); } catch (_) {} }
    return /filename\s*=\s*"([^"]+)"/i.exec(value || '')?.[1] || /filename\s*=\s*([^;]+)/i.exec(value || '')?.[1]?.trim() || '';
  }
  async function readResponse(response) {
    if (!response.ok) throw Error(`파일을 불러오지 못했습니다 (${response.status}).`);
    if (Number(response.headers.get('content-length')) > MAX) throw Error('64MB 이하 파일만 저장할 수 있습니다.');
    const reader = response.body?.getReader();
    if (!reader) { const blob = await response.blob(); if (blob.size > MAX) throw Error('64MB 이하 파일만 저장할 수 있습니다.'); return blob; }
    const parts = []; let size = 0;
    try {
      while (true) { const {done,value} = await reader.read(); if (done) break; size += value.byteLength; if (size > MAX) throw Error('64MB 이하 파일만 저장할 수 있습니다.'); parts.push(value); }
    } catch (error) { await reader.cancel().catch(() => {}); throw error; }
    return new Blob(parts, {type:response.headers.get('content-type') || 'application/octet-stream'});
  }
  async function save(url, name = '', imageOnly = false) {
    if (busy) { notify('앞의 파일을 준비하고 있습니다. 잠깐만 기다려 주세요.'); return; }
    if (!allowed(url)) { notify('이 이미지 주소는 저장할 수 없습니다.'); return; }
    busy = true;
    const id = crypto.randomUUID ? crypto.randomUUID() : `file-${Date.now()}-${++sequence}`;
    try {
      // Start fetching synchronously: callers may revoke a blob URL right after anchor.click().
      const responsePromise = fetch(url, {credentials:'same-origin'});
      notify('파일을 준비하고 있습니다…');
      const response = await responsePromise;
      const blob = await readResponse(response);
      if (!blob.size) throw Error('빈 파일이므로 저장하지 않았습니다.');
      if (imageOnly && !blob.type.startsWith('image/')) throw Error('이미지 대신 다른 응답을 받았습니다. 로그인 상태를 확인해 주세요.');
      let fallback = '';
      if (/^https?:/i.test(url)) { try { fallback = decodeURIComponent(new URL(url, location.href).pathname.split('/').pop()); } catch (_) {} }
      await request('begin', {id,size:blob.size,name:name || dispositionName(response.headers.get('content-disposition')) || fallback,mime:blob.type});
      let seq = 0;
      for (let offset=0; offset<blob.size; offset+=CHUNK) {
        const bytes = new Uint8Array(await blob.slice(offset,offset+CHUNK).arrayBuffer());
        let binary = ''; for (let i=0; i<bytes.length; i+=8192) binary += String.fromCharCode(...bytes.subarray(i,i+8192));
        await request('chunk', {id,seq:seq++,data:btoa(binary)});
      }
      await request('end', {id});
      dismissNotice();
    } catch (error) {
      try { port?.postMessage(JSON.stringify({v:1,token,req:'cancel',kind:'cancel',id})); } catch (_) {}
      notify(error instanceof TypeError ? '파일을 가져오지 못했습니다. 연결이나 외부 사이트의 다운로드 제한을 확인해 주세요.' : error.message);
    } finally { busy = false; }
  }
  function isDownload(anchor) { return anchor instanceof HTMLAnchorElement && anchor.hasAttribute('download') && allowed(anchor.href); }
  // ST also clicks detached anchors, which never reach document listeners.
  const nativeClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function() {
    if (isDownload(this)) { void save(this.href,this.download); return; }
    return nativeClick.call(this);
  };
  document.addEventListener('click', event => {
    const anchor = event.target.closest?.('a[download]');
    if (isDownload(anchor)) { event.preventDefault(); void save(anchor.href,anchor.download); }
  });
  function imageMenu(url) {
    const source = url || touchedImage?.currentSrc || touchedImage?.src;
    if (!source || !allowed(source)) return false;
    menuImage = source;
    request('image', {}).catch(error => notify(error.message));
    return true;
  }
  document.addEventListener('pointerdown', event => { touchedImage = event.target.closest?.('img') || null; }, true);
  document.addEventListener('contextmenu', event => {
    const img = event.target.closest?.('img');
    if (img && imageMenu(img.currentSrc || img.src)) event.preventDefault();
  });
  window.__sillyFlightDownloadsV1 = {
    save, imageMenu,
    saveSelected() { if (menuImage) void save(menuImage, '', true); },
    reconnect(next) {
      port?.close(); port = null; token = next;
      for (const item of pending.values()) { clearTimeout(item.timer); item.reject(Error('페이지 연결이 변경되었습니다. 다시 눌러 주세요.')); } pending.clear();
    }
  };
})();
