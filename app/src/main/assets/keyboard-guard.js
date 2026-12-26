// Keep soft-keyboard focus tied to direct, trusted activation of an editable field.
// Never change values/readOnly or cancel text selection, composition, or pointer defaults.
(() => {
  if (window !== window.top || window.__sillyFlightKeyboardV1) return;
  const originalFocus = HTMLElement.prototype.focus;
  let allowed = null;
  let busyUntil = 0;
  const markBusy = () => { busyUntil = performance.now() + 200; };
  for (const type of ['scroll', 'pointermove', 'input'])
    document.addEventListener(type, markBusy, {capture:true, passive:true});
  let dismissRequested = false;
  function editor(node) {
    if (!(node instanceof Element)) return null;
    const element = node.closest('input,textarea,[contenteditable]');
    if (!element || element.disabled || element.readOnly || element.closest('[inert]')) return null;
    if (element instanceof HTMLInputElement) {
      return ['text', 'search', 'email', 'url', 'tel', 'password', 'number'].includes(element.type) ? element : null;
    }
    if (element instanceof HTMLTextAreaElement) return element;
    return element.isContentEditable ? element : null;
  }
  function target(event) {
    const path = event.composedPath?.() || [event.target];
    for (const node of path) {
      const found = editor(node);
      if (found) return found;
      if (node instanceof HTMLLabelElement) return editor(node.control);
    }
    return null;
  }
  function reset() {
    dismissRequested = true;
    allowed = null;
    const active = document.activeElement;
    if (editor(active)) active.blur();
  }
  function activate(event) {
    if (!event.isTrusted) return;
    const next = target(event);
    // A toolbar/send/menu click is not permission for its handler to open an editor.
    if (!next) { reset(); return; }
    dismissRequested = false;
    allowed = next;
  }
  document.addEventListener('pointerdown', event => {
    markBusy();
    // A drag may start outside the editor. Do not blur/reflow the page before
    // the browser knows whether this is a click or a scrolling gesture.
    if (target(event)) activate(event);
  }, true);
  // Also covers accessibility click activation and browser label activation.
  document.addEventListener('click', activate, true);
  document.addEventListener('focusin', event => {
    const field = editor(event.target);
    if (field && field !== allowed) field.blur();
  }, true);
  document.addEventListener('focusout', event => {
    if (event.target === allowed) allowed = null;
  }, true);
  document.addEventListener('keydown', event => {
    // An explicit physical keyboard navigation/edit action is user intent too.
    if (!event.isTrusted) return;
    if (event.key === 'Escape') reset();
    if (event.key === 'Tab') {
      const once = e => {
        dismissRequested = false;
        allowed = editor(e.target);
        document.removeEventListener('focus', once, true);
      };
      document.addEventListener('focus', once, true);
      setTimeout(() => document.removeEventListener('focus', once, true), 0);
    }
  }, true);
  HTMLElement.prototype.focus = function(...args) {
    const field = editor(this);
    if (field && field !== allowed) return;
    return originalFocus.apply(this, args);
  };
  window.addEventListener('pagehide', reset);
  window.addEventListener('blur', reset);
  window.__sillyFlightKeyboardV1 = {
    reset,
    interactionBusy: () => performance.now() < busyUntil,
    // Native WebView must also dismiss the IME; DOM blur alone is not enough.
    shouldDismissKeyboard: () => dismissRequested && !editor(document.activeElement),
  };
  reset();
})();
