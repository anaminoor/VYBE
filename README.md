# VYBE

Team: Manan Wadhwa, Prabhashish Singh, Noor Anami
Roll no:2510993482, 2510993483, 2510993807

A music playlist app with a **Java** backend (all the logic and data) and an
**HTML / CSS / JavaScript** frontend (the screen). No frameworks. Data is stored in a **SQL database (SQLite)**.
Two things are not our own code: the SQLite JDBC driver in `lib/` (Java needs a driver to talk to any SQL database)
and the font in `web/fonts/`, Space Grotesk (free, SIL Open Font License; the licence is `web/fonts/OFL.txt`).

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
vybe> move 5 2 up           (move song #2 one place up in playlist 5)
vybe> undo                 (undo the last change)
vybe> mixes                (the Smart Mixes you can make)
vybe> mix genre Pop        (make one; also: mix artist The Weeknd, mix decade 2010s)
vybe> export 5             (save playlist 5 to exports/road-trip.txt)
vybe> import exports/road-trip.txt
vybe> insights             (listening insights)
```

The old command names still work too (`stats`, `liked`, `recent`, `clear-recent`).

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
| Recently played songs (the **History** page) | `PlaybackState.recordPlay / recentSongs` | `ArrayDeque`, newest first, no duplicates, last 20 |
| Search by title or artist | `MusicEngine.songsOf(id, query)` | case-insensitive match on title or artist |
| Sort by different criteria | `MusicEngine.sort` | a `Comparator` per field: title, artist, album, genre, year, length, most played, date added; ascending or descending |

## Extra features

| Feature | Where in Java | Data structure / idea |
|---|---|---|
| "Play next" queue | `PlaybackState.queueAdd / queueRemove / queueClear / upNext` | `ArrayDeque` used as a FIFO queue; queued songs play first, then the playlist carries on from where it was |
| Repeat off / all / one | `PlaybackState.next(auto)`, `setRepeat` | wraps round the list |
| Favourites | `MusicEngine.toggleLike` | a built-in playlist |
| **Smart Mixes** (new) | `SmartMix` and its subclasses `GenreMix`, `ArtistMix`, `DecadeMix`; `MusicEngine.mixChoices / makeMix` (`/api/mixes`, `/api/mix/make`, `mixes` and `mix` in the terminal) | an **abstract class** with one subclass per kind of mix, each overriding `selects(song)`; see below |
| **Export and import** (new) | `PlaylistFile`; `MusicEngine.exportPlaylist / importPlaylist` (`/api/playlist/export`, `/api/playlist/import`, `export` and `import` in the terminal) | a plain text file, one song per line; every line is checked and a bad file gets a message that names the line; see below |
| **Move a song up or down** (new) | `MusicEngine.moveSong` (`/api/playlist/move`, `move` in the terminal) | `Collections.swap` on the playlist's `ArrayList` swaps the song with its neighbour; each move is one Undo step |
| **Undo** (new) | `UndoHistory`, `MusicEngine.undo` (`/api/undo`, `undo` in the terminal) | a **stack** (`ArrayDeque` with push / pop): before each change a copy of the playlists and likes is pushed; Undo pops the newest and puts it back. Last 20 steps, oldest dropped first |
| **Insights** (new) | `ListeningStats`, `MusicEngine.stats` (`/api/stats`, `insights` in the terminal) | a log of every play (`ArrayDeque`, newest at the back, last 2000) and **`HashMap` counting** (`merge`) per artist, genre, day and time of day, then sorted with a `Comparator` |
| Clear history | `PlaybackState.recentClear` (`/api/recent/clear`, `clear-history` in the terminal) | empties the `ArrayDeque`; play counts and insights are kept, and Undo brings it back |
| Home page: most heard | `MusicEngine.topSongs` (`/api/home` via `Json.home`, `top` in the terminal) | every song with plays, sorted by a `Comparator` (most plays first, then title) |
| Real audio and covers | `MediaFiles` | finds each song's files in `songs/` by name; streams them in pieces (HTTP Range) so the browser can seek |
| Saving (SQL database) | `DataStore` | SQLite database `data/music.db` through JDBC; each save is one transaction |

### Smart Mixes

`SmartMix` is an **abstract class**: it holds the value the user picked (`"Pop"`, `"The Weeknd"`, `"2010s"`) and does the
part that is the same for every mix in `pick(songs)`: keep the songs that fit, most played first, then by title.
Which songs fit is different for each kind of mix, so that method, `selects(song)`, is abstract and each subclass
overrides it (and `name()`, the playlist's name):

| Subclass | `selects(song)` is true when | `name()` |
|---|---|---|
| `GenreMix` | the song's genre is the value, ignoring case | `Pop Mix` |
| `ArtistMix` | one of the song's artists is the value, so featured artists count (`"Lady Gaga, Bruno Mars"` is in *Best of Bruno Mars*) | `Best of Bruno Mars` |
| `DecadeMix` | the song's year is in that decade (`2010s` means 2010 to 2019) | `2010s Mix` |

`SmartMix.of(type, value)` creates the right subclass; after that, `MusicEngine` only ever calls `mix.pick(...)` and
`mix.name()`, without knowing which kind of mix it has (**polymorphism**). `mixChoices` lists every genre, artist and
decade in the library with at least 2 songs (`MIX_MIN_SONGS`); the **Smart Mixes** page shows them as cards. `makeMix`
saves the chosen mix as a normal playlist (its name gets a number, "Pop Mix 2", if the name is taken), as one Undo step.

### Export and import

The playlist's toolbar has an **Export** button: Java sends the playlist as a text file and the browser saves it
(`pop-hits.txt`). On the **All Playlists** page, **Import from a file** picks such a file; the page sends its text to Java,
which makes a new playlist from it. The file looks like this:

```
VYBE playlist
Name: Road Trip
# One song per line: title | artist
Blinding Lights | The Weeknd
Ivy | Frank Ocean
```

`PlaylistFile.read` checks the file line by line and stops at the first problem with a message that says what is wrong:
an empty file, a file over 100 KB, line 1 not saying `VYBE playlist`, line 2 not giving the name (or a name that is empty
or longer than 40 characters), or a song line without exactly one `|` or with the title or artist missing
(*Line 4 should be "title | artist", but it is: Ivy - Frank Ocean*). Nothing is changed when a file is refused.
Songs are found by title and artist, ignoring case; songs the library doesn't have are skipped and listed in the message,
and if the file lists songs but none of them are in the library, nothing is imported. Lines starting with `#` and empty lines are ignored, and files saved on any
computer (Windows or other line ends) work. A taken name gets a number ("Road Trip 2"), and an import is one Undo step.

### Moving songs up and down

In the song list, the **↑** and **↓** buttons move a song one place (they are hidden while searching, because then the
list on screen is not the whole playlist). `moveSong` finds the song's position, checks there is a place above or below
(*"Attention" is already at the top*), saves an Undo step, and swaps it with its neighbour (`Collections.swap`).
The new order is the playlist's order from then on: it is saved, and Next and Previous follow it.

## The look

A dark indigo-violet theme. All the colours are set once at the top of `style.css`, and the start page and the
browser tab icon use the same ones:

- **Three parts:** a sidebar on the left (under *Browse*: Home, Library, Favourites, History, Insights, Smart Mixes,
  All Playlists; then your own playlists, each with a coloured letter tile and its number of songs), the open page in
  the middle, and the player bar along the bottom. The page you are on is lit up in the sidebar.
- **Indigo and violet.** The page is a deep indigo-navy (`#100f22`), panels a little lighter (`#17162f`, `#221f40`),
  and one violet (`#7c6cff`, `--accent`) for the play buttons, sliders, icons, glows and the Insights charts.
  Violet *words* (the song that is playing) use the lighter violet (`#a594ff`, `--accent-2`), which reads better on
  the panels. Buttons with white words on them use a deeper violet (`--button-fill`, `#6352f0` to `#5443dc`), so the
  white words have a contrast of at least 5 : 1.
- **The font is Space Grotesk**, stored in `web/fonts/` (so it works offline) and used for every page.
- **Each page starts with a banner** that fades from violet into the page: the cover, the page's name, a line about it
  and a big round Play button.
- **The Queue is a drawer.** The *Queue* button in the player bar slides in a panel from the right: the songs you added,
  then the rest of the playlist. It is an HTML `popover`, so the browser opens and closes it (a click outside or `Esc`
  closes it); no JavaScript is needed for that. The number on the button is how many songs you added.
- **On a phone** the sidebar becomes a row of links along the top, the player bar keeps only the cover, the title,
  previous / play / next and Queue, and the ↑ ↓ buttons sit one above the other so song titles keep their room.

**The start page** (`index.html`) introduces VYBE: a wall of your album covers, the number of songs, playlists and
minutes (asked from Java), nine features, and buttons into the player. The VYBE logo in the player leads back to it.

**Home** is the first thing the player shows: *What are we playing?*, a tile for every playlist (click it to open it, or
use its round button to play it from the top), and rows of **History** and **Most heard** songs (click a card to play it).
**All Playlists** shows every playlist as a card with a collage of its covers, a card to make a new one and a card to
import one from a file. **Smart Mixes** shows a card for every mix you can make; click one and Java makes it.
**Library, Favourites, History and each playlist** show a song list (with Shuffle, Sort, Export, Rename, Delete and a
search box). Click a song to play it. Each song row has icon buttons to move it up or down, add it to Favourites, add it
to a playlist, add it to the queue, or remove it from the playlist (point at a button to see what it does).
**Insights** shows minutes played, top song, plays in the last 7 days, your favourite time of day, a chart of plays per
day and top artists and genres (each chart can also be shown as a table).
The page you are on is in the address (`#stats`, `#mixes`, `#playlist/3`), so the browser's Back button works.

Picking a field in the Sort dropdown sorts the list straight away; the arrow next to it flips between ascending and descending.
The search box and sort controls stay at the top while you scroll.

Small extras on the page (they only change the screen, so they live in `app.js`):

- **Sleep timer** (new): the moon button stops the music in 15, 30 or 45 minutes, an hour, or at the end of the song.
  The volume fades out over a few seconds first, and a countdown shows next to the volume.
- **Undo button and Ctrl + Z** (new): the button shows what it would undo; messages about a change
  ("Removed ... from Pop Hits") carry their own Undo button. Deleting a playlist and clearing history don't ask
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
 | app.js          |                |  Json     |     |   sort, shuffle, move, likes,    |
 | (draws, no      |                +-----------+     |   mixes, export / import, undo)  |
 |  playlist logic)|                      |           |    +-- Library      (songs)      |
 +-----------------+                      |           |    +-- PlaybackState (player)    |
                                          v           |    +-- UndoHistory  (stack)      |
                                     MediaFiles       |    +-- ListeningStats (play log) |
                                  (songs/ audio+      |    +-- SmartMix: GenreMix,       |
                                   covers)            |    |   ArtistMix, DecadeMix      |
                                                      |    +-- PlaylistFile (text files) |
                                                      +----------------------------------+
                                                                     |
                                                                     v
                                                               DataStore -> data/music.db (SQLite)
```

**One request, step by step: pressing Next**

1. `app.js` calls `api('player/next', {}, true)`, which sends `POST /api/player/next`.
2. `Server` finds the route and calls `engine.next(false)`, which calls `PlaybackState.next`.
3. `PlaybackState` takes the first song from the queue, or moves one place along the playlist,
   and records the play in the history (the recently played list).
4. `DataStore.save` writes the new state to `data/music.db`.
5. `Json.player` turns the result into JSON; `app.js` (`applyPlayer`) loads the song's audio file and updates the
   player bar.

**Another one: pressing ↑ on a song**

1. `app.js` calls `api('playlist/move', {id, songId, direction: 'up'}, true)`.
2. `Server` calls `engine.moveSong(id, songId, "up")`. `MusicEngine` checks the move, pushes a copy of the playlists onto
   `UndoHistory`, and swaps the song with the one above it.
3. `DataStore.save` writes the new order; the reply is `{"ok":true}`, and `app.js` asks Java for the playlist again and
   redraws the list. The order on screen always comes from Java.

## The database

`data/music.db` is a SQLite file created on first run with the sample songs and playlists. `DataStore` talks to it
through JDBC (`java.sql`).

**New sample songs reach an existing library.** On every start, `DataStore.load` calls `addMissingSamples`: any song in
`SAMPLE_SONGS` whose title and artist are not in the database yet is added with the next free id (the highest id + 1),
and the database is saved. Songs already there, playlists, likes and stats are left exactly as they were, so adding a
song to the list never means deleting `music.db`. The sample playlists are only made on first run.

**The built-in lists are renamed on load.** `MusicEngine.ensureBuiltIns` names the lists with ids -1 and -2 *Library* and
*Favourites* every time the data is loaded, so a database saved by an older version (as *All Songs* and *Liked Songs*)
shows the new names. No table changed: Smart Mixes and imported playlists are ordinary playlists, and a moved song is
just a new `position` in `playlist_songs`.

| Table | Columns | Holds |
|---|---|---|
| `songs` | id, title, artist, album, genre, year, duration, play_count, liked | every song |
| `playlists` | id, name | playlists (negative ids are Library / Favourites) |
| `playlist_songs` | playlist_id, position, song_id, added_at | the songs of each playlist; `position` is the play order |
| `recent` | position, song_id | recently played, position 0 = newest |
| `queue_items` | position, song_id | the "play next" queue, position 0 = plays next |
| `state` | key, value | repeat mode, current song, active playlist |
| `plays` | position, song_id, played_at | the insights log: one row per play, position 0 = oldest (new in version 2) |

While the app runs, the lists live in memory (fast next / previous, sort, shuffle). `load` reads the tables once at start-up,
and `save` rewrites them in one transaction after every change, so a crash never leaves half-saved data.
Queries use `PreparedStatement` with `?` placeholders. To reset everything, stop the app and delete `data/music.db`.

## Tests

```
java --enable-native-access=ALL-UNNAMED -cp "lib/*" java/Tests.java
```

Plain Java (no test library; the SQLite driver is used for the save / load test). Each test starts from a fresh engine with all the sample songs and prints PASS or FAIL.
Tests count the songs in `SAMPLE_SONGS` instead of assuming a number, so they keep passing when songs are added.
The 33 tests cover add / remove, next / previous with every repeat mode, the FIFO queue, shuffle, recently played
(and clearing it), search, every sort field, Favourites, most heard, undo (every kind of change, the order steps
come off the stack, the 20-step limit), insights (totals, top artists and genres, plays per day, favourite
time), a save / load round trip, and a new sample song joining an existing library without changing anything else.

Nine of them test the new parts: the built-in lists getting their new names (also in a database saved with the old
ones); each Smart Mix's rule (genre, artist even when featured, decade) and making a mix (order, name, one Undo step, a
taken name, an unknown genre); which mixes are offered; export then import giving the same songs in the same order;
every kind of bad file being refused with its message and nothing changed; unknown songs being skipped and listed,
with mixed case, Windows line ends and repeated lines; moving songs up and down (and refused at the top and bottom,
each move undoable); and mixes, moves and imports surviving a save and load.

## Files

```
java/   Main.java             starts the website, or the terminal version with "cli"
        MusicEngine.java      playlists, search, sort, shuffle, move, Favourites, mixes, import / export:
                              the one class the server talks to
        Library.java          all songs
        PlaybackState.java    current song, next / previous, repeat, queue, recently played
        UndoHistory.java      the undo stack (new)
        ListeningStats.java   the play log and the numbers for the Insights page (new)
        SmartMix.java         the abstract Smart Mix: picks the songs, most played first (new)
        GenreMix.java, ArtistMix.java, DecadeMix.java   one kind of mix each (new)
        PlaylistFile.java     writes and checks playlist text files (new)
        Song.java, Playlist.java   the data classes
        DataStore.java        saves / loads the SQLite database (JDBC), sample songs
        Server.java           small web server (JDK built-in) + the /api routes
        Json.java             turns data into JSON for the page
        MediaFiles.java       real audio and covers from the songs folder
        Cli.java              the terminal version (typed commands, no sound)
        Tests.java            33 tests (see Tests above)
web/    index.html            the start page
        app.html              the player's page layout: sidebar, the open page, the player bar, the Queue drawer
        css/style.css         the design (one dark indigo-violet theme), shared by both pages
        css/landing.css       the start page's layout
        js/app.js             the whole player: calls Java, draws the pages, plays the audio, sleep timer
        js/landing.js         fills the start page with covers and numbers from Java
        fonts/                the Space Grotesk font and its licence (OFL.txt)
songs/  Songs.txt (the list), HOW-TO-ADD-FILES.txt, and your audio / cover files
data/   music.db is created on first run; delete it to reset to the sample data
exports/  playlists saved with "export" in the terminal (made when first needed)
lib/    SQLite JDBC driver (sqlite-jdbc) and its logging jars
```

The JavaScript holds no playlist logic. Every action calls Java and redraws from the reply.
