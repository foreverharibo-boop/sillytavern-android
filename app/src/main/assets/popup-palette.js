// Same opaque palette and contrast rules as native DialogPalette.from().
// Only app-owned surfaces subscribe; the page's theme and content are never changed.
(() => {
  if (window.__sillyFlightPaletteV1) return;
  const canvas = document.createElement('canvas');
  canvas.width = canvas.height = 1;
  const ctx = canvas.getContext('2d', {willReadFrequently: true});
  const mix = (a, b, f) => a.map((v, i) => Math.round(v * (1 - f) + b[i] * f));
  const luminance = a => a.map(v => v / 255).map(v => v <= .04045 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4)
    .reduce((sum, v, i) => sum + v * [.2126, .7152, .0722][i], 0);
  const contrast = (a, b) => (Math.max(luminance(a), luminance(b)) + .05) / (Math.min(luminance(a), luminance(b)) + .05);
  const css = a => `rgb(${a.join(', ')})`;
  const colors = new Map();
  let lastPalette = null;
  function read() {
    if (lastPalette && window.__sillyFlightKeyboardV1?.interactionBusy?.()) return lastPalette;
    const style = getComputedStyle(document.body || document.documentElement);
    function color(name) {
      const value = style.getPropertyValue(name).trim();
      const key = value + ':' + style.colorScheme + ':' + matchMedia('(prefers-color-scheme: dark)').matches;
      if (colors.get(name)?.key === key) return colors.get(name).result;
      if (!ctx || !value || !CSS.supports('color', value)) return null;
      ctx.clearRect(0, 0, 1, 1); ctx.fillStyle = value; ctx.fillRect(0, 0, 1, 1);
      const rgba = Array.from(ctx.getImageData(0, 0, 1, 1).data);
      const result = rgba[3] > 0 ? rgba.slice(0, 3) : null;
      colors.set(name, {key, result});
      return result;
    }
    const bg = color('--SmartThemeBlurTintColor') || [248, 248, 246];
    const requested = color('--SmartThemeBodyColor');
    const fallback = [[32, 34, 36], [250, 250, 248]].find(c => contrast(bg, c) >= 4.5) || [0, 0, 0];
    const fg = requested && contrast(bg, requested) >= 4.5 ? requested : fallback;
    const muted = mix(bg, fg, .74), field = mix(bg, fg, .035), selected = mix(bg, fg, .09);
    return lastPalette = {
      surface: css(bg), ink: css(fg), muted: css(contrast(bg, muted) >= 4.5 ? muted : fg),
      soft: css(contrast(field, fg) >= 4.5 ? field : bg), line: css(mix(bg, fg, .18)),
      selected: css(contrast(selected, fg) >= 4.5 ? selected : bg), accent: css(fg),
      scheme: contrast(bg, [0, 0, 0]) >= contrast(bg, [255, 255, 255]) ? 'light' : 'dark',
    };
  }
  const listeners = new Set();
  let timer = null, previous = '';
  function refresh() {
    const palette = read(), key = JSON.stringify(palette);
    if (key === previous) return;
    previous = key;
    for (const listener of listeners) listener(palette);
  }
  function schedule() {
    clearInterval(timer); timer = null;
    if (listeners.size && !document.hidden) { refresh(); timer = setInterval(refresh, 1000); }
  }
  window.__sillyFlightPaletteV1 = {read, subscribe(listener) {
    listener(read()); listeners.add(listener);
    if (listeners.size === 1) { document.addEventListener('visibilitychange', schedule); schedule(); }
    return () => {
      listeners.delete(listener);
      if (!listeners.size) { clearInterval(timer); timer = null; previous = ''; document.removeEventListener('visibilitychange', schedule); }
    };
  }};
})();
