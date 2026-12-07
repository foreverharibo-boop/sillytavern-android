// App-only picker. History is read on demand; no chat is opened or saved by drawing.
(() => {
  if (window.__sillyFlightRandomCharacterV1) return;
  const host = document.createElement('div');
  host.style.cssText = 'all:initial;position:fixed;width:0;height:0;z-index:2147483647';
  for (const type of ['pointerdown','pointerup','touchstart','touchend','mousedown','mouseup','click']) {
    host.addEventListener(type, event => event.stopPropagation());
  }
  const shadow = host.attachShadow({mode:'open'});
  const style = document.createElement('style');
  style.textContent = `
    :host{all:initial}*{box-sizing:border-box}
    dialog{width:min(380px,calc(100vw - 32px));max-width:none;max-height:85vh;max-height:85dvh;overflow:auto;
      margin:auto;padding:18px;border:1px solid var(--line);border-radius:20px;background:var(--surface);color:var(--ink);
      font:14px/1.5 system-ui,sans-serif;color-scheme:var(--scheme);box-shadow:none}
    dialog::backdrop{background:rgb(0 0 0 / .25)}
    header{display:flex;align-items:center;gap:8px}h2{font-size:18px;flex:1;margin:0}
    button{font:inherit;min-height:44px;border:1px solid var(--line);border-radius:10px;padding:7px 10px;
      color:var(--ink);background:var(--soft);cursor:pointer}
    button:disabled{opacity:.45;cursor:default}button:focus-visible{outline:2px solid var(--ink);outline-offset:2px}
    .close{min-width:44px;padding:0;border:0;background:none;font-size:24px}
    .modes,.actions{display:flex;gap:6px;margin-top:14px}.modes button,.actions button{flex:1;min-width:0}
    .modes button{font-size:12px}.modes [aria-pressed=true]{background:var(--selected);font-weight:700;border-color:var(--ink)}
    .hint,.status,.kind{font-size:11px;color:var(--muted)}.hint{margin:10px 0}.status{min-height:32px;margin:10px 0 0}
    .result{text-align:center;padding:14px 0 6px}.portrait{width:88px;height:110px;object-fit:cover;border-radius:12px;background:var(--soft)}
    .fallback{width:88px;height:110px;display:grid;place-items:center;margin:auto;background:var(--soft);border-radius:12px;font-size:32px}
    .name{font-size:17px;font-weight:650;overflow-wrap:anywhere;margin:10px 0 3px}.primary{background:var(--ink);color:var(--surface)}
    .refresh{display:block;margin:8px 0 0 auto;background:none;border:0;font-size:11px;padding:4px 8px}
    [hidden]{display:none!important}
  `;
  const dialog = document.createElement('dialog');
  dialog.setAttribute('aria-labelledby','random-title');
  dialog.innerHTML = `<header><h2 id="random-title">캐릭터 랜덤 뽑기</h2><button class="close" aria-label="닫기">×</button></header>
    <div class="modes" role="group" aria-label="뽑을 범위"><button data-mode="new" aria-pressed="false">안 해본 캐</button><button data-mode="played" aria-pressed="false">해본 캐</button><button data-mode="all" aria-pressed="true">전체</button></div>
    <p class="hint">현재 저장된 1:1 대화 기준이에요. 대화가 없거나 그리팅만 있으면 ‘안 해본 캐’로 분류해요. 삭제한 대화와 그룹 대화는 제외해요.</p>
    <div class="result" hidden><img class="portrait" alt=""><div class="fallback" hidden aria-hidden="true">♙</div><div class="name"></div><div class="kind"></div></div>
    <p class="status" role="status" aria-live="polite"></p>
    <div class="actions"><button class="draw primary">뽑기</button><button class="open" disabled>채팅 열기</button></div><button class="refresh">목록 다시 확인</button>`;
  shadow.append(style,dialog);
  const $ = selector => shadow.querySelector(selector);
  const modes = [...shadow.querySelectorAll('[data-mode]')];
  let session = null;
  const context = () => window.SillyTavern?.getContext?.();
  const current = run => session === run && dialog.open && !run.abort.signal.aborted;
  function say(text) { $('.status').textContent = text; }
  function cleanup() {
    const run = session; session = null;
    run?.abort.abort(); run?.unsubscribe?.();
    if (run?.focus?.isConnected) run.focus.focus({preventScroll:true});
  }
  function close() { if (dialog.open) dialog.close(); cleanup(); }
  dialog.addEventListener('close',()=>{if(!dialog.open)cleanup();});
  $('.close').addEventListener('click',close);
  dialog.addEventListener('click',event=>{
    if(event.target!==dialog)return;
    const r=dialog.getBoundingClientRect();
    if(event.clientX<r.left||event.clientX>r.right||event.clientY<r.top||event.clientY>r.bottom)close();
  });
  function resetResult() {
    if (session) session.selected = null;
    $('.result').hidden = true; $('.open').disabled = true; $('.draw').textContent = '뽑기';
  }
  function available(run) {
    const avatars = new Set((context()?.characters || []).map(c=>c?.avatar));
    return run.characters.filter(c=>avatars.has(c.avatar) && (run.mode==='all' || run.states.get(c.avatar)===run.mode));
  }
  function ready(run) {
    if (!current(run)) return;
    const count=available(run).length, unknown=[...run.states.values()].filter(x=>x==='unknown').length;
    say(`${count}명 중에서 뽑을 수 있어요.${unknown && run.mode!=='all' ? ` 확인하지 못한 ${unknown}명은 제외했어요. ‘목록 다시 확인’으로 재시도할 수 있어요.` : ''}`);
    $('.draw').disabled = !count;
  }
  async function request(run,path,body) {
    const ctrl = new AbortController(), abort = ()=>ctrl.abort();
    run.abort.signal.addEventListener('abort',abort,{once:true});
    const timeout=setTimeout(abort,15000);
    try {
      if (run.abort.signal.aborted) throw Error('closed');
      const response=await fetch(path,{method:'POST',credentials:'same-origin',headers:context().getRequestHeaders(),body:JSON.stringify(body),signal:ctrl.signal});
      if(!response.ok)throw Error('history unavailable');
      return await response.json();
    } finally {clearTimeout(timeout);run.abort.signal.removeEventListener('abort',abort);}
  }
  function livePlayed(avatar) {
    const ctx=context();
    return !ctx?.groupId && ctx?.characters?.[ctx.characterId]?.avatar===avatar && Array.isArray(ctx.chat) && ctx.chat.length>1;
  }
  async function classify(run,char) {
    if(livePlayed(char.avatar))return 'played';
    const data=await request(run,'/api/characters/chats',{avatar_url:char.avatar});
    if(data?.error) {
      // This endpoint also returns {error:true} for a character without a chat directory.
      // Verify fresh file-size metadata rather than mistaking a failed request for no history.
      const fresh=await request(run,'/api/characters/get',{avatar_url:char.avatar});
      return fresh?.avatar===char.avatar && fresh.chat_size===0 ? 'new' : 'unknown';
    }
    const rows=Array.isArray(data) ? data : data && typeof data==='object' ? Object.values(data) : null;
    if(!rows)return 'unknown';
    const valid=row=>row && Number.isInteger(row.chat_items) && row.chat_items>=0;
    if(rows.some(row=>valid(row)&&row.chat_items>1))return 'played';
    return rows.every(valid) ? 'new' : 'unknown';
  }
  async function scan(run) {
    let index=0, done=0;
    async function worker() {
      while(current(run) && index<run.characters.length) {
        const char=run.characters[index++];let result='unknown';
        try {result=await classify(run,char);} catch (_) { /* Keep unverified characters out of filtered draws. */ }
        if(!current(run))return;
        run.states.set(char.avatar,result);done++;
        if(run.mode!=='all')say(`대화 기록 확인 중 · ${done}/${run.characters.length}`);
      }
    }
    await Promise.all(Array.from({length:Math.min(3,run.characters.length)},worker));
    if(!current(run))return;
    run.complete=true;ready(run);
  }
  function setMode(mode) {
    const run=session;if(!run || run.opening)return;
    run.mode=mode;resetResult();
    for(const button of modes)button.setAttribute('aria-pressed',String(button.dataset.mode===mode));
    if(mode==='all'||run.complete)ready(run);
    else {
      $('.draw').disabled=true;say('대화 기록 확인 중…');
      if(!run.scan)run.scan=scan(run);
    }
  }
  for(const button of modes)button.addEventListener('click',()=>setMode(button.dataset.mode));
  function randomIndex(length) {
    const value=new Uint32Array(1),limit=Math.floor(4294967296/length)*length;
    do {crypto.getRandomValues(value);} while(value[0]>=limit);
    return value[0]%length;
  }
  $('.draw').addEventListener('click',()=>{
    const run=session;if(!run || run.opening || (run.mode!=='all'&&!run.complete))return;
    // A character may have received new messages while this picker was open.
    for(const char of run.characters)if(livePlayed(char.avatar))run.states.set(char.avatar,'played');
    let pool=available(run);if(!pool.length){resetResult();ready(run);return;}
    if(pool.length>1&&run.selected)pool=pool.filter(c=>c.avatar!==run.selected.avatar);
    const selected=pool[randomIndex(pool.length)];run.selected=selected;
    $('.name').textContent=selected.name;
    $('.kind').textContent=run.mode==='all' ? '전체에서 뽑았어요' : run.mode==='new' ? '아직 대화를 시작하지 않은 캐릭터' : '대화한 기록이 있는 캐릭터';
    const img=$('.portrait');img.hidden=false;$('.fallback').hidden=true;
    img.onerror=()=>{img.hidden=true;$('.fallback').hidden=false;};
    img.src='/thumbnail?type=avatar&file='+encodeURIComponent(selected.avatar);
    $('.result').hidden=false;$('.open').disabled=false;$('.draw').textContent='다시 뽑기';ready(run);
  });
  $('.open').addEventListener('click',async()=>{
    const run=session;if(!run?.selected || run.opening)return;
    run.opening=true;$('.open').disabled=true;$('.draw').disabled=true;$('.refresh').disabled=true;
    try {
      const main=await import('/script.js');
      if(!current(run))return;
      if(typeof main.isGenerating!=='function') {
        say('현재 실리태번 버전에서는 안전한 채팅 바로 열기를 지원하지 않아요.');return;
      }
      if(main.isGenerating() || main.isChatSaving) {
        say('답변 생성이나 저장이 끝난 뒤 다시 열어 주세요.');return;
      }
      if(document.querySelector('#send_textarea')?.value?.trim() || document.querySelector('.edit_textarea, .reasoning_edit_textarea')) {
        say('작성하거나 수정 중인 메시지를 먼저 마무리해 주세요.');return;
      }
      const ctx=context(), id=ctx.characters.findIndex(c=>c?.avatar===run.selected.avatar);
      if(id<0){say('이 캐릭터가 목록에서 사라졌어요. 목록을 다시 확인해 주세요.');return;}
      if(typeof ctx.selectCharacterById!=='function'){say('현재 실리태번에서는 채팅 바로 열기를 지원하지 않아요.');return;}
      await ctx.selectCharacterById(id,{switchMenu:false});
      if(!current(run))return;
      const after=context();
      if(!after.groupId && after.characters[after.characterId]?.avatar===run.selected.avatar)close();
      else say('채팅 전환이 완료되지 않았어요. 진행 중인 작업이 끝나면 다시 눌러 주세요.');
    } catch (_) {if(current(run))say('채팅을 열지 못했어요. 잠시 후 다시 눌러 주세요.');}
    finally {
      if(current(run)){run.opening=false;$('.open').disabled=!run.selected;$('.draw').disabled=!available(run).length;$('.refresh').disabled=false;}
    }
  });
  function open() {
    if(dialog.open)return true;
    const ctx=context();
    if(!Array.isArray(ctx?.characters) || typeof ctx.getRequestHeaders!=='function' || !window.__sillyFlightPaletteV1)return false;
    const seen=new Set();
    const characters=ctx.characters.filter(c=>c&&typeof c.avatar==='string'&&c.avatar&&!seen.has(c.avatar)&&seen.add(c.avatar))
      .map(c=>({avatar:c.avatar,name:String(c.name||'이름 없는 캐릭터')}));
    if(!host.isConnected)document.body.append(host);
    session={characters,mode:'all',states:new Map(),complete:false,abort:new AbortController(),focus:document.activeElement,selected:null,opening:false};
    session.unsubscribe=window.__sillyFlightPaletteV1.subscribe(p=>{for(const [k,v] of Object.entries(p))dialog.style.setProperty('--'+k,v);});
    $('.refresh').disabled=false;dialog.showModal();setMode('all');return true;
  }
  $('.refresh').addEventListener('click',()=>{const mode=session?.mode;if(session?.opening)return;close();if(open())setMode(mode||'all');});
  window.__sillyFlightRandomCharacterV1={open,closeIfOpen(){if(!dialog.open)return false;close();return true;}};
})();
