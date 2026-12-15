// landing.js - the start page (index.html).
// Asks Java for the songs, to show their album covers and a few numbers. The page still
// looks right without them: coloured tiles stand in until the answer arrives.
// It also runs the page's animations; all the movement itself is done in landing.css.

// True when the computer is set to reduce motion: then numbers just appear, without counting.
const lessMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

// ---------- Appearing on scroll ----------
// The browser tells us when an element with class="reveal" comes into view. We add "shown"
// and the CSS transition slides it up. Each element is only animated once.
const watcher = new IntersectionObserver((entries) => {
  for (const entry of entries) {
    if (entry.isIntersecting) {
      entry.target.classList.add('shown');
      watcher.unobserve(entry.target);
    }
  }
}, { threshold: 0.15 });
document.querySelectorAll('.reveal').forEach((el) => watcher.observe(el));

// ---------- The top bar ----------
// Once the page has scrolled at all, mark the bar "scrolled" so the CSS darkens it.
const topBar = document.querySelector('.top');
const updateTopBar = () => topBar.classList.toggle('scrolled', window.scrollY > 10);
window.addEventListener('scroll', updateTopBar);
updateTopBar();

// ---------- Counting up ----------
// Shows a number climbing from 0 to its value over about a second.
function countUp(el, target) {
  if (lessMotion) { el.textContent = target; return; }
  const start = performance.now();
  const step = (now) => {
    const progress = Math.min((now - start) / 1000, 1);   // 0 at the start, 1 at the end
    const eased = 1 - (1 - progress) ** 3;                // fast at first, slowing at the end
    el.textContent = Math.round(target * eased);
    if (progress < 1) requestAnimationFrame(step);
  };
  requestAnimationFrame(step);
}

(async () => {
  const mosaic = document.getElementById('mosaic');

  // Same colours as the player (hueFor in app.js), so a song keeps its colour on both pages.
  const hue = (n) => (Math.abs(n) * 67 + 260) % 360;
  const esc = (text) => String(text ?? '').replace(/[&<>"']/g, (c) =>
    ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const tile = (n, letter) => `<span class="tile" style="--hue:${hue(n)}">${esc(letter)}</span>`;

  mosaic.innerHTML = Array.from({ length: 9 }, (_, i) => tile(i + 1, '♪')).join('');

  try {
    const [all, lists] = await Promise.all([
      fetch('/api/playlist?id=-1').then((r) => r.json()),
      fetch('/api/playlists').then((r) => r.json()),
    ]);

    // Up to 9 songs, the ones with a cover first; fill any gaps with tiles.
    const songs = [...all.songs].sort((a, b) => Boolean(b.cover) - Boolean(a.cover)).slice(0, 9);
    const pictures = songs.map((s) => (s.cover ? `<img src="${esc(s.cover)}" alt="">` : tile(s.id, s.title.charAt(0))));
    while (pictures.length < 9) pictures.push(tile(pictures.length + 1, '♪'));
    mosaic.innerHTML = pictures.join('');

    countUp(document.getElementById('stat-songs'), all.count);
    countUp(document.getElementById('stat-playlists'), lists.playlists.filter((p) => !p.builtIn).length);
    countUp(document.getElementById('stat-minutes'), Math.round(all.duration / 60));
  } catch (e) {
    // The Java server isn't reachable: keep the placeholder tiles and dashes.
  }
})();
