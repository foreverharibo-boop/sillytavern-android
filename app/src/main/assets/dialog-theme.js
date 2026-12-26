// Read only theme colors. Never change the page, its prompts, or its saved theme.
(() => {
  if (window.__sillyFlightKeyboardV1?.interactionBusy?.()) return null;
  const style = getComputedStyle(document.body || document.documentElement);
  // Native theme polling shares one canvas and caches each unchanged color.
  // Reading the CSS values still detects theme switches on the next poll.
  const cache = window.__sillyFlightThemeReadV1 ||= (() => {
    const canvas = document.createElement('canvas'); canvas.width = canvas.height = 1;
    return {ctx: canvas.getContext('2d', {willReadFrequently: true}), colors: new Map()};
  })();
  const ctx = cache.ctx;
  const scheme = style.colorScheme + ':' + matchMedia('(prefers-color-scheme: dark)').matches;
  function color(name) {
    const value = style.getPropertyValue(name).trim();
    const key = scheme + ':' + value;
    const previous = cache.colors.get(name);
    if (previous?.key === key) return previous.result;
    if (!ctx || !value || !CSS.supports('color', value)) {
      cache.colors.set(name, {key, result: null}); return null;
    }
    ctx.clearRect(0, 0, 1, 1);
    ctx.fillStyle = value;
    ctx.fillRect(0, 0, 1, 1);
    const result = Array.from(ctx.getImageData(0, 0, 1, 1).data);
    cache.colors.set(name, {key, result});
    return result;
  }
  return {background: color('--SmartThemeBlurTintColor'), foreground: color('--SmartThemeBodyColor')};
})();
