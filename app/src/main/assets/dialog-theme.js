// Read only theme colors. Never change the page, its prompts, or its saved theme.
(() => {
  const style = getComputedStyle(document.body || document.documentElement);
  const canvas = document.createElement('canvas');
  canvas.width = canvas.height = 1;
  const ctx = canvas.getContext('2d', {willReadFrequently: true});
  function color(name) {
    const value = style.getPropertyValue(name).trim();
    if (!ctx || !value || !CSS.supports('color', value)) return null;
    ctx.clearRect(0, 0, 1, 1);
    ctx.fillStyle = value;
    ctx.fillRect(0, 0, 1, 1);
    return Array.from(ctx.getImageData(0, 0, 1, 1).data);
  }
  return {background: color('--SmartThemeBlurTintColor'), foreground: color('--SmartThemeBodyColor')};
})();
