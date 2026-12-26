(() => {
  if (window.__sillyFlightSelectPopupV1 || typeof HTMLDialogElement === 'undefined' || !HTMLDialogElement.prototype.showModal) return;
  window.__sillyFlightSelectPopupV1 = true;
  let active = null, pointer = null, suppressClick = null;
  const host = document.createElement('div');
  host.style.cssText = 'all:initial;position:fixed;width:0;height:0;z-index:2147483647';
  // The picker lives outside the page's drawer. Contain its gestures so
  // SillyTavern's outside-click handlers cannot close the editor underneath.
  // Bubble only: document capture listeners (including the keyboard guard)
  // still see direct input, and selection input/change events stay unchanged.
  for (const type of ['pointerdown', 'pointerup', 'touchstart', 'touchend', 'mousedown', 'mouseup', 'click']) {
    host.addEventListener(type, event => event.stopPropagation());
  }
  const shadow = host.attachShadow({ mode: 'open' });
  const style = document.createElement('style');
  style.textContent = `
    :host{all:initial}
    *{box-sizing:border-box}
    dialog{padding:0;border:1px solid var(--line);border-radius:22px;width:min(440px,calc(100vw - 32px));max-width:none;
      max-height:68vh;max-height:68dvh;margin:auto;overflow:hidden;background:var(--surface);color:var(--ink);
      box-shadow:0 20px 70px #0004;font:14px/1.55 system-ui,-apple-system,'Noto Sans KR',sans-serif;color-scheme:var(--scheme)}
    dialog::backdrop{background:rgb(0 0 0 / .25);backdrop-filter:blur(3px)}
    .panel{display:flex;flex-direction:column;max-height:68vh;max-height:68dvh;padding:20px 12px 12px}
    header{display:flex;gap:12px;align-items:center;padding:0 8px 14px;flex-shrink:0}
    .titles{min-width:0;flex:1}.eyebrow{font-size:10px;letter-spacing:.14em;color:var(--muted);font-weight:600}
    h2{font-size:17px;line-height:1.4;margin:3px 0 0;font-weight:650;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
    button,input{font:inherit}button{cursor:pointer;-webkit-tap-highlight-color:transparent}
    .close{border:0;background:var(--soft);color:var(--muted);width:32px;height:32px;border-radius:50%;padding:0;font-size:23px;line-height:1}
    .search{margin:0 8px 10px;position:relative;flex-shrink:0}.search[hidden]{display:none}
    input{display:block;width:100%;height:40px;border:1px solid var(--line);border-radius:11px;background:var(--soft);color:var(--ink);padding:0 12px;font-size:14px;outline:none}
    input::placeholder{color:var(--muted)}input:focus{border-color:var(--accent)}
    .list{overflow-y:auto;overscroll-behavior:contain;min-height:0;padding:2px 4px;scrollbar-width:thin;scrollbar-color:var(--line) transparent}
    .option{display:flex;gap:12px;align-items:center;width:100%;text-align:start;min-height:46px;margin:2px 0;padding:11px 12px;
      border:0;border-radius:12px;background:transparent;color:var(--ink);line-height:1.5;white-space:normal;overflow-wrap:anywhere}
    .option:hover{background:var(--soft)}.option[aria-selected=true]{background:var(--selected);font-weight:600}
    .label{flex:1;min-width:0}.check{width:18px;flex-shrink:0;color:var(--accent);font-size:15px;text-align:center}
    .option:disabled{opacity:.4;cursor:default}.option:focus-visible,.close:focus-visible{outline:2px solid var(--accent);outline-offset:-2px}
    .group{font-size:11px;letter-spacing:.03em;font-weight:600;color:var(--muted);padding:13px 12px 5px}
    .empty{padding:26px 12px;text-align:center;color:var(--muted);font-size:13px}
    @media(max-height:450px){dialog,.panel{max-height:88vh;max-height:88dvh}.panel{padding-top:12px}header{padding-bottom:8px}}
  `;
  const dialog = document.createElement('dialog');
  dialog.setAttribute('aria-labelledby', 'title');
  dialog.innerHTML = '<div class="panel"><header><div class="titles"><div class="eyebrow">SELECT</div><h2 id="title"></h2></div><button type="button" class="close" aria-label="닫기">×</button></header><div class="search"><input type="search" placeholder="목록에서 찾기" aria-label="선택 목록 검색" autocomplete="off"></div><div class="list" role="listbox" aria-label="선택 목록"></div></div>';
  shadow.append(style, dialog);
  const title = shadow.querySelector('h2'), searchBox = shadow.querySelector('.search'), search = shadow.querySelector('input'), list = shadow.querySelector('.list');
  const clean = value => String(value || '').replace(/\s+/g, ' ').trim();
  function eligible(target) {
    const select = target instanceof Element ? target.closest('select') : null;
    if (!select || select.multiple || select.size > 1 || select.disabled || select.matches(':disabled')
      || select.classList.contains('select2-hidden-accessible') || select.getAttribute('aria-hidden') === 'true') return null;
    const rect = select.getBoundingClientRect();
    return rect.width > 2 && rect.height > 2 ? select : null;
  }
  function disabled(option) { return option.disabled || (option.parentElement?.tagName === 'OPTGROUP' && option.parentElement.disabled); }
  function colors(values) {
    for (const [key,value] of Object.entries(values)) dialog.style.setProperty('--'+key,value);
  }
  function cancelRender(state) {
    if (!state) return;
    clearTimeout(state.renderTimer);
    cancelAnimationFrame(state.mutationFrame);
    state.mutationFrame = 0;
    state.renderTimer = null;
    state.renderRevision++;
  }
  function cleanup() {
    cancelRender(active);
    list.removeAttribute('aria-busy');
    const previous=active;active=null;previous?.observer.disconnect();previous?.unsubscribe();
    // Row click listeners close over the original options and their settings panel.
    if (previous) {
      previous.rows.clear();
      list.replaceChildren();
      search.value = '';
      title.textContent = '';
    }
    if(previous?.select.isConnected)previous.select.focus({preventScroll:true});
  }
  function close() { if (dialog.open) dialog.close(); cleanup(); }
  function choose(option) {
    const select = active?.select;
    if (!select?.isConnected || select.disabled || select.matches(':disabled') || disabled(option)) { close(); return; }
    const index = Array.from(select.options).indexOf(option);
    if (index < 0) { render(); return; }
    const changed = select.selectedIndex !== index;
    select.selectedIndex = index;
    close();
    if (changed) {
      select.dispatchEvent(new Event('input', {bubbles:true}));
      select.dispatchEvent(new Event('change', {bubbles:true}));
    }
  }
  function render(focusSelection = false) {
    if (!active) return;
    const state = active;
    cancelRender(state);
    const revision = state.renderRevision;
    const filter = search.value.trim().toLocaleLowerCase();
    const options = Array.from(state.select.options);
    const liveOptions = new Set(options);
    for (const option of state.rows.keys()) if (!liveOptions.has(option)) state.rows.delete(option);
    list.replaceChildren();
    list.setAttribute('aria-busy', 'true');
    let cursor = 0, count = 0, lastGroup = null, selectedRow = null, firstRow = null;
    // Yield between chunks so a large lorebook/model menu can paint and accept a
    // search/close tap. A new search, mutation or close cancels the old chunks.
    function appendChunk() {
      if (active !== state || revision !== state.renderRevision) return;
      const fragment = document.createDocumentFragment();
      const end = Math.min(cursor + 80, options.length);
      for (; cursor < end; cursor++) {
        const option = options[cursor];
        if (option.hidden || option.parentElement?.hidden) continue;
        const label = option.label || option.textContent || '';
        if (filter && !label.toLocaleLowerCase().includes(filter)) continue;
        const group = option.parentElement?.tagName === 'OPTGROUP' ? option.parentElement : null;
        if (group && group !== lastGroup) {
          const heading = document.createElement('div');heading.className='group';heading.textContent=group.label;fragment.append(heading);
        }
        lastGroup = group;
        let row = state.rows.get(option);
        if (!row) {
          row=document.createElement('button');row.type='button';row.className='option';row.setAttribute('role','option');
          const text=document.createElement('span');text.className='label';
          const check=document.createElement('span');check.className='check';check.setAttribute('aria-hidden','true');
          row.append(text,check);row.addEventListener('click',()=>choose(option));state.rows.set(option,row);
        }
        row.setAttribute('aria-selected',String(option.selected));row.disabled=disabled(option);
        if(row.firstChild.textContent!==label)row.firstChild.textContent=label;
        const check=option.selected?'✓':'';
        if(row.lastChild.textContent!==check)row.lastChild.textContent=check;
        if(!row.disabled){firstRow??=row;if(option.selected)selectedRow=row;}
        fragment.append(row);count++;
      }
      list.append(fragment);
      if (cursor < options.length) {
        state.renderTimer = setTimeout(appendChunk, 0);
      } else {
        list.removeAttribute('aria-busy');
        if (!count) { const empty=document.createElement('div');empty.className='empty';empty.textContent='일치하는 항목이 없어요';list.append(empty); }
        const selected = selectedRow || firstRow;
        if (focusSelection && dialog.open && !state.interacted && selected) {
          selected.focus({preventScroll:true});selected.scrollIntoView({block:'nearest'});
        }
      }
    }
    appendChunk();
  }
  function scheduleRender() {
    if (!active || active.mutationFrame) return;
    const state = active;
    state.mutationFrame = requestAnimationFrame(() => {
      state.mutationFrame = 0;
      if (active === state) render();
    });
  }
  function open(select) {
    if (active?.select === select && dialog.open) return;
    close();
    if (!host.isConnected) document.body.append(host);
    const observer=new MutationObserver(scheduleRender);
    active={select,observer,rows:new Map(),renderRevision:0,renderTimer:null,mutationFrame:0,interacted:false};
    active.unsubscribe=window.__sillyFlightPaletteV1.subscribe(colors);
    title.textContent=clean(select.getAttribute('aria-label') || select.labels?.[0]?.textContent || select.title).slice(0,80) || '항목 선택';
    search.value='';searchBox.hidden=select.options.length < 9;
    render(true);dialog.showModal();
    observer.observe(select,{subtree:true,childList:true,characterData:true,attributes:true,attributeFilter:['disabled','hidden','label','value','selected']});
    const selected=list.querySelector('[aria-selected="true"]:not(:disabled)') || list.querySelector('.option:not(:disabled)');
    if(selected){selected.focus({preventScroll:true});selected.scrollIntoView({block:'nearest'});}
  }
  dialog.addEventListener('close',()=>{if(!dialog.open)cleanup();});
  shadow.querySelector('.close').addEventListener('click',close);
  dialog.addEventListener('click',event=>{if(event.target===dialog){const r=dialog.getBoundingClientRect();if(event.clientX<r.left||event.clientX>r.right||event.clientY<r.top||event.clientY>r.bottom)close();}});
  search.addEventListener('input',()=>{if(active)active.interacted=true;render();});
  for (const type of ['pointerdown','keydown','wheel']) shadow.addEventListener(type,()=>{if(active)active.interacted=true;},{capture:true,passive:true});
  list.addEventListener('keydown',event=>{
    const rows=Array.from(list.querySelectorAll('.option:not(:disabled)')), index=rows.indexOf(shadow.activeElement);
    let next;
    if(event.key==='ArrowDown')next=Math.min(index+1,rows.length-1);
    else if(event.key==='ArrowUp')next=Math.max(index-1,0);
    else if(event.key==='Home')next=0;
    else if(event.key==='End')next=rows.length-1;
    if(next!==undefined&&rows[next]){event.preventDefault();rows[next].focus();}
  });
  document.addEventListener('pointerdown',event=>{
    const select=eligible(event.target);if(!select||event.button!==0||!event.isPrimary)return;
    pointer={select,id:event.pointerId,x:event.clientX,y:event.clientY,moved:false};event.preventDefault();
  },true);
  document.addEventListener('pointermove',event=>{if(pointer?.id===event.pointerId && Math.hypot(event.clientX-pointer.x,event.clientY-pointer.y)>10)pointer.moved=true;},true);
  function suppressDragClick(select) {
    const guard = {select, until:Date.now()+500};
    suppressClick = guard;
    setTimeout(() => { if (suppressClick === guard) suppressClick = null; }, 500);
  }
  document.addEventListener('pointercancel',()=>{if(pointer)suppressDragClick(pointer.select);pointer=null;},true);
  document.addEventListener('pointerup',event=>{
    const press=pointer;pointer=null;
    if(!press||press.id!==event.pointerId)return;
    if(press.moved){suppressDragClick(press.select);return;}
    if(eligible(event.target)!==press.select)return;
    // Open on click, after pointerup: opening here retargets the touch-generated
    // click to the new dialog backdrop and would immediately close it.
  },true);
  document.addEventListener('click',event=>{const select=eligible(event.target);if(select){event.preventDefault();if(suppressClick?.select===select&&Date.now()<suppressClick.until)return;open(select);}},true);
  window.__sillyFlightSelectPopupV1 = {closeIfOpen(){if(!dialog.open)return false;close();return true;}};
  document.addEventListener('keydown',event=>{
    const select=eligible(event.target);if(select&&[' ','Enter','ArrowDown','ArrowUp'].includes(event.key)){event.preventDefault();open(select);}
  },true);
})();
