// app.js - the whole player page (app.html).
//
// The page holds no playlist logic. Every action calls the Java server (/api/...),
// and the page redraws itself from the JSON that Java sends back.
//
// Sections:
//   1. Talking to Java       api()
//   2. Small helpers         $, esc, formatTime, toast
//   3. Pages and sidebar     which page is open (it is also in the address: #home, #playlist/3, #stats ...)
//   4. Page contents         Home, Playlists, Smart Mixes, a list of songs, History, Insights
//   5. Player bar            the <audio> element, play / next / previous / repeat, the queue
//   6. Sleep timer           stop the music after a while
//   7. Undo                  reverses the last change (Java keeps the stack)
//   8. Buttons and events    what happens when you click things

// ==================================================================== 1. Talking to Java

/**
 * Calls /api/<route>. Changes use POST; reading uses GET. Throws an Error with Java's message if it fails.
 * file (optional) is sent as it is, in the request body: used to import a playlist file.
 */
async function api(route, params = {}, post = false, file = null) {
  const query = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && value !== '') query.set(key, value);
  }
  const url = '/api/' + route + (query.toString() ? '?' + query : '');

  let response;
  try {
    response = await fetch(url, { method: post ? 'POST' : 'GET', body: file });
  } catch (e) {
    throw new Error('Cannot reach the Java server. Is it running?');
  }
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(data.error || 'Request failed (' + response.status + ')');
  return data;
}

// ==================================================================== 2. Small helpers

const $ = (id) => document.getElementById(id);

/** Makes text safe to put inside HTML. */
function esc(text) {
  return String(text ?? '').replace(/[&<>"']/g, (c) =>
    ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

/** 225 -> "3:45", 6389 -> "1:46:29" (hours only when there are any) */
function formatTime(seconds) {
  seconds = Math.max(0, Math.floor(seconds || 0));
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor(seconds / 60) % 60;
  const secs = String(seconds % 60).padStart(2, '0');
  return hours ? hours + ':' + String(minutes).padStart(2, '0') + ':' + secs : minutes + ':' + secs;
}

/** 1234 -> "1,234" */
const formatNumber = (n) => Number(n).toLocaleString('en-GB');

const plural = (n, word) => n + ' ' + word + (n === 1 ? '' : 's');

/** A colour (hue 0-360) picked from a number, so each playlist always gets the same colour. */
function hueFor(n) {
  return (Math.abs(n) * 67 + 260) % 360;
}

/** A small square picture: the song's cover image, or a coloured tile with its first letter. */
function coverHtml(song, className) {
  if (song && song.cover) return `<img class="${className}" src="${esc(song.cover)}" alt="" loading="lazy">`;
  const letter = song ? song.title.charAt(0) : '♪';
  return `<span class="${className} tile" style="--hue:${hueFor(song ? song.id : 0)}">${esc(letter)}</span>`;
}

/** Line icons drawn with SVG paths (24 x 24). */
const ICONS = {
  heart: '<path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.7l-1-1.1a5.5 5.5 0 0 0-7.8 7.8L12 21.2l8.8-8.8a5.5 5.5 0 0 0 0-7.8z"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  queue: '<path d="M3 6h13M3 12h9M3 18h9"/><path d="M16 13.5v7l5-3.5z"/>',
  remove: '<path d="M18 6 6 18M6 6l12 12"/>',
  up: '<path d="M12 19V5M6 11l6-6 6 6"/>',
  down: '<path d="M12 5v14M6 13l6 6 6-6"/>',
  upload: '<path d="M12 20V9M7 14l5-5 5 5M5 4h14"/>',
};

function icon(name) {
  return `<svg class="icon" viewBox="0 0 24 24" aria-hidden="true">${ICONS[name]}</svg>`;
}

/** Play and pause icons together; CSS shows one of them. */
const PLAY_ICONS = '<svg class="icon solid i-play" viewBox="0 0 24 24" aria-hidden="true"><path d="M8 5.5v13l10.5-6.5z"/></svg>'
  + '<svg class="icon solid i-pause" viewBox="0 0 24 24" aria-hidden="true"><path d="M7 5h3.5v14H7zM13.5 5H17v14h-3.5z"/></svg>';

/** Colours a slider up to its value (the CSS reads --fill). */
function setFill(slider, fraction) {
  slider.style.setProperty('--fill', (Math.min(1, Math.max(0, fraction)) * 100).toFixed(2) + '%');
}

/** A short message at the bottom. withUndo adds an Undo button for the change it reports. */
let toastTimer = 0;
function toast(message, withUndo = false) {
  const box = $('toast');
  $('toast-text').textContent = message;
  $('toast-undo').hidden = !withUndo;
  box.hidden = true;                    // restart the fade-in
  void box.offsetWidth;
  box.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { box.hidden = true; }, withUndo ? 5000 : 2800);
}

/** Runs an action and shows any error from Java as a message instead of failing silently. */
async function run(action) {
  try {
    await action();
  } catch (e) {
    toast(e.message);
  }
}

// ==================================================================== 3. Pages and sidebar

const state = {
  view: { type: 'home' },               // home | playlists | mixes | playlist (with id) | recent | stats
  playlists: [],                        // every playlist (summary only), for "Add to playlist"
  current: null,                        // the playlist shown right now (with its songs)
  player: null,                         // what Java says is playing
  firstSongId: null,                    // first song of the open list, for the header's Play button
  undoNext: null,                       // what Undo would reverse next (from Java)
};

/** The page named in the address, e.g. #playlist/3 -> { type: 'playlist', id: 3 }. */
function viewFromHash() {
  const hash = location.hash.slice(1);
  const m = hash.match(/^playlist\/(-?\d+)$/);
  if (m) return { type: 'playlist', id: Number(m[1]) };
  if (['playlists', 'mixes', 'recent', 'stats'].includes(hash)) return { type: hash };
  return { type: 'home' };
}

const hashFor = (view) => '#' + (view.type === 'playlist' ? 'playlist/' + view.id : view.type);

/** Opens a page and puts it in the address, so the browser's Back button works. */
function go(view, replace = false) {
  if (location.hash !== hashFor(view)) history[replace ? 'replaceState' : 'pushState'](null, '', hashFor(view));
  return openView(view);
}

/** A playlist page whose playlist is gone (deleted, or undone): show Playlists instead. */
function isMissingPlaylist(view) {
  return view.type === 'playlist' && !state.playlists.some((p) => p.id === view.id);
}

/** Which sidebar link a page belongs to. Each of your own playlists has its own link ("list-3"). */
function tabFor(view) {
  if (view.type !== 'playlist') return view.type;
  if (view.id === -1) return 'songs';
  if (view.id === -2) return 'liked';
  return 'list-' + view.id;
}

/** Marks the sidebar link of the open page (aria-current; CSS highlights it). */
function markTab() {
  document.querySelectorAll('#tabs a').forEach((a) => {
    if (a.dataset.tab === tabFor(state.view)) a.setAttribute('aria-current', 'page');
    else a.removeAttribute('aria-current');
  });
}

async function openView(view) {
  if (isMissingPlaylist(view)) {
    view = { type: 'playlists' };
    history.replaceState(null, '', hashFor(view));
  }
  state.view = view;
  $('search').value = '';
  $('sort-field').value = '';          // a new list: we don't know how it is sorted
  markTab();
  $('main').scrollTop = 0;
  await loadView();
}

async function loadPlaylists() {
  state.playlists = (await api('playlists')).playlists;
  renderSidebar();
}

/** The sidebar's list of your own playlists: a coloured letter, the name and how many songs it has. */
function renderSidebar() {
  const mine = state.playlists.filter((p) => !p.builtIn);
  $('playlist-list').innerHTML = mine.length
    ? mine.map((p) => `<li><a href="#playlist/${p.id}" data-tab="list-${p.id}">
        <span class="dot" style="--hue:${hueFor(p.id)}">${esc(p.name.charAt(0))}</span>
        <span class="name">${esc(p.name)}</span><span class="pl-count">${p.count}</span></a></li>`).join('')
    : '<li class="muted empty">No playlists yet</li>';
  markTab();
}

/** Asks Java for the open page again and redraws it. */
async function loadView() {
  const v = state.view;
  const q = $('search').value;
  const isList = v.type === 'playlist' || v.type === 'recent';
  $('toolbar').hidden = !isList;
  $('list-actions').hidden = v.type !== 'playlist';
  $('clear-recent-btn').hidden = v.type !== 'recent';
  $('play-all-btn').hidden = !isList;

  let songs = [];
  if (v.type === 'home') {
    const home = await api('home');
    const playing = state.player && state.player.song;
    setHeader('Home', 'What are we playing?', plural(home.songCount, 'song') + ' · ' + plural(home.playlistCount, 'playlist')
      + ' · pick up where you left off', playing || { letter: '♪' });
    $('content').innerHTML = homeHtml(home);
  } else if (v.type === 'playlists') {
    const home = await api('home');
    const mine = home.playlists.filter((p) => !p.builtIn).length;
    setHeader('Browse', 'Playlists', plural(mine, 'playlist') + ' of your own, plus Library and Favourites');
    $('content').innerHTML = `<div class="pl-grid">${home.playlists.map(playlistCard).join('')}
      <button class="pl-new" data-action="new-playlist">${icon('plus')}New playlist</button>
      <button class="pl-new" data-action="import" title="Make a playlist from a VYBE playlist file (.txt)">${icon('upload')}Import from a file</button></div>`;
  } else if (v.type === 'mixes') {
    const data = await api('mixes');
    setHeader('Made for you', 'Smart Mixes', 'Pick a genre, an artist or a decade and VYBE makes a playlist of it');
    $('content').innerHTML = mixesHtml(data.mixes);
  } else if (v.type === 'playlist') {
    const p = await api('playlist', { id: v.id, q });
    state.current = p;
    songs = p.songs;
    setHeader(p.builtIn ? 'Collection' : 'Playlist', p.name,
      plural(p.count, 'song') + ' · ' + formatTime(p.duration), p.songs.find((s) => s.cover) || { letter: p.name.charAt(0) });
    $('rename-btn').hidden = p.builtIn;
    $('delete-btn').hidden = p.builtIn;
    $('export-btn').href = '/api/playlist/export?id=' + p.id;     // Java sends the file; the browser saves it
    // Up / down buttons only show the whole list: while searching, a song's neighbour may be hidden.
    $('content').innerHTML = songTable(p.songs, !p.builtIn, !q);
  } else if (v.type === 'recent') {
    const data = await api('recent', { q });
    songs = data.songs;
    setHeader('Your listening', 'History', 'Newest first, up to 20 songs. Clearing it keeps your insights.',
      data.songs[0] || { letter: '↺' });
    $('content').innerHTML = songTable(data.songs, false, false);
    $('clear-recent-btn').disabled = !data.songs.length && !q;
  } else {
    const stats = await api('stats');
    setHeader('Your listening', 'Insights', 'All time, and the last 7 days');
    $('content').innerHTML = statsHtml(stats);
  }
  state.firstSongId = songs.length ? songs[0].id : null;
  $('play-all-btn').disabled = !songs.length;
  highlightPlaying();
}

/** The banner at the top of a page: a big cover (or a letter), the kind of page, its name and a line of info. */
function setHeader(kind, title, info, cover = null) {
  $('list-kind').textContent = kind;
  $('list-title').textContent = title;
  $('list-info').textContent = info;
  $('hero').classList.toggle('no-cover', !cover);
  $('list-cover').innerHTML = cover && cover.cover
    ? `<img src="${esc(cover.cover)}" alt="">`
    : `<span>${esc(cover ? cover.letter || cover.title.charAt(0) : '')}</span>`;
}

// ==================================================================== 4. Page contents

// ---- Home

/** A 2 x 2 collage of covers (or one cover, or a coloured letter), for playlist and Smart Mix cards. */
function collage(covers, hue, letter) {
  return covers.length >= 4
    ? `<span class="pl-art">${covers.map((c) => `<img src="${esc(c)}" alt="" loading="lazy">`).join('')}</span>`
    : covers.length
      ? `<span class="pl-art single"><img src="${esc(covers[0])}" alt="" loading="lazy"></span>`
      : `<span class="pl-art single"><span class="tile" style="--hue:${hue}">${esc(letter)}</span></span>`;
}

/** A playlist card (Playlists page): its covers, its name and size. */
function playlistCard(p) {
  const art = collage(p.covers || [], hueFor(p.id), p.name.charAt(0));
  return `
    <div class="pl-card" data-list-id="${p.id}">
      <button class="pl-open" data-open-list="${p.id}" title="Open ${esc(p.name)}">
        ${art}
        <span class="pl-name">${esc(p.name)}</span>
        <span class="muted">${plural(p.count, 'song')} · ${Math.round(p.duration / 60)} min</span>
      </button>
      <button class="round-play" data-play-list="${p.id}" data-first="${p.firstSongId ?? ''}"
        title="Play ${esc(p.name)}" aria-label="Play ${esc(p.name)}">${PLAY_ICONS}</button>
    </div>`;
}

/**
 * Smart Mixes: one card per mix Java says you can make, grouped into genres, artists and decades.
 * A click asks Java to make that playlist (Java picks the songs).
 */
function mixesHtml(mixes) {
  if (!mixes.length) return '<p class="muted empty">Add a few more songs and mixes will show up here.</p>';
  const groups = [['genre', 'Genres'], ['artist', 'Artists'], ['decade', 'Decades']];
  return groups.map(([type, heading]) => {
    const cards = mixes.filter((m) => m.type === type).map((m) => `
      <div class="pl-card">
        <button class="pl-open" data-make-mix data-type="${esc(m.type)}" data-value="${esc(m.value)}" title="Make the playlist ${esc(m.name)}">
          ${collage(m.covers, hueFor(m.count * 7), m.value.charAt(0))}
          <span class="pl-name">${esc(m.name)}</span>
          <span class="muted">${plural(m.count, 'song')}</span>
          <span class="round-play" aria-hidden="true">${icon('plus')}</span>
        </button>
      </div>`).join('');
    return cards ? `<section class="mix-section"><div class="section-head"><h2>${heading}</h2></div><div class="pl-grid">${cards}</div></section>` : '';
  }).join('');
}

/**
 * Home: a tile per playlist (click to open it, round button to play it),
 * then rows of History and most heard songs (click a card to play it).
 */
function homeHtml(data) {
  const tiles = data.playlists.map((p) => `
    <div class="quick" data-list-id="${p.id}">
      <button class="quick-open" data-open-list="${p.id}" title="Open ${esc(p.name)}">
        ${p.cover
          ? `<img class="quick-art" src="${esc(p.cover)}" alt="" loading="lazy">`
          : `<span class="quick-art tile" style="--hue:${hueFor(p.id)}">${esc(p.name.charAt(0))}</span>`}
        <span class="quick-text">
          <span class="quick-name">${esc(p.name)}</span>
          <span class="muted">${plural(p.count, 'song')}</span>
        </span>
      </button>
      <button class="round-play" data-play-list="${p.id}" data-first="${p.firstSongId ?? ''}"
        title="Play ${esc(p.name)}" aria-label="Play ${esc(p.name)}">${PLAY_ICONS}</button>
    </div>`).join('');

  const cards = (songs, emptyText) => songs.length
    ? '<div class="cards">' + songs.map((s) => `
        <button class="card" data-play-song="${s.id}" title="Play ${esc(s.title)}">
          <span class="card-art">${coverHtml(s, 'card-img')}<span class="round-play" aria-hidden="true">${PLAY_ICONS}</span></span>
          <span class="card-title">${esc(s.title)}</span>
          <span class="muted card-artist">${esc(s.artist)}</span>
        </button>`).join('') + '</div>'
    : `<p class="muted empty">${emptyText}</p>`;

  return `
    <section class="home-section"><div class="quick-grid">${tiles}</div></section>
    <section class="home-section">
      <div class="section-head">
        <h2>History</h2>
        ${data.recent.length ? '<a class="pill-link" href="#recent">Show all</a>' : ''}
      </div>
      ${cards(data.recent, 'Songs you play will show up here.')}
    </section>
    <section class="home-section">
      <div class="section-head"><h2>Most heard</h2><a class="pill-link" href="#stats">Insights</a></div>
      ${cards(data.top, 'Play a few songs and the ones you hear most will show up here.')}
    </section>`;
}

/** A click on a card, tile or row: open a playlist, play a playlist, or play a song. */
async function cardAction(el) {
  const d = el.dataset;
  const p = state.player;
  if (d.playList !== undefined) {
    const id = Number(d.playList);
    if (p && p.song && p.playlistId === id && audio.getAttribute('src')) return togglePlay();   // already playing
    if (!d.first) return toast('No songs in this playlist yet');
    await playerAction('player/play', { playlistId: id, songId: d.first });
  } else if (d.openList !== undefined) {
    await go({ type: 'playlist', id: Number(d.openList) });
  } else if (d.playSong !== undefined) {
    if (p && p.song && p.song.id === Number(d.playSong) && audio.getAttribute('src')) return togglePlay();
    const playlistId = d.playIn !== undefined ? Number(d.playIn) : -1;   // Home rows play on through Library
    await playerAction('player/play', { playlistId, songId: d.playSong });
  }
}

// ---- A list of songs (a playlist, Library, Favourites, History)

/**
 * A table of songs. canRemove adds a "Remove" button (only in your own playlists);
 * canMove adds "Move up" / "Move down" (in a playlist, when the whole list is shown).
 */
function songTable(songs, canRemove, canMove) {
  if (!songs.length) {
    return `<p class="muted empty">${$('search').value ? 'No songs match your search.' : 'No songs here yet.'}</p>`;
  }
  const rows = songs.map((s, i) => `
    <tr data-song-id="${s.id}" title="Click to play">
      <td class="num"><span class="n">${i + 1}</span><span class="eq"><i></i><i></i><i></i></span></td>
      <td>
        <div class="song">
          ${coverHtml(s, 'thumb')}
          <div>
            <div class="song-title">${esc(s.title)}</div>
            <div class="muted">${esc(s.artist)}</div>
          </div>
        </div>
      </td>
      <td class="hide-small muted">${esc(s.album)}</td>
      <td class="hide-small num-col">${s.plays}</td>
      <td class="num-col">${formatTime(s.duration)}</td>
      <td class="row-actions">
        ${canMove ? `<span class="move-pair"><button data-action="up" class="icon-btn" title="Move up" aria-label="Move up"${i === 0 ? ' disabled' : ''}>${icon('up')}</button><button data-action="down" class="icon-btn" title="Move down" aria-label="Move down"${i === songs.length - 1 ? ' disabled' : ''}>${icon('down')}</button></span>` : ''}
        <button data-action="like" class="icon-btn${s.liked ? ' liked' : ''}" title="${s.liked ? 'Remove from Favourites' : 'Add to Favourites'}" aria-label="${s.liked ? 'Remove from Favourites' : 'Add to Favourites'}">${icon('heart')}</button>
        <button data-action="add" class="icon-btn" title="Add to a playlist" aria-label="Add to a playlist">${icon('plus')}</button>
        <button data-action="queue" class="icon-btn" title="Add to the queue" aria-label="Add to the queue">${icon('queue')}</button>
        ${canRemove ? `<button data-action="remove" class="icon-btn danger" title="Remove from this playlist" aria-label="Remove from this playlist">${icon('remove')}</button>` : ''}
      </td>
    </tr>`).join('');
  return `<table class="songs">
      <thead><tr><th class="num">#</th><th>Title</th><th class="hide-small">Album</th><th class="hide-small num-col">Plays</th><th class="num-col">Length</th><th></th></tr></thead>
      <tbody>${rows}</tbody>
    </table>`;
}

// ---- Insights

/** A table twin for a chart, so every value can be read without hovering. */
function tableView(headers, rows) {
  const head = headers.map((h, i) => `<th${i ? ' class="n"' : ''}>${esc(h)}</th>`).join('');
  const body = rows.map((r) => '<tr>' + r.map((c, i) => `<td${i ? ' class="n"' : ''}>${esc(c)}</td>`).join('') + '</tr>').join('');
  return `<details class="table-view"><summary>Show as table</summary><table><thead><tr>${head}</tr></thead><tbody>${body}</tbody></table></details>`;
}

/** The top of the plays axis: a round number at least as big as the biggest day, with a whole-number middle tick. */
function axisMax(n) {
  if (n <= 4) return 4;
  const p = 10 ** Math.floor(Math.log10(n));
  return [2, 4, 6, 8, 10].map((m) => m * p).find((v) => v >= n);
}

/** Plays per day for the last 7 days: one column per day. Hover or focus a day for its plays and minutes. */
function weekChart(week) {
  const most = Math.max(...week.map((d) => d.plays));
  const max = axisMax(most);
  const peak = week.findIndex((d) => d.plays === most);
  const days = week.map((d, i) => {
    const date = new Date(d.date + 'T00:00');
    const long = date.toLocaleDateString('en-GB', { weekday: 'long', day: 'numeric', month: 'long' });
    return { ...d, i, long, minutes: Math.round(d.seconds / 60),
      short: i === 6 ? 'Today' : date.toLocaleDateString('en-GB', { weekday: 'short' }) };
  });

  const grid = [0, max / 2, max].map((t) => `
    <span class="col-grid" style="bottom:${(t / max) * 100}%"></span>
    <span class="col-tick" style="bottom:${(t / max) * 100}%;transform:translateY(50%)">${t}</span>`).join('');

  const cols = days.map((d) => `
    <div class="col" tabindex="0" data-tip="${esc(plural(d.plays, 'play'))}" data-tip-sub="${esc(d.long + ' · ' + d.minutes + ' min')}"
      aria-label="${esc(d.long + ': ' + plural(d.plays, 'play') + ', ' + d.minutes + ' minutes')}">
      ${d.plays && (d.i === peak || d.i === 6) ? `<span class="col-cap">${d.plays}</span>` : ''}
      <span class="col-bar" style="height:${(d.plays / max) * 100}%"></span>
    </div>`).join('');

  return `
    <div class="col-chart">
      <div class="col-plot">${grid}<div class="col-bars">${cols}</div></div>
      <div class="col-days">${days.map((d) => `<span class="${d.i === 6 ? 'today' : ''}">${d.short}</span>`).join('')}</div>
    </div>
    ${tableView(['Day', 'Plays', 'Minutes'], days.map((d) => [d.long, d.plays, d.minutes]))}`;
}

/** Ranked bars for top artists or genres: the name, a bar as long as its plays, and the number at its tip. */
function rankBars(list, nothing) {
  if (!list.length) return `<p class="muted empty">${nothing}</p>`;
  const most = list[0].plays;
  const rows = list.map((c) => {
    const minutes = Math.round(c.seconds / 60);
    return `<li class="bar-row" tabindex="0" data-tip="${esc(plural(c.plays, 'play'))}" data-tip-sub="${esc(c.name + ' · ' + minutes + ' min')}"
        aria-label="${esc(c.name + ': ' + plural(c.plays, 'play') + ', ' + minutes + ' minutes')}">
      <span class="bar-name">${esc(c.name)}</span>
      <span class="bar-track"><span class="bar-fill" style="width:${(c.plays / most) * 85}%"></span><span class="bar-value">${c.plays}</span></span>
    </li>`;
  }).join('');
  return `<ol class="bars">${rows}</ol>
    ${tableView(['Name', 'Plays', 'Minutes'], list.map((c) => [c.name, c.plays, Math.round(c.seconds / 60)]))}`;
}

function statsHtml(s) {
  if (!s.totalPlays) {
    return '<section class="card-box"><p class="muted empty">Nothing played yet. Play a few songs and your insights will show up here.</p></section>';
  }
  const top = s.topSong;
  const share = Math.round((s.songsPlayed / Math.max(1, s.songCount)) * 100);
  return `
    <div class="stats-grid">
      <section class="card-box hero-stat">
        <div>
          <span class="stat-label">Minutes of music played</span>
          <span class="hero-number">${formatNumber(Math.round(s.totalSeconds / 60))}</span>
          <span class="stat-note">All time. Each play counts as the whole song.</span>
        </div>
        ${top ? `<div class="top-song">${coverHtml(top, 'row-art')}
          <div><span class="stat-label">Top song</span><b>${esc(top.title)}</b><span class="muted">${esc(top.artist)} · ${plural(top.plays, 'play')}</span></div></div>` : ''}
      </section>
      <section class="card-box"><span class="stat-label">Plays</span><span class="stat-value">${formatNumber(s.totalPlays)}</span><span class="stat-note">all time</span></section>
      <section class="card-box"><span class="stat-label">Songs played</span><span class="stat-value">${s.songsPlayed} of ${s.songCount}</span><span class="stat-note">${share}% of your library</span></section>
      <section class="card-box"><span class="stat-label">Last 7 days</span><span class="stat-value">${plural(s.weekPlays, 'play')}</span><span class="stat-note">${Math.round(s.weekSeconds / 60)} minutes of music</span></section>
      <section class="card-box"><span class="stat-label">Favourite time</span><span class="stat-value">${esc(s.favouriteTime || '–')}</span><span class="stat-note">when you play the most</span></section>
      <section class="card-box wide">
        <div class="section-head"><h2>Last 7 days</h2><span class="muted">plays per day</span></div>
        ${weekChart(s.week)}
      </section>
      <section class="card-box half">
        <div class="section-head"><h2>Top artists</h2><span class="muted">plays, all time</span></div>
        ${rankBars(s.topArtists, 'No artists yet.')}
      </section>
      <section class="card-box half">
        <div class="section-head"><h2>Top genres</h2><span class="muted">plays, all time</span></div>
        ${rankBars(s.topGenres, 'No genres yet.')}
      </section>
    </div>`;
}

/** The chart tooltip: value first, then what it is. Text is set with textContent, never as HTML. */
function showTip(el, x, y) {
  const tip = $('chart-tip');
  tip.replaceChildren();
  const strong = document.createElement('strong');
  strong.textContent = el.dataset.tip;
  tip.append(strong, document.createTextNode(el.dataset.tipSub));
  tip.hidden = false;
  const w = tip.offsetWidth;
  const h = tip.offsetHeight;
  tip.style.left = Math.min(window.innerWidth - w - 8, Math.max(8, x - w / 2)) + 'px';
  tip.style.top = Math.max(8, y - h - 12) + 'px';
}

// ---- Which song is playing: mark it everywhere it shows

function highlightPlaying() {
  const p = state.player;
  const id = p && p.song ? p.song.id : -1;
  document.querySelectorAll('tr[data-song-id]').forEach((row) => {
    row.classList.toggle('playing', Number(row.dataset.songId) === id);
  });
  document.querySelectorAll('[data-play-song]').forEach((el) => {          // song cards and rows
    el.classList.toggle('playing', Number(el.dataset.playSong) === id);
  });
  $('hero').classList.toggle('active-list', isOpenListPlaying());
  const listId = p && p.song ? p.playlistId : null;
  document.querySelectorAll('[data-list-id]').forEach((card) => {          // playlist cards and Home tiles
    card.classList.toggle('active-list', Number(card.dataset.listId) === listId);
  });
}

/** True if the player is moving through the playlist that is open on the page. */
function isOpenListPlaying() {
  const p = state.player;
  return state.view.type === 'playlist' && !!p && !!p.song && p.playlistId === state.view.id;
}

// ==================================================================== 5. Player bar

const audio = $('audio');

/**
 * Java answered a play / next / previous request: show the song and play its audio file.
 * autoplay = false only when the page first opens (browsers don't allow sound before a click).
 */
function applyPlayer(player, autoplay) {
  state.player = player;
  const song = player.song;

  if (player.ended) {
    audio.pause();
    toast('End of the playlist');
  } else if (song && song.audio) {
    if (audio.getAttribute('src') !== song.audio) audio.src = song.audio;
    audio.currentTime = 0;
    if (autoplay) audio.play().catch(() => {});
  } else {
    audio.pause();
    audio.removeAttribute('src');
    if (song && autoplay) toast('No audio file for "' + song.title + '"');
  }

  showNowPlaying();
  $('time-now').textContent = '0:00';
  setFill($('seek'), 0);
  $('seek').value = 0;
  updateMediaSession(song);
  updatePlayButton();
  highlightPlaying();
}

/** The player bar's picture and text for the song that is playing. */
function showNowPlaying() {
  const p = state.player;
  const song = p && p.song;
  $('now-title').textContent = song ? song.title : 'Nothing playing';
  $('now-artist').textContent = song ? song.artist + ' · from ' + p.playlistName : 'Pick a song to start';
  $('now-cover').innerHTML = coverHtml(song, 'now-art');
  $('time-total').textContent = formatTime(song ? song.duration : 0);
  if (p) showRepeat(p.repeat);
  showNowLike();
}

/** The Queue drawer: the songs you added (each can be removed), then what follows in the playlist. */
async function loadQueue() {
  const data = await api('queue');
  $('queue-count').textContent = data.queued.length;          // the number on the Queue button
  $('queue-count').hidden = !data.queued.length;
  const playlistId = state.player ? state.player.playlistId : -1;
  const row = (s, end, extra = '') => `<li><div class="row no-rank${extra}">
      ${coverHtml(s, 'row-art')}<span class="row-text"><b>${esc(s.title)}</b><span>${esc(s.artist)}</span></span>${end}</div></li>`;

  const queued = data.queued.length
    ? '<ol class="rows">' + data.queued.map((s, i) => row(s,
        `<button class="icon-btn" data-q="remove" data-index="${i}" title="Remove from the queue" aria-label="Remove ${esc(s.title)} from the queue">${icon('remove')}</button>`)).join('') + '</ol>'
    : '<p class="muted empty">Nothing added yet. Use the queue button on a song to play it next.</p>';

  const next = data.next.length
    ? '<ol class="rows">' + data.next.slice(0, 5).map((s) => `<li><button class="row no-rank" data-play-song="${s.id}" data-play-in="${playlistId}" title="Play ${esc(s.title)}">
        ${coverHtml(s, 'row-art')}<span class="row-text"><b>${esc(s.title)}</b><span>${esc(s.artist)}</span></span><span class="row-end">${formatTime(s.duration)}</span></button></li>`).join('') + '</ol>'
    : '<p class="muted empty">End of the playlist.</p>';

  $('upnext').innerHTML = `
    <h3>Added by you ${data.queued.length ? `(${data.queued.length}) <button class="small" data-q="clear">Clear</button>` : ''}</h3>
    ${queued}
    <h3>Then from ${esc(data.playlistName)}</h3>
    ${next}`;
  highlightPlaying();
}

/**
 * The play buttons show play or pause (CSS swaps the two icons using the body class),
 * and the browser tab shows the song while it plays.
 */
function updatePlayButton() {
  document.body.classList.toggle('is-playing', !audio.paused);
  const song = state.player && state.player.song;
  document.title = song && !audio.paused ? song.title + ' · ' + song.artist + ' | VYBE' : 'VYBE';
}

/** Play or pause the song that is loaded (the play button, the Space key and the media keys). */
function togglePlay() {
  const song = state.player && state.player.song;
  if (!song) return toast('Click a song to play it');
  if (!audio.getAttribute('src')) return toast('No audio file for "' + song.title + '"');
  if (audio.paused) audio.play().catch(() => {});
  else audio.pause();
}

/** The heart next to the playing song: filled if it is in Favourites. */
function showNowLike() {
  const song = state.player && state.player.song;
  const b = $('now-like');
  b.hidden = !song;
  if (!song) return;
  b.classList.toggle('liked', song.liked);
  b.title = song.liked ? 'Remove from Favourites' : 'Add to Favourites';
  b.setAttribute('aria-label', b.title);
}

/** Tells the browser / operating system what is playing, so media keys and the system player work. */
function updateMediaSession(song) {
  if (!('mediaSession' in navigator)) return;
  navigator.mediaSession.metadata = song
    ? new MediaMetadata({
      title: song.title,
      artist: song.artist,
      album: song.album,
      artwork: song.cover ? [{ src: new URL(song.cover, location.href).href }] : [],
    })
    : null;
}

/** The repeat icon is lit when repeat is on, with a small "1" for repeat one. */
function showRepeat(mode) {
  const b = $('repeat-btn');
  b.classList.toggle('on', mode !== 'off');
  b.classList.toggle('one', mode === 'one');
  b.title = 'Repeat: ' + mode;
  b.setAttribute('aria-label', 'Repeat: ' + mode);
}

/** Ask Java to do something with the player, then play what it says. Lists are redrawn so play counts update. */
async function playerAction(route, params = {}) {
  const player = await api(route, params, true);
  applyPlayer(player, true);
  await Promise.all([loadView(), loadQueue()]);
}

// The song finished by itself: ask Java for the next one (auto = true so "repeat one" replays it),
// unless the sleep timer says to stop at the end of this song.
audio.addEventListener('ended', () => {
  if (sleep.mode === 'song') {
    setSleep('off');
    toast('Sleep timer: stopped at the end of the song. Good night!');
    return;
  }
  run(() => playerAction('player/next', { auto: true }));
});
audio.addEventListener('play', updatePlayButton);
audio.addEventListener('pause', updatePlayButton);

audio.addEventListener('timeupdate', () => {
  $('time-now').textContent = formatTime(audio.currentTime);
  if (isFinite(audio.duration) && audio.duration > 0) {
    const fraction = audio.currentTime / audio.duration;
    $('seek').value = fraction * 100;
    setFill($('seek'), fraction);
  }
});

// The real file's length can differ from what Java had saved: tell Java the real one.
audio.addEventListener('loadedmetadata', () => {
  const song = state.player && state.player.song;
  if (!song || !isFinite(audio.duration)) return;
  const seconds = Math.round(audio.duration);
  $('time-total').textContent = formatTime(seconds);
  if (Math.abs(seconds - song.duration) >= 1) {
    song.duration = seconds;
    api('song/duration', { id: song.id, seconds }, true).catch(() => {});
  }
});

audio.addEventListener('error', () => {
  if (audio.getAttribute('src')) toast('This audio file could not be played');
});

// ==================================================================== 6. Sleep timer

// Only the page needs to know about it, so it lives here rather than in Java.
const sleep = { mode: 'off', choice: 'off', endsAt: 0, timer: 0 };     // mode: off | time | song

/** choice: 'off', 'song', or a number of minutes. */
function setSleep(choice) {
  clearInterval(sleep.timer);
  sleep.mode = choice === 'off' ? 'off' : choice === 'song' ? 'song' : 'time';
  sleep.choice = String(choice);
  sleep.endsAt = sleep.mode === 'time' ? Date.now() + Number(choice) * 60 * 1000 : 0;
  if (sleep.mode === 'time') sleep.timer = setInterval(checkSleep, 1000);
  showSleep();
}

function checkSleep() {
  if (sleep.mode === 'time' && Date.now() >= sleep.endsAt) {
    setSleep('off');
    if (!audio.paused) fadeOutAndPause();
    toast('Sleep timer: music stopped. Good night!');
  } else {
    showSleep();
  }
}

/** Turns the volume down over 6 seconds, pauses, then puts the volume back for next time. */
function fadeOutAndPause() {
  const start = audio.volume;
  let step = 0;
  const fade = setInterval(() => {
    step++;
    audio.volume = Math.max(0, start * (1 - step / 30));
    if (step >= 30) {
      clearInterval(fade);
      audio.pause();
      audio.volume = start;
    }
  }, 200);
}

/** The moon button is lit while the timer runs, and a chip next to the volume counts down. */
function showSleep() {
  const on = sleep.mode !== 'off';
  const text = sleep.mode === 'time' ? 'Stops in ' + formatTime((sleep.endsAt - Date.now()) / 1000)
    : sleep.mode === 'song' ? 'Stops after this song' : '';
  $('sleep-btn').classList.toggle('on', on);
  $('sleep-btn').title = on ? 'Sleep timer: ' + text.toLowerCase() : 'Sleep timer: off';
  $('sleep-chip').hidden = !on;
  $('sleep-chip').textContent = '☾ ' + text;
  document.querySelectorAll('#sleep-menu [data-sleep]').forEach((b) => {
    b.classList.toggle('selected', b.dataset.sleep === sleep.choice);
  });
}

// Place the menu just above the moon button (it opens in the top layer, so it needs a position).
$('sleep-menu').addEventListener('beforetoggle', (e) => {
  if (e.newState !== 'open') return;
  const b = $('sleep-btn').getBoundingClientRect();
  const menu = $('sleep-menu');
  menu.style.left = Math.max(8, Math.min(window.innerWidth - 238, b.right - 230)) + 'px';
  if (b.top > 300) {
    menu.style.top = 'auto';
    menu.style.bottom = (window.innerHeight - b.top + 8) + 'px';
  } else {
    menu.style.bottom = 'auto';
    menu.style.top = (b.bottom + 8) + 'px';
  }
});

$('sleep-menu').addEventListener('click', (e) => {
  const b = e.target.closest('[data-sleep]');
  if (!b) return;
  setSleep(b.dataset.sleep);
  $('sleep-menu').hidePopover();
  toast(sleep.mode === 'off' ? 'Sleep timer off'
    : sleep.mode === 'song' ? 'Music will stop at the end of this song'
      : 'Music will stop in ' + b.textContent.replace('In ', ''));
});

showSleep();

// ==================================================================== 7. Undo

// Java keeps a stack of the last 20 changes (UndoHistory.java). The page only shows the top of it.
function showUndo(next) {
  state.undoNext = next;
  const b = $('undo-btn');
  b.disabled = !next;
  b.title = next ? 'Undo: ' + next + ' (Ctrl + Z)' : 'Nothing to undo';
  b.setAttribute('aria-label', b.title);
}

async function refreshUndo() {
  showUndo((await api('undo')).next);
}

async function undo() {
  if (!state.undoNext) return toast('Nothing to undo');
  const r = await api('undo', {}, true);
  showUndo(r.next);
  await refreshAll();
  toast('Undone: ' + r.undone);
}

/** After any change: ask Java again for everything on screen (it is all small and local). */
async function refreshAll() {
  const [player] = await Promise.all([api('player'), loadPlaylists(), refreshUndo()]);
  // The playing song stays the same; only its details (like) and the list it plays from can change.
  state.player = player;
  showNowPlaying();
  if (isMissingPlaylist(state.view)) await openView(state.view);     // it moves on to Playlists
  else await loadView();
  await loadQueue();
}

/** Runs a change, redraws, and (if Java can undo it) offers Undo in the message. */
async function change(action, message, canUndo = true) {
  await action();
  await refreshAll();
  if (message) toast(message, canUndo);
}

/** A playlist was just made (New, Smart Mix or Import): update the sidebar and Undo, then open it. */
async function openNewPlaylist(id, message) {
  await Promise.all([loadPlaylists(), refreshUndo()]);
  await go({ type: 'playlist', id });
  toast(message, true);
}

// ==================================================================== 8. Buttons and events

// Tabs and links change the address (#stats, #playlist/3 ...): open that page.
window.addEventListener('hashchange', () => run(() => openView(viewFromHash())));

// Clicks on the page: cards, rows, and the buttons on a song row.
$('content').addEventListener('click', (e) => {
  if (e.target.closest('[data-action="new-playlist"]')) return run(newPlaylist);
  if (e.target.closest('[data-action="import"]')) return $('import-file').click();     // opens the file picker

  const mix = e.target.closest('[data-make-mix]');
  if (mix) return run(() => makeMix(mix.dataset.type, mix.dataset.value));

  const card = e.target.closest('[data-play-list], [data-open-list], [data-play-song]');
  if (card) return run(() => cardAction(card));

  const button = e.target.closest('button[data-action]');
  const row = e.target.closest('tr[data-song-id]');
  const songId = row ? Number(row.dataset.songId) : null;
  if (songId === null) return;

  run(async () => {
    if (!button) {
      // In History there is no playlist to move through, so play from Library.
      const playlistId = state.view.type === 'playlist' ? state.view.id : -1;
      await playerAction('player/play', { playlistId, songId });
      return;
    }
    const title = row.querySelector('.song-title').textContent;
    switch (button.dataset.action) {
      case 'like':
        await change(() => api('like', { songId }, true));
        break;
      case 'add':
        await addToPlaylist(songId);
        break;
      case 'queue': {
        const p = await api('queue/add', { songId }, true);
        await loadQueue();
        toast('"' + title + '" added to the queue (' + plural(p.queueCount, 'song') + ' waiting)');
        break;
      }
      case 'up':
      case 'down': {
        const direction = button.dataset.action;
        await change(() => api('playlist/move', { id: state.view.id, songId, direction }, true));
        // The list was drawn again: put the keyboard focus back on the moved song's arrow
        // (the other arrow once it reaches the top or the bottom, where this one is turned off).
        const movedRow = document.querySelector(`tr[data-song-id="${songId}"]`);
        const same = movedRow && movedRow.querySelector(`[data-action="${direction}"]`);
        const other = movedRow && movedRow.querySelector(`[data-action="${direction === 'up' ? 'down' : 'up'}"]`);
        if (same && !same.disabled) same.focus();
        else if (other) other.focus();
        break;
      }
      case 'remove':
        await change(() => api('playlist/remove', { id: state.view.id, songId }, true),
          'Removed "' + title + '" from ' + state.current.name);
        break;
    }
  });
});

// The Queue drawer: remove a song you added, clear them, or play a song from "Then from".
$('upnext').addEventListener('click', (e) => {
  const q = e.target.closest('[data-q]');
  if (q && q.dataset.q === 'remove') return run(() => change(() => api('queue/remove', { index: q.dataset.index }, true), 'Removed from the queue'));
  if (q && q.dataset.q === 'clear') return run(() => change(() => api('queue/clear', {}, true), 'Queue cleared'));
  const row = e.target.closest('[data-play-song]');
  if (row) run(() => cardAction(row));
});

/** Shows the "Add to playlist" pop-up with one button per playlist. */
function addToPlaylist(songId) {
  const mine = state.playlists.filter((p) => !p.builtIn);
  if (!mine.length) {
    toast('Make a playlist first: All Playlists, then New playlist');
    return;
  }
  $('add-choices').innerHTML = mine.map((p) =>
    `<button value="${p.id}" class="choice">${esc(p.name)}</button>`).join('');

  const dialog = $('add-dialog');
  dialog.returnValue = '';
  dialog.showModal();
  return new Promise((resolve) => {
    dialog.addEventListener('close', () => {
      const id = Number(dialog.returnValue);
      if (!dialog.returnValue || isNaN(id)) return resolve();
      run(() => change(() => api('playlist/add', { id, songId }, true),
        'Added to ' + mine.find((p) => p.id === id).name)).then(resolve);
    }, { once: true });
  });
}

/** Shows the name pop-up. Resolves with the typed name, or null if cancelled. */
function askName(title, value) {
  $('name-dialog-title').textContent = title;
  $('name-input').value = value;
  const dialog = $('name-dialog');
  dialog.returnValue = '';
  dialog.showModal();
  return new Promise((resolve) => {
    dialog.addEventListener('close', () => {
      resolve(dialog.returnValue === 'ok' ? $('name-input').value : null);
    }, { once: true });
  });
}

async function newPlaylist() {
  const name = await askName('New playlist', '');
  if (name === null) return;
  const p = await api('playlist/create', { name }, true);
  await openNewPlaylist(p.id, 'Created ' + p.name + '. Add songs from Library with the + button.');
}

/** Smart Mixes: Java picks the songs (SmartMix and its subclasses) and makes the playlist. */
async function makeMix(type, value) {
  const p = await api('mix/make', { type, value }, true);
  await openNewPlaylist(p.id, 'Made ' + p.name + ' with ' + plural(p.count, 'song'));
}

// Import: the chosen file goes to Java as it is. Java checks it (PlaylistFile) and makes the playlist,
// or answers with an error that says which line is wrong.
$('import-file').addEventListener('change', () => run(async () => {
  const file = $('import-file').files[0];
  $('import-file').value = '';                     // so choosing the same file again works too
  if (!file) return;
  const r = await api('playlist/import', {}, true, file);
  let message = 'Imported ' + r.playlist.name + ' with ' + plural(r.playlist.count, 'song');
  if (r.skipped.length) {
    message += '. Skipped ' + plural(r.skipped.length, 'song') + ' not in your library: ' + r.skipped.slice(0, 2).join(', ')
      + (r.skipped.length > 2 ? ' and ' + (r.skipped.length - 2) + ' more' : '');
  }
  await openNewPlaylist(r.playlist.id, message);
}));

$('new-playlist').addEventListener('click', () => run(newPlaylist));     // "+ New" in the sidebar

$('rename-btn').addEventListener('click', () => run(async () => {
  const name = await askName('Rename playlist', state.current.name);
  if (name === null) return;
  await change(() => api('playlist/rename', { id: state.view.id, name }, true), 'Renamed to ' + name.trim());
}));

// No "are you sure?" here: the message that follows has an Undo button.
$('delete-btn').addEventListener('click', () => run(async () => {
  const name = state.current.name;
  await change(() => api('playlist/delete', { id: state.view.id }, true), 'Deleted ' + name);
}));

$('shuffle-btn').addEventListener('click', () => run(async () => {
  $('sort-field').value = '';          // no longer sorted
  await change(() => api('playlist/shuffle', { id: state.view.id }, true), 'Shuffled ' + state.current.name);
}));

// Sorting: picking a field sorts straight away; the arrow button flips the order (and re-sorts if a field is picked).
function sortNow() {
  const field = $('sort-field').value;
  if (!field) return Promise.resolve();
  return run(() => change(() => api('playlist/sort', { id: state.view.id, field, order: $('sort-order-btn').dataset.order }, true)));
}

$('sort-field').addEventListener('change', sortNow);

$('sort-order-btn').addEventListener('click', () => {
  const b = $('sort-order-btn');
  const desc = b.dataset.order === 'asc';
  b.dataset.order = desc ? 'desc' : 'asc';
  b.classList.toggle('desc', desc);
  b.title = desc ? 'Descending: Z to A, high to low' : 'Ascending: A to Z, low to high';
  b.setAttribute('aria-label', desc ? 'Descending' : 'Ascending');
  sortNow();
});

// Search: ask Java again a moment after you stop typing.
let searchTimer = 0;
$('search').addEventListener('input', () => {
  clearTimeout(searchTimer);
  searchTimer = setTimeout(() => run(loadView), 200);
});

// Header Play button: start the open list from its first song, or pause / carry on if it is already playing.
// History is not a playlist, so its songs play from Library.
$('play-all-btn').addEventListener('click', () => run(async () => {
  if (isOpenListPlaying() && audio.getAttribute('src')) return togglePlay();
  if (state.firstSongId === null) return toast('No songs here yet');
  const playlistId = state.view.type === 'playlist' ? state.view.id : -1;
  await playerAction('player/play', { playlistId, songId: state.firstSongId });
}));

$('clear-recent-btn').addEventListener('click', () => run(async () => {
  $('search').value = '';
  await change(() => api('recent/clear', {}, true), 'History cleared (play counts and insights are kept)');
}));

$('undo-btn').addEventListener('click', () => run(undo));
$('toast-undo').addEventListener('click', () => {
  $('toast').hidden = true;
  run(undo);
});

// Player buttons.
$('play-btn').addEventListener('click', togglePlay);
$('next-btn').addEventListener('click', () => run(() => playerAction('player/next')));
$('prev-btn').addEventListener('click', () => run(() => playerAction('player/previous')));

$('now-like').addEventListener('click', () => run(() => change(() => api('like', { songId: state.player.song.id }, true))));

$('repeat-btn').addEventListener('click', () => run(async () => {
  const order = ['off', 'all', 'one'];
  const mode = order[(order.indexOf(state.player.repeat) + 1) % order.length];
  state.player = await api('player/repeat', { mode }, true);
  showRepeat(mode);
  await loadQueue();                   // with repeat on, "Next from" carries on from the top
}));

$('seek').addEventListener('input', () => {
  setFill($('seek'), $('seek').value / 100);
  if (isFinite(audio.duration)) audio.currentTime = ($('seek').value / 100) * audio.duration;
});

// Volume and mute. Both are remembered in the browser (localStorage) for the next visit.
function showVolume() {
  const silent = audio.muted || audio.volume === 0;
  setFill($('volume'), audio.muted ? 0 : audio.volume);
  $('mute-btn').classList.toggle('is-muted', silent);
  $('mute-btn').title = silent ? 'Unmute' : 'Mute';
  $('mute-btn').setAttribute('aria-label', $('mute-btn').title);
  try {
    localStorage.setItem('vybe-volume', String(audio.volume));
    localStorage.setItem('vybe-muted', audio.muted ? '1' : '0');
  } catch (e) { /* storage blocked: the volume just isn't remembered */ }
}

$('volume').addEventListener('input', () => {
  audio.volume = Number($('volume').value);
  audio.muted = false;                 // moving the slider turns the sound back on
  showVolume();
});

$('mute-btn').addEventListener('click', () => {
  if (audio.muted || audio.volume === 0) {
    audio.muted = false;
    if (audio.volume === 0) audio.volume = $('volume').value = 0.5;
  } else {
    audio.muted = true;
  }
  showVolume();
});

{
  let saved = 0.8;
  let muted = false;
  try {
    const v = parseFloat(localStorage.getItem('vybe-volume'));
    if (v >= 0 && v <= 1) saved = v;
    muted = localStorage.getItem('vybe-muted') === '1';
  } catch (e) { /* storage blocked: use the defaults */ }
  audio.volume = $('volume').value = saved;
  audio.muted = muted;
  showVolume();
}

// Chart tooltips: on hover and on keyboard focus.
$('content').addEventListener('pointermove', (e) => {
  const el = e.target.closest('[data-tip]');
  if (el) showTip(el, e.clientX, e.clientY);
  else $('chart-tip').hidden = true;
});
$('content').addEventListener('pointerleave', () => { $('chart-tip').hidden = true; });
$('content').addEventListener('focusin', (e) => {
  const el = e.target.closest('[data-tip]');
  if (!el) return;
  const r = el.getBoundingClientRect();
  showTip(el, r.left + r.width / 2, r.top + 8);
});
$('content').addEventListener('focusout', () => { $('chart-tip').hidden = true; });
$('main').addEventListener('scroll', () => { $('chart-tip').hidden = true; });

// Keyboard shortcuts: Space = play / pause, Shift + Right / Left = next / previous, / = search, Ctrl + Z = undo.
// They are ignored while you type in a box or a pop-up is open.
document.addEventListener('keydown', (e) => {
  const target = e.target instanceof Element ? e.target : document.body;
  if (target.closest('input, select, textarea') || document.querySelector('dialog[open]')) return;

  if ((e.ctrlKey || e.metaKey) && !e.shiftKey && e.key.toLowerCase() === 'z') {
    e.preventDefault();
    run(undo);
    return;
  }
  if (e.ctrlKey || e.metaKey || e.altKey) return;

  if (e.key === ' ' && !target.closest('button, a, [tabindex]')) {   // on a button, Space presses that button
    e.preventDefault();
    togglePlay();
  } else if (e.shiftKey && e.key === 'ArrowRight') {
    e.preventDefault();
    run(() => playerAction('player/next'));
  } else if (e.shiftKey && e.key === 'ArrowLeft') {
    e.preventDefault();
    run(() => playerAction('player/previous'));
  } else if (e.key === '/') {
    // On pages without a search box this opens Library first.
    e.preventDefault();
    run(async () => {
      if ($('toolbar').hidden) await go({ type: 'playlist', id: -1 });
      $('search').focus();
    });
  }
});

// Media keys on the keyboard, and the play / next / previous buttons of the operating system's media pop-up.
if ('mediaSession' in navigator) {
  const handlers = {
    play: () => { if (audio.paused) togglePlay(); },
    pause: () => audio.pause(),
    nexttrack: () => run(() => playerAction('player/next')),
    previoustrack: () => run(() => playerAction('player/previous')),
  };
  for (const [action, handler] of Object.entries(handlers)) {
    try { navigator.mediaSession.setActionHandler(action, handler); } catch (e) { /* not supported here */ }
  }
}

// Start: whatever was playing last time, the page named in the address (Home if none), the queue and undo.
run(async () => {
  await loadPlaylists();
  applyPlayer(await api('player'), false);
  await Promise.all([openView(viewFromHash()), loadQueue(), refreshUndo()]);
});
