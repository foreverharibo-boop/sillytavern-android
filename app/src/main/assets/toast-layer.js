// App-only compatibility for SillyTavern's shared toastr container.
// Keep the original toast nodes/listeners; never replace toastr or dialog APIs.
(() => {
  if (window !== window.top || window.__sillyFlightToastLayerV1 || !document.body) return;
  window.__sillyFlightToastLayerV1 = true;
  const dialogs = new Set();
  const selector = 'dialog, #toast-container';
  const layer = document.createElement('div');
  layer.id = 'silly-flight-toast-layer';
  const popovers = typeof layer.showPopover === 'function';
  if (popovers) layer.setAttribute('popover', 'manual');
  // Only this private wrapper is reset. Toast classes, placement and theme stay intact.
  layer.style.cssText = 'position:fixed;inset:0;width:auto;height:auto;max-width:none;max-height:none;margin:0;padding:0;border:0;background:transparent;overflow:visible;pointer-events:none;z-index:2147483647';
  const style = document.createElement('style');
  style.textContent = '#silly-flight-toast-layer::backdrop{background:transparent;pointer-events:none}' +
    '#silly-flight-toast-layer>#toast-container{pointer-events:none}' +
    '#silly-flight-toast-layer>#toast-container>*{pointer-events:auto}';
  document.head.append(style);
  let previousContainer = null;
  const isModal = dialog => dialog.isConnected && dialog.matches('dialog:modal');
  function remember(dialog) {
    if (isModal(dialog)) dialogs.add(dialog);
  }
  document.querySelectorAll('dialog[open]').forEach(remember);
  // Installation can finish after the user has already opened nested popups.
  const focusedDialog = document.activeElement?.closest('dialog:modal');
  if (focusedDialog) { dialogs.delete(focusedDialog); remember(focusedDialog); }

  function hide() {
    if (popovers && layer.matches(':popover-open')) layer.hidePopover();
  }
  function sync(promote = false) {
    for (const dialog of dialogs) if (!isModal(dialog)) dialogs.delete(dialog);
    let container = document.getElementById('toast-container');
    // A removed popup can still own live notifications. Rescue those only;
    // never resurrect a toast container explicitly emptied/removed by toastr.
    if (!container && previousContainer?.parentElement &&
        !previousContainer.isConnected && previousContainer.childElementCount) container = previousContainer;
    previousContainer = container;
    if (!container?.childElementCount) { hide(); layer.remove(); return; }
    const owner = [...dialogs].at(-1);
    // Outside a modal, leave normal page positioning to SillyTavern.
    if (!owner) {
      hide();
      if (layer.contains(container) || !container.isConnected) document.body.append(container);
      layer.remove();
      return;
    }
    if (layer.parentElement !== owner) {
      hide();
      owner.append(layer);
      promote = true;
    }
    if (container.parentElement !== layer) layer.append(container);
    // The DOM owner keeps close/reload buttons interactive while the popover
    // escapes the modal's transform, clipping and backdrop in the compositor.
    if (popovers) {
      if (promote) hide();
      if (!layer.matches(':popover-open')) layer.showPopover();
    }
  }

  const observer = new MutationObserver(records => {
    let changed = false, promote = false;
    for (const record of records) {
      if (record.type === 'attributes') {
        if (record.target.tagName !== 'DIALOG') continue;
        dialogs.delete(record.target);
        remember(record.target);
        changed = true;
        promote = true;
        continue;
      }
      if (record.target === previousContainer) changed = true;
      for (const node of [...record.addedNodes, ...record.removedNodes]) {
        if (node.nodeType !== Node.ELEMENT_NODE) continue;
        const relevant = node.matches(selector) ? [node] : [];
        relevant.push(...node.querySelectorAll(selector));
        for (const item of relevant) {
          if (item.tagName === 'DIALOG') { remember(item); promote = true; }
          changed = true;
        }
      }
    }
    // Ignore text streaming, toast countdowns and unrelated page mutations.
    if (changed) sync(promote);
  });
  observer.observe(document.body, { childList: true, subtree: true, attributes: true, attributeFilter: ['open'] });
  sync();
})();
