# VYBE

Team: Manan Wadhwa, Prabhashish Singh, Noor Anami
Roll no:2510993482, 2510993483, 2510993807

A music playlist app with a **Java** backend (all the logic and data) and an
**HTML / CSS / JavaScript** frontend (the screen). No frameworks. Data is stored in a **SQL database (SQLite)**.
Two things are not our own code: the SQLite JDBC driver in `lib/` (Java needs a driver to talk to any SQL database)
and the font in `web/fonts/`, Inter (free, SIL Open Font License).

## How to run

Needs Java 22 or newer (tested on Java 26).

```
cd C:\fornoor
java --enable-native-access=ALL-UNNAMED -cp "lib/*" java/Main.java
```

Then open <http://localhost:8080>. Or just double-click `run.bat`.
That shows the start page; **Start listening** opens the player (`/app.html`), which opens on its Home page.
The `-cp "lib/*"` part is needed so Java can find the SQLite driver; `--enable-native-access` only hides a harmless warning.

Older Java (17 to 21): compile first, then run:

```
javac -cp "lib/*" -d out java/*.java
java --enable-native-access=ALL-UNNAMED -cp "out;lib/*" Main
```

Use a current Edge, Chrome or Firefox.

## Terminal version (no sound)

The same app also runs as text commands in the terminal. It uses the same Java logic and the same
database, so playlists you make there show up on the website and the other way round.

```
java --enable-native-access=ALL-UNNAMED -cp "lib/*" java/Main.java cli
```

Or double-click `run-cli.bat`. Type `help` to see the commands, for example:

```
vybe> playlists
vybe> new Road Trip
vybe> add 5 1 2 3          (add songs #1, #2, #3 to playlist 5)
vybe> sort 5 title desc
vybe> play 5 2
vybe> next
vybe> undo                 (undo the last change)
vybe> stats                (listening stats)
```

`play`, `next` and `prev` move through the playlist and count plays, but nothing is heard.
Run only one version at a time: the website keeps its data in memory, so if both are open, the website
would overwrite changes made in the terminal. If that happens, restart the website to pick up the terminal's changes.

## The songs

The library is the 30 songs listed in `songs/Songs.txt` (`SAMPLE_SONGS` in `DataStore.java`):

| Song | Artist | Album | Genre |
|---|---|---|---|
| What Do You Mean? | Justin Bieber | Purpose (2015) | Pop |
| Die For You | The Weeknd | Starboy (2016) | R&B |
| Blinding Lights | The Weeknd | After Hours (2020) | Synth-pop |
| Bure Din | Seedhe Maut | not confirmed | Hip-hop |
| Tu Aake Dekhle | King | The Carnival (2020) | Hip-hop |
| Call Out My Name | The Weeknd | My Dear Melancholy, (2018) | R&B |
| Ivy | Frank Ocean | Blonde (2016) | R&B |
| Attention | Charlie Puth | Voicenotes (2018) | Pop |
| Treat You Better | Shawn Mendes | Illuminate (2016) | Pop |
| Die With A Smile | Lady Gaga, Bruno Mars | Mayhem (2025) | Pop |
| APT. | ROSÉ, Bruno Mars | Rosie (2024) | Pop |
| Espresso | Sabrina Carpenter | Short n' Sweet (2024) | Pop |
| Perfect | Ed Sheeran | ÷ (Divide) (2017) | Pop |
| Until I Found You | Stephen Sanchez | Easy on My Eyes (2022) | Pop |
| BIRDS OF A FEATHER | Billie Eilish | Hit Me Hard and Soft (2024) | Pop |
| Levitating | Dua Lipa, DaBaby | Future Nostalgia (2020) | Pop |
| good 4 u | Olivia Rodrigo | SOUR (2021) | Pop |
| Heat Waves | Glass Animals | Dreamland (2020) | Indie |
| Dandelions | Ruth B. | Safe Haven (2017) | Pop |
| Beggin' | Måneskin | Chosen (2017) | Rock |
| As It Was | Harry Styles | Harry's House (2022) | Synth-pop |
| Night Changes | One Direction | Four (2014) | Pop |
| Kiss Me More | Doja Cat, SZA | Planet Her (2021) | Pop |
| Let Me Down Slowly | Alec Benjamin | Narrated for You (2018) | Pop |
| I Wanna Be Yours | Arctic Monkeys | AM (2013) | Indie |
| Sweater Weather | The Neighbourhood | I Love You. (2013) | Indie |
| Starboy | The Weeknd, Daft Punk | Starboy (2016) | R&B |
| Señorita | Shawn Mendes, Camila Cabello | Romance (2019) | Pop |
| Cruel Summer | Taylor Swift | Lover (2019) | Synth-pop |
| End of Beginning | Djo | Decide (2022) | Indie |

**Adding the real audio and covers:** put the files in the `songs` folder, named after the song
(for example `blinding-lights.mp3` and `blinding-lights.jpg`). The full list of names is in
`songs/HOW-TO-ADD-FILES.txt`. Refresh the page and the song plays for real, with seeking
and volume. Its real length is saved automatically.
A song without an audio file can still be added to playlists; the page says it has no audio when you play it.

The audio and cover files are not included in the project; use files you are allowed to use.
Lyrics are not shown (they are not part of the project).

## The six required features

| Required feature | Where in Java | How |
|---|---|---|
| Add and remove songs from playlists | `MusicEngine.addSong / removeSong` (+ create / rename / delete playlists) | `ArrayList` of song ids per playlist |
| Next and previous songs | `PlaybackState.next / previous / play` | position of the current song in the active playlist |
| Shuffle playlist order | `MusicEngine.shuffle` | `Collections.shuffle` reorders the playlist |
| Recently played songs | `PlaybackState.recordPlay / recentSongs` | `ArrayDeque`, newest first, no duplicates, last 20 |
| Search by title or artist | `MusicEngine.songsOf(id, query)` | case-insensitive match on title or artist |
| Sort by different criteria | `MusicEngine.sort` | a `Comparator` per field: title, artist, album, genre, year, length, most played, date added; ascending or descending |

## Extra features

| Feature | Where in Java | Data structure / idea |
|---|---|---|
| "Play next" queue | `PlaybackState.queueAdd / queueRemove / queueClear / upNext` | `ArrayDeque` used as a FIFO queue; queued songs play first, then the playlist carries on from where it was |
| Repeat off / all / one | `PlaybackState.next(auto)`, `setRepeat` | wraps round the list |
| Liked songs | `MusicEngine.toggleLike` | a built-in playlist |
| **Undo** (new) | `UndoHistory`, `MusicEngine.undo` (`/api/undo`, `undo` in the terminal) | a **stack** (`ArrayDeque` with push / pop): before each change a copy of the playlists and likes is pushed; Undo pops the newest and puts it back. Last 20 steps, oldest dropped first |
| **Listening stats** (new) | `ListeningStats`, `MusicEngine.stats` (`/api/stats`, `stats` in the terminal) | a log of every play (`ArrayDeque`, newest at the back, last 2000) and **`HashMap` counting** (`merge`) per artist, genre, day and time of day, then sorted with a `Comparator` |
| Clear recently played | `PlaybackState.recentClear` (`/api/recent/clear`, `clear-recent` in the terminal) | empties the `ArrayDeque`; play counts and stats are kept, and Undo brings it back |
| Home page: most played | `MusicEngine.topSongs` (`/api/home` via `Json.home`, `top` in the terminal) | every song with plays, sorted by a `Comparator` (most plays first, then title) |
| Real audio and covers | `MediaFiles` | finds each song's files in `songs/` by name; streams them in pieces (HTTP Range) so the browser can seek |
| Saving (SQL database) | `DataStore` | SQLite database `data/music.db` through JDBC; each save is one transaction |

## The look

A dark blue theme, laid out like a streaming app. All the colours are set once at the top of `style.css`:

- **Three parts:** a sidebar on the left (Home, All Songs, Liked Songs, Recently Played, Stats, All Playlists and
  your own playlists, each with a coloured letter tile and its number of songs), the open page in the middle, and
  the player bar along the bottom. The page you are on is lit up in the sidebar.
- **Navy and blue.** The page is a deep navy (`#0b1120`), panels a little lighter, and one blue (`#4d8dff`) with a
  sky-blue partner (`#38bdf8`) for the play buttons, sliders, the song that is playing and the Stats charts.
  Buttons with white words on them use a deeper blue, so the words always read well.
- **Each page starts with a banner** that fades from blue into the page: the cover, the page's name, a line about it
  and a big round Play button.
- **Up next is a drawer.** The *Up next* button in the player bar slides in a panel from the right with the queue and
  the rest of the playlist. It is an HTML `popover`, so the browser opens and closes it (a click outside or `Esc`
  closes it); no JavaScript is needed for that. The number on the button is how many songs are queued.
- **On a phone** the sidebar becomes a row of links along the top, and the player bar keeps only the cover, the title,
  previous / play / next and Up next.

**The start page** (`index.html`) introduces VYBE: a wall of your album covers, the number of songs, playlists and
minutes (asked from Java), the six features, and buttons into the player. The VYBE logo in the player leads back to it.

**Home** is the first thing the player shows: a greeting, a tile for every playlist (click it to open it, or use its round
button to play it from the top), and rows of recently played and most played songs (click a card to play it).
**Playlists** shows every playlist as a card with a collage of its covers, and a card to make a new one.
**Songs, Liked, History and each playlist** show a song list (with Shuffle, Sort, Rename, Delete and a search box).
Click a song to play it. Each song row has icon buttons to like it, add it to a playlist, queue it, or remove it from the playlist
(point at a button to see what it does). **Stats** shows minutes played, top song, plays in the last 7 days,
your favourite time of day, a chart of plays per day and top artists and genres (each chart can also be shown as a table).
The page you are on is in the address (`#stats`, `#playlist/3`), so the browser's Back button works.

Picking a field in the Sort dropdown sorts the list straight away; the arrow next to it flips between ascending and descending.
The search box and sort controls stay at the top while you scroll.

Small extras on the page (they only change the screen, so they live in `app.js`):

- **Sleep timer** (new): the moon button stops the music in 15, 30 or 45 minutes, an hour, or at the end of the song.
  The volume fades out over a few seconds first, and a countdown shows next to the volume.
- **Undo button and Ctrl + Z** (new): the button shows what it would undo; messages about a change
  ("Removed ... from Pop Hits") carry their own Undo button. Deleting a playlist and clearing history no longer ask
  "are you sure?", because they can be undone.
- **Play button in the page header**: plays the open list from its first song, or pauses it if that list is already playing.
- **Heart next to the playing song** in the player bar: like or unlike it.
- **Keyboard shortcuts**: `Space` play / pause, `Shift + →` next, `Shift + ←` previous, `/` search, `Ctrl + Z` undo.
  The keyboard's media keys and the system's media controls work too.
- **Mute button** next to the volume; volume and mute are remembered by the browser for next time.
- The browser tab shows the song that is playing.

## How the parts fit together

```
 Browser (web/)                      Java (java/)
 +-----------------+  HTTP + JSON   +-----------+     +----------------------------------+
 | app.html        |  <---------->  |  Server   | --> | MusicEngine  (playlists, search, |
 | app.js          |                |  Json     |     |   sort, shuffle, likes, undo)    |
 | (draws, no      |                +-----------+     |    +-- Library      (songs)      |
 |  playlist logic)|                      |           |    +-- PlaybackState (player)    |
 +-----------------+                      |           |    +-- UndoHistory  (stack)      |
                                          v           |    +-- ListeningStats (play log) |
                                                      +----------------------------------+
                                     MediaFiles                      |
                                  (songs/ audio+covers)              v
                                                               DataStore -> data/music.db (SQLite)
```

**One request, step by step: pressing Next**

1. `app.js` calls `api('player/next', {}, true)`, which sends `POST /api/player/next`.
2. `Server` finds the route and calls `engine.next(false)`, which calls `PlaybackState.next`.
3. `PlaybackState` takes the first song from the queue, or moves one place along the playlist,
   and records the play in the recently played list.
4. `DataStore.save` writes the new state to `data/music.db`.
5. `Json.player` turns the result into JSON; `app.js` (`applyPlayer`) loads the song's audio file and updates the
   player bar.

## The database

`data/music.db` is a SQLite file created on first run with the sample songs and playlists. `DataStore` talks to it
through JDBC (`java.sql`).

**New sample songs reach an existing library.** On every start, `DataStore.load` calls `addMissingSamples`: any song in
`SAMPLE_SONGS` whose title and artist are not in the database yet is added with the next free id (the highest id + 1),
and the database is saved. Songs already there, playlists, likes and stats are left exactly as they were, so adding a
song to the list never means deleting `music.db`. The sample playlists are only made on first run.

| Table | Columns | Holds |
|---|---|---|
| `songs` | id, title, artist, album, genre, year, duration, play_count, liked | every song |
| `playlists` | id, name | playlists (negative ids are All Songs / Liked Songs) |
| `playlist_songs` | playlist_id, position, song_id, added_at | the songs of each playlist; `position` is the play order |
| `recent` | position, song_id | recently played, position 0 = newest |
| `queue_items` | position, song_id | the "play next" queue, position 0 = plays next |
| `state` | key, value | repeat mode, current song, active playlist |
| `plays` | position, song_id, played_at | the stats log: one row per play, position 0 = oldest (new in version 2) |

While the app runs, the lists live in memory (fast next / previous, sort, shuffle). `load` reads the tables once at start-up,
and `save` rewrites them in one transaction after every change, so a crash never leaves half-saved data.
Queries use `PreparedStatement` with `?` placeholders. To reset everything, stop the app and delete `data/music.db`.

## Tests

```
java --enable-native-access=ALL-UNNAMED -cp "lib/*" java/Tests.java
```

Plain Java (no test library; the SQLite driver is used for the save / load test). Each test starts from a fresh engine with all the sample songs and prints PASS or FAIL.
Tests count the songs in `SAMPLE_SONGS` instead of assuming a number, so they keep passing when songs are added.
The 24 tests cover add / remove, next / previous with every repeat mode, the FIFO queue, shuffle, recently played
(and clearing it), search, every sort field, liked songs, most played, undo (every kind of change, the order steps
come off the stack, the 20-step limit), listening stats (totals, top artists and genres, plays per day, favourite
time), a save / load round trip, and a new sample song joining an existing library without changing anything else.

## Files

```
java/   Main.java             starts the website, or the terminal version with "cli"
        MusicEngine.java      playlists, search, sort, shuffle, likes: the one class the server talks to
        Library.java          all songs
        PlaybackState.java    current song, next / previous, repeat, queue, recently played
        UndoHistory.java      the undo stack (new)
        ListeningStats.java   the play log and the numbers for the Stats page (new)
        Song.java, Playlist.java   the data classes
        DataStore.java        saves / loads the SQLite database (JDBC), sample songs
        Server.java           small web server (JDK built-in) + the /api routes
        Json.java             turns data into JSON for the page
        MediaFiles.java       real audio and covers from the songs folder
        Cli.java              the terminal version (typed commands, no sound)
        Tests.java            24 tests (see Tests above)
web/    index.html            the start page
        app.html              the player's page layout: sidebar, the open page, the player bar, the Up next drawer
        css/style.css         the design (one dark blue theme), shared by both pages
        css/landing.css       the start page's layout
        js/app.js             the whole player: calls Java, draws the pages, plays the audio, sleep timer
        js/landing.js         fills the start page with covers and numbers from Java
        fonts/                Inter font and its licence
songs/  Songs.txt (the list), HOW-TO-ADD-FILES.txt, and your audio / cover files
data/   music.db is created on first run; delete it to reset to the sample data
lib/    SQLite JDBC driver (sqlite-jdbc) and its logging jars
```

The JavaScript holds no playlist logic. Every action calls Java and redraws from the reply.
