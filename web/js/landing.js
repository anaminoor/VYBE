// landing.js - the start page (index.html).
// Asks Java for the songs, to show their album covers and a few numbers. The page still
// looks right without them: coloured tiles stand in until the answer arrives.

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

    document.getElementById('stat-songs').textContent = all.count;
    document.getElementById('stat-playlists').textContent = lists.playlists.filter((p) => !p.builtIn).length;
    document.getElementById('stat-minutes').textContent = Math.round(all.duration / 60);
  } catch (e) {
    // The Java server isn't reachable: keep the placeholder tiles and dashes.
  }
})();
