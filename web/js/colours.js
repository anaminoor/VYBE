// colours.js - takes the main colour from an album cover, so the page can be coloured by it.
// Used by both pages (app.html and index.html).
//
// How: draw the cover very small (40 x 40) on a hidden canvas, read every pixel, and sort the
// colourful ones into 12 hue buckets (30 degrees each). The heaviest bucket gives the main colour.
// Grey, black and white pixels are skipped.
// The page uses a deep shade of that colour as --accent (see style.css): the whole "stage" band behind
// Now Playing is filled with it, and on the paper-coloured page it marks the active tab, the play buttons,
// the song that is playing and the Stats charts.
// The covers come from our own server, so the browser lets the canvas read them.

const VybeColours = (() => {
  const cache = new Map();                // cover URL -> colour, so each cover is only worked out once

  /** r, g, b (0-255) -> [hue 0-360, saturation 0-1, lightness 0-1] */
  function rgbToHsl(r, g, b) {
    r /= 255; g /= 255; b /= 255;
    const max = Math.max(r, g, b);
    const min = Math.min(r, g, b);
    const l = (max + min) / 2;
    if (max === min) return [0, 0, l];
    const d = max - min;
    const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
    let h;
    if (max === r) h = (g - b) / d + (g < b ? 6 : 0);
    else if (max === g) h = (b - r) / d + 2;
    else h = (r - g) / d + 4;
    return [h * 60, s, l];
  }

  /** The colour for a page with no cover: a hue worked out from a number (the song id). */
  function fallback(n = 0) {
    return { hue: (Math.abs(n) * 67 + 250) % 360, sat: 0.55 };
  }

  /** Resolves to { hue, sat }: the cover's main hue and how colourful it is. */
  async function fromImage(url) {
    if (cache.has(url)) return cache.get(url);
    const img = new Image();
    img.src = url;
    await img.decode();

    const size = 40;
    const canvas = document.createElement('canvas');
    canvas.width = canvas.height = size;
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    ctx.drawImage(img, 0, 0, size, size);
    const px = ctx.getImageData(0, 0, size, size).data;

    const bins = Array.from({ length: 12 }, () => ({ weight: 0, hue: 0, sat: 0 }));
    let total = 0;
    for (let i = 0; i < px.length; i += 4) {
      const [h, s, l] = rgbToHsl(px[i], px[i + 1], px[i + 2]);
      if (l < 0.1 || l > 0.94) continue;                       // near black or white
      const weight = s * (1 - Math.abs(l - 0.5) * 1.3);        // colourful, mid-light pixels count most
      if (weight <= 0.06) continue;                            // near grey
      const bin = bins[Math.floor(h / 30) % 12];
      bin.weight += weight;
      bin.hue += h * weight;
      bin.sat += s * weight;
      total += weight;
    }

    let result;
    if (total < 20) {
      result = { ...fallback(url.length), sat: 0.2 };           // a black-and-white cover: keep it quiet
    } else {
      const main = bins.reduce((best, b) => (b.weight > best.weight ? b : best));
      result = { hue: main.hue / main.weight, sat: main.sat / main.weight };
    }
    cache.set(url, result);
    return result;
  }

  /**
   * Puts the colour on the page as one CSS variable, --accent: a deep shade of the hue (24% lightness).
   * At that depth white text on it, and it on the light page, both stay easy to read for every hue
   * (contrast at least 5.7 : 1, checked for all 12 hue buckets).
   */
  function apply(c, root = document.documentElement) {
    const sat = Math.round(Math.min(62, Math.max(25, c.sat * 100)));
    root.style.setProperty('--accent', `hsl(${c.hue.toFixed(0)} ${sat}% 24%)`);
  }

  return { fromImage, fallback, apply };
})();
