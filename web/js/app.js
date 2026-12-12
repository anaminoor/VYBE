// app.js - the whole web page.
//
// The page holds no playlist logic. Every action calls the Java server (/api/...),
// and the page redraws itself from the JSON that Java sends back.
//
// Sections:
//   1. Talking to Java       api()
//   2. Small helpers         $, esc, formatTime, toast
//   3. Sidebar               the list of playlists
//   4. Main area             Home page, songs of a playlist, recently played, queue
//   5. Player                the <audio> element, play / next / previous / repeat
//   6. Buttons and events    what happens when you click things

// ==================================================================== 1. Talking to Java

/** Calls /api/<route>. Changes use POST; reading uses GET. Throws an Error with Java's message if it fails. */
async function api(route, params = {}, post = false) {
  const query = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && value !== '') query.set(key, value);
  }
  const url = '/api/' + route + (query.toString() ? '?' + query : '');

  let response;
  try {
    response = await fetch(url, { method: post ? 'POST' : 'GET' });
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

/** 225 -> "3:45" */
function formatTime(seconds) {
  seconds = Math.max(0, Math.floor(seconds || 0));
  return Math.floor(seconds / 60) + ':' + String(seconds % 60).padStart(2, '0');
}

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

/** Line icons drawn with SVG paths (24 x 24), used on the song rows. */
const ICONS = {
  heart: '<path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.7l-1-1.1a5.5 5.5 0 0 0-7.8 7.8L12 21.2l8.8-8.8a5.5 5.5 0 0 0 0-7.8z"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  queue: '<path d="M3 6h13M3 12h9M3 18h9"/><path d="M16 13.5v7l5-3.5z"/>',
  remove: '<path d="M18 6 6 18M6 6l12 12"/>',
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

let toastTimer = 0;
function toast(message) {
  const box = $('toast');
  box.textContent = message;
  box.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { box.hidden = true; }, 2800);
}

/** Runs an action and shows any error from Java as a message instead of failing silently. */
async function run(action) {
  try {
    await action();
  } catch (e) {
    toast(e.message);
  }
}

// ==================================================================== 3. Sidebar

const state = {
  view: { type: 'home' },               // what the main area shows: home | playlist | recent | queue
  playlists: [],                        // every playlist (summary only)
  current: null,                        // the playlist shown right now (with its songs)
  player: null,                         // what Java says is playing
  firstSongId: null,                    // first song of the open list, for the banner's Play button
};

async function loadSidebar() {
  const data = await api('playlists');
  state.playlists = data.playlists;

  const mine = state.playlists.filter((p) => !p.builtIn);
  $('playlist-list').innerHTML = mine.length
    ? mine.map((p) => `<li><button data-view="playlist" data-id="${p.id}">
          <span class="dot" style="--hue:${hueFor(p.id)}">${esc(p.name.charAt(0))}</span>
          <span>${esc(p.name)}</span> <span class="count">${p.count}</span></button></li>`).join('')
    : '<li class="muted empty">No playlists yet</li>';

  markActiveInSidebar();
}

function markActiveInSidebar() {
  document.querySelectorAll('.sidebar button[data-view]').forEach((b) => {
    const v = state.view;
    const same = b.dataset.view === v.type && (v.type !== 'playlist' || Number(b.dataset.id) === v.id);
    b.classList.toggle('active', same);
  });
}

// ==================================================================== 4. Main area

/** Opens a page in the main area: { type: 'home' }, { type: 'playlist', id }, { type: 'recent' } or { type: 'queue' }. */
async function openView(view) {
  state.view = view;
  $('search').value = '';
  $('sort-field').value = '';          // a new list: we don't know how it is sorted
  markActiveInSidebar();
  await loadView();
}

/** Asks Java for the open list again and redraws it. */
async function loadView() {
  const v = state.view;
  const q = $('search').value;
  $('toolbar').hidden = v.type === 'home';
  $('search').parentElement.hidden = v.type === 'queue';
  $('list-actions').hidden = v.type !== 'playlist';
  $('clear-recent-btn').hidden = v.type !== 'recent';
  $('play-all-btn').hidden = v.type === 'queue' || v.type === 'home';

  let songs = [];
  if (v.type === 'home') {
    const data = await api('home');
    const playing = state.player && state.player.song;
    setBanner('Home', greeting(), data.songCount + ' songs · ' + data.playlistCount + ' playlists · pick up where you left off',
      260, playing, '♪');
    $('content').innerHTML = homeHtml(data);
  } else if (v.type === 'playlist') {
    const p = await api('playlist', { id: v.id, q });
    state.current = p;
    songs = p.songs;
    setBanner(p.builtIn ? 'Collection' : 'Playlist', p.name,
      p.count + ' songs · ' + formatTime(p.duration), hueFor(p.id), p.songs.find((s) => s.cover));
    $('rename-btn').hidden = p.builtIn;
    $('delete-btn').hidden = p.builtIn;
    $('content').innerHTML = songTable(p.songs, !p.builtIn);
  } else if (v.type === 'recent') {
    const data = await api('recent', { q });
    songs = data.songs;
    setBanner('History', 'Recently Played', 'Newest first, up to 20 songs', 200, data.songs[0]);
    $('content').innerHTML = songTable(data.songs, false);
    $('clear-recent-btn').disabled = !data.songs.length && !q;
  } else {
    const data = await api('queue');
    setBanner('Up next', 'Queue', 'Songs you add with "Queue" play first, then the playlist carries on',
      150, data.current);
    $('content').innerHTML = queueHtml(data);
  }
  state.firstSongId = songs.length ? songs[0].id : null;
  $('play-all-btn').disabled = !songs.length;
  highlightPlaying();
}

/** The coloured banner at the top: a big cover (or a letter), the kind of list, its name and a line of info. */
function setBanner(kind, title, info, hue, coverSong, letter = title.charAt(0)) {
  $('list-kind').textContent = kind;
  $('list-title').textContent = title;
  $('list-info').textContent = info;
  document.querySelector('.banner').style.setProperty('--hue', hue);
  $('list-cover').innerHTML = coverSong && coverSong.cover
    ? `<img src="${esc(coverSong.cover)}" alt="">`
    : `<span>${esc(letter)}</span>`;
}

// ---- Home page

function greeting() {
  const hour = new Date().getHours();
  if (hour < 5) return 'Good night';
  if (hour < 12) return 'Good morning';
  if (hour < 17) return 'Good afternoon';
  return 'Good evening';
}

/**
 * The Home page: a tile per playlist (click to open, round button to play it),
 * then rows of recently played and most played songs (click a card to play it).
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
          <span class="muted">${p.count} ${p.count === 1 ? 'song' : 'songs'}</span>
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
        <h3>Recently played</h3>
        ${data.recent.length ? '<button class="small" data-open-view="recent">Show all</button>' : ''}
      </div>
      ${cards(data.recent, 'Songs you play will show up here.')}
    </section>
    <section class="home-section">
      <div class="section-head"><h3>Your most played</h3></div>
      ${cards(data.top, 'Play a few songs and your favourites will show up here.')}
    </section>`;
}

/** A click on the Home page: open a playlist, play a playlist, play a song, or open Recently Played. */
async function homeAction(el) {
  const d = el.dataset;
  if (d.playList !== undefined) {
    const id = Number(d.playList);
    const p = state.player;
    if (p && p.song && p.playlistId === id && audio.getAttribute('src')) return togglePlay();   // already playing
    if (!d.first) return toast('No songs in this playlist yet');
    await playerAction('player/play', { playlistId: id, songId: d.first });
  } else if (d.openList !== undefined) {
    await openView({ type: 'playlist', id: Number(d.openList) });
  } else if (d.playSong !== undefined) {
    const p = state.player;
    if (p && p.song && p.song.id === Number(d.playSong) && audio.getAttribute('src')) return togglePlay();
    await playerAction('player/play', { playlistId: -1, songId: d.playSong });   // plays on through All Songs
  } else if (d.openView) {
    await openView({ type: d.openView });
  }
}

/** A table of songs. canRemove adds a "Remove" button (only in your own playlists). */
function songTable(songs, canRemove) {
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
      <td class="hide-small">${esc(s.album)}</td>
      <td class="hide-small">${s.plays}</td>
      <td>${formatTime(s.duration)}</td>
      <td class="row-actions">
        <button data-action="like" class="icon-btn${s.liked ? ' liked' : ''}" title="${s.liked ? 'Unlike' : 'Like'}" aria-label="${s.liked ? 'Unlike' : 'Like'}">${icon('heart')}</button>
        <button data-action="add" class="icon-btn" title="Add to a playlist" aria-label="Add to a playlist">${icon('plus')}</button>
        <button data-action="queue" class="icon-btn" title="Play next (add to queue)" aria-label="Play next">${icon('queue')}</button>
        ${canRemove ? `<button data-action="remove" class="icon-btn danger" title="Remove from this playlist" aria-label="Remove from this playlist">${icon('remove')}</button>` : ''}
      </td>
    </tr>`).join('');
  return `<table class="songs">
      <thead><tr><th>#</th><th>Title</th><th class="hide-small">Album</th><th class="hide-small">Plays</th><th>Length</th><th></th></tr></thead>
      <tbody>${rows}</tbody>
    </table>`;
}

function queueHtml(data) {
  const now = data.current
    ? `<p><strong>${esc(data.current.title)}</strong> · <span class="muted">${esc(data.current.artist)}</span></p>`
    : '<p class="muted">Nothing is playing.</p>';

  const queued = data.queued.length
    ? '<ol class="simple">' + data.queued.map((s, i) => `
        <li>${esc(s.title)} <span class="muted">· ${esc(s.artist)}</span>
          <button data-action="unqueue" data-index="${i}" class="small danger">Remove</button></li>`).join('') + '</ol>'
      + '<button data-action="clear-queue" class="small">Clear queue</button>'
    : '<p class="muted">Empty. Use the "Queue" button on any song.</p>';

  const next = data.next.length
    ? '<ol class="simple">' + data.next.map((s) => `<li>${esc(s.title)} <span class="muted">· ${esc(s.artist)}</span></li>`).join('') + '</ol>'
    : '<p class="muted">End of the playlist.</p>';

  return `<section class="box"><h3>Now playing</h3>${now}</section>
          <section class="box"><h3>Play next (${data.queued.length})</h3>${queued}</section>
          <section class="box"><h3>Then from ${esc(data.playlistName)}</h3>${next}</section>`;
}

/** Marks the row of the song that is playing, and the banner if the open list is the one playing. */
function highlightPlaying() {
  const id = state.player && state.player.song ? state.player.song.id : -1;
  document.querySelectorAll('tr[data-song-id]').forEach((row) => {
    row.classList.toggle('playing', Number(row.dataset.songId) === id);
  });
  document.querySelector('.banner').classList.toggle('active-list', isOpenListPlaying());

  // Home page: the card of the playing song, and the tile of the playlist it plays from.
  document.querySelectorAll('.card[data-play-song]').forEach((card) => {
    card.classList.toggle('playing', Number(card.dataset.playSong) === id);
  });
  const listId = state.player && state.player.song ? state.player.playlistId : null;
  document.querySelectorAll('.quick[data-list-id]').forEach((tile) => {
    tile.classList.toggle('active-list', Number(tile.dataset.listId) === listId);
  });
}

/** True if the player is moving through the playlist that is open in the main area. */
function isOpenListPlaying() {
  const p = state.player;
  return state.view.type === 'playlist' && !!p && !!p.song && p.playlistId === state.view.id;
}

// ==================================================================== 5. Player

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

  $('now-title').textContent = song ? song.title : 'Nothing playing';
  $('now-artist').textContent = song ? song.artist + ' · from ' + player.playlistName : '';
  $('now-cover').innerHTML = coverHtml(song, 'now-art');
  showRepeat(player.repeat);
  showNowLike();
  $('time-total').textContent = formatTime(song ? song.duration : 0);
  $('time-now').textContent = '0:00';
  setFill($('seek'), 0);
  updateMediaSession(song);
  updatePlayButton();
  highlightPlaying();
}

/**
 * The play buttons show play or pause (CSS swaps the two icons using the body class),
 * and the browser tab shows the song while it plays.
 */
function updatePlayButton() {
  document.body.classList.toggle('is-playing', !audio.paused);   // also makes the little bars move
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

/** The heart next to the playing song: filled if it is liked. */
function showNowLike() {
  const song = state.player && state.player.song;
  const b = $('now-like');
  b.hidden = !song;
  if (!song) return;
  b.classList.toggle('liked', song.liked);
  b.title = song.liked ? 'Unlike' : 'Like';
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
  await loadView();
}

// The song finished by itself: ask Java for the next one (auto = true so "repeat one" replays it).
audio.addEventListener('ended', () => run(() => playerAction('player/next', { auto: true })));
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

// ==================================================================== 6. Buttons and events

// Sidebar: open a list.
document.querySelector('.sidebar').addEventListener('click', (e) => {
  const b = e.target.closest('button[data-view]');
  if (!b) return;
  run(() => openView({ type: b.dataset.view, id: Number(b.dataset.id) }));
});

// Songs: the buttons on a row, or click the row itself to play the song.
$('content').addEventListener('click', (e) => {
  const home = e.target.closest('[data-play-list], [data-open-list], [data-play-song], [data-open-view]');
  if (home) return run(() => homeAction(home));

  const button = e.target.closest('button[data-action]');
  const row = e.target.closest('tr[data-song-id]');
  const songId = row ? Number(row.dataset.songId) : null;

  run(async () => {
    if (!button) {
      if (songId === null) return;
      // In "Recently played" there is no playlist to move through, so play from All Songs.
      const playlistId = state.view.type === 'playlist' ? state.view.id : -1;
      await playerAction('player/play', { playlistId, songId });
      return;
    }

    switch (button.dataset.action) {
      case 'like': {
        const song = await api('like', { songId }, true);
        if (state.player && state.player.song && state.player.song.id === songId) {
          state.player.song.liked = song.liked;     // keep the heart in the player bar in step
          showNowLike();
        }
        break;
      }
      case 'add':
        await addToPlaylist(songId);
        break;
      case 'queue': {
        const p = await api('queue/add', { songId }, true);
        toast('Added to the queue (' + p.queueCount + ' waiting)');
        break;
      }
      case 'remove':
        await api('playlist/remove', { id: state.view.id, songId }, true);
        break;
      case 'unqueue':
        await api('queue/remove', { index: button.dataset.index }, true);
        break;
      case 'clear-queue':
        await api('queue/clear', {}, true);
        break;
    }
    await Promise.all([loadView(), loadSidebar()]);
  });
});

/** Shows the "Add to playlist" pop-up with one button per playlist. */
function addToPlaylist(songId) {
  const mine = state.playlists.filter((p) => !p.builtIn);
  if (!mine.length) {
    toast('Make a playlist first with "+ New"');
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
      run(async () => {
        await api('playlist/add', { id, songId }, true);
        toast('Added to ' + mine.find((p) => p.id === id).name);
      }).then(resolve);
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

$('new-playlist').addEventListener('click', () => run(async () => {
  const name = await askName('New playlist', '');
  if (name === null) return;
  const p = await api('playlist/create', { name }, true);
  await loadSidebar();
  await openView({ type: 'playlist', id: p.id });
}));

$('rename-btn').addEventListener('click', () => run(async () => {
  const name = await askName('Rename playlist', state.current.name);
  if (name === null) return;
  await api('playlist/rename', { id: state.view.id, name }, true);
  await Promise.all([loadView(), loadSidebar()]);
}));

$('delete-btn').addEventListener('click', () => run(async () => {
  if (!confirm('Delete the playlist "' + state.current.name + '"? The songs stay in your library.')) return;
  await api('playlist/delete', { id: state.view.id }, true);
  await loadSidebar();
  await openView({ type: 'playlist', id: -1 });
}));

$('shuffle-btn').addEventListener('click', () => run(async () => {
  await api('playlist/shuffle', { id: state.view.id }, true);
  $('sort-field').value = '';          // no longer sorted
  await loadView();
}));

// Sorting: picking a field sorts straight away; the arrow button flips the order (and re-sorts if a field is picked).
function sortNow() {
  const field = $('sort-field').value;
  if (!field) return Promise.resolve();
  return run(async () => {
    await api('playlist/sort', { id: state.view.id, field, order: $('sort-order-btn').dataset.order }, true);
    await loadView();
  });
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

// Banner Play button: start the open list from its first song, or pause / carry on if it is already playing.
// Recently Played is not a playlist, so its songs play from All Songs.
$('play-all-btn').addEventListener('click', () => run(async () => {
  if (isOpenListPlaying() && audio.getAttribute('src')) return togglePlay();
  if (state.firstSongId === null) return toast('No songs here yet');
  const playlistId = state.view.type === 'playlist' ? state.view.id : -1;
  await playerAction('player/play', { playlistId, songId: state.firstSongId });
}));

$('clear-recent-btn').addEventListener('click', () => run(async () => {
  if (!confirm('Clear your recently played list? Play counts are kept.')) return;
  await api('recent/clear', {}, true);
  $('search').value = '';
  await loadView();
  toast('Recently played cleared');
}));

// Player buttons.
$('play-btn').addEventListener('click', togglePlay);
$('next-btn').addEventListener('click', () => run(() => playerAction('player/next')));
$('prev-btn').addEventListener('click', () => run(() => playerAction('player/previous')));

$('now-like').addEventListener('click', () => run(async () => {
  const song = state.player.song;
  song.liked = (await api('like', { songId: song.id }, true)).liked;
  showNowLike();
  await Promise.all([loadView(), loadSidebar()]);
}));
$('repeat-btn').addEventListener('click', () => run(async () => {
  const order = ['off', 'all', 'one'];
  const mode = order[(order.indexOf(state.player.repeat) + 1) % order.length];
  state.player = await api('player/repeat', { mode }, true);
  showRepeat(mode);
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

// Keyboard shortcuts: Space = play / pause, Shift + Right / Left = next / previous, / = search.
// They are ignored while you type in a box or a pop-up is open.
document.addEventListener('keydown', (e) => {
  if (e.ctrlKey || e.metaKey || e.altKey) return;
  if (e.target.closest('input, select, textarea') || document.querySelector('dialog[open]')) return;

  if (e.key === ' ' && !e.target.closest('button')) {        // on a button, Space presses that button
    e.preventDefault();
    togglePlay();
  } else if (e.shiftKey && e.key === 'ArrowRight') {
    e.preventDefault();
    run(() => playerAction('player/next'));
  } else if (e.shiftKey && e.key === 'ArrowLeft') {
    e.preventDefault();
    run(() => playerAction('player/previous'));
  } else if (e.key === '/') {
    // On pages without a search box (Home, Queue) this opens All Songs first.
    e.preventDefault();
    run(async () => {
      if ($('toolbar').hidden || $('search').parentElement.hidden) await openView({ type: 'playlist', id: -1 });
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

// The table header sticks just below the toolbar, so it needs to know how tall the toolbar is.
new ResizeObserver(() => {
  document.documentElement.style.setProperty('--toolbar-h', $('toolbar').offsetHeight + 'px');
}).observe($('toolbar'));

// Start: load the sidebar, whatever was playing last time, and the Home page.
run(async () => {
  await loadSidebar();
  applyPlayer(await api('player'), false);
  await openView({ type: 'home' });
});
