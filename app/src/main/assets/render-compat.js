// App-local workaround for WebView compositing artifacts in the prompt editor.
// No polling, DOM observers, page reloads, or changes to saved SillyTavern themes.
(() => {
  if (window !== window.top) return;
  if (window.__sillyFlightRenderCompatV1) {
    window.__sillyFlightRenderCompatV1.setEnabled(nativeEnabled);
    return;
  }
  const style = document.createElement('style');
  style.id = 'silly-flight-render-compat';
  style.textContent = `
    #completion_prompt_manager_popup {
      -webkit-backdrop-filter: none !important;
      backdrop-filter: none !important;
      transition: none !important;
      animation: none !important;
    }
    /* Keep the current theme's RGB, but stop sampling moving layers behind it.
       Older engines retain their existing tint when relative colors are absent. */
    @supports (background-color: rgb(from red r g b / 1)) {
      #completion_prompt_manager_popup {
        background-color: rgb(from var(--SmartThemeBlurTintColor, #202020) r g b / 1) !important;
      }
    }
  `;
  (document.head || document.documentElement).append(style);
  let enabled = true;
  function setEnabled(value) {
    enabled = Boolean(value);
    // Changing the stylesheet state also restores the original theme immediately.
    style.disabled = !enabled;
  }
  window.__sillyFlightRenderCompatV1 = {
    setEnabled,
    get enabled() { return enabled; },
  };
  setEnabled(nativeEnabled);
})();
