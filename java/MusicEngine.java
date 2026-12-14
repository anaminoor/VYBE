import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/**
 * VYBE: the one class the web server (and the terminal version) talks to.
 *
 * It owns the playlists and hands the other jobs to two helpers:
 *   Library        - every song
 *   PlaybackState  - current song, next / previous, repeat, "play next" queue, recently played
 *   Playlist       - one ordered list of song ids (an ArrayList)
 *   UndoHistory    - a stack of snapshots, so the last change can be undone
 *   ListeningStats - a log of every play, and the numbers for the Insights page
 *
 * Required features:
 *   1. Add and remove songs from playlists      -> addSong, removeSong (+ create / rename / delete playlists)
 *   2. Navigate to next and previous songs      -> play, next, previous           (PlaybackState)
 *   3. Shuffle playlist order                   -> shuffle
 *   4. Maintain recently played songs           -> recordPlay, recentSongs        (PlaybackState)
 *   5. Search songs by title or artist          -> songsOf(playlistId, query)
 *   6. Sort songs using different criteria      -> sort
 * Extras: Favourites (liked songs), the queue, repeat off / all / one, clearing History,
 *         undo (undo), Insights (stats), Smart Mixes (makeMix, with the SmartMix classes),
 *         export / import of playlist files (exportPlaylist, importPlaylist, with PlaylistFile)
 *         and moving songs up and down (moveSong).
 *
 * Methods throw IllegalArgumentException with a readable message when the input is wrong;
 * the server turns that into an error the web page can show.
 */
public class MusicEngine {
    public static final int LIBRARY_ID = -1;   // "Library": every song
    public static final int LIKED_ID = -2;     // "Favourites": every liked song
    public static final String LIBRARY_NAME = "Library";
    public static final String FAVOURITES_NAME = "Favourites";
    public static final int RECENT_LIMIT = PlaybackState.RECENT_LIMIT;
    public static final int QUEUE_LIMIT = PlaybackState.QUEUE_LIMIT;

    final Library library = new Library();
    final Map<Integer, Song> songs = library.songs;                       // same map, shorter name
    final Map<Integer, Playlist> playlists = new LinkedHashMap<>();
    final ListeningStats listening = new ListeningStats();
    final PlaybackState playback = new PlaybackState(songs, playlists, listening);
    UndoHistory history = new UndoHistory();    // not final: the terminal version keeps one across commands

    int nextPlaylistId = 1;
    long lastStamp = 0;

    /** A time stamp that always increases, so "date added" order is never ambiguous. */
    long stamp() {
        lastStamp = Math.max(System.currentTimeMillis(), lastStamp + 1);
        return lastStamp;
    }

    /** Makes sure Library holds every song and Favourites holds every liked song. */
    void ensureBuiltIns() {
        Playlist all = playlists.get(LIBRARY_ID);
        if (all == null) {
            all = new Playlist(LIBRARY_ID, LIBRARY_NAME);
            playlists.put(LIBRARY_ID, all);
        }
        Playlist liked = playlists.get(LIKED_ID);
        if (liked == null) {
            liked = new Playlist(LIKED_ID, FAVOURITES_NAME);
            playlists.put(LIKED_ID, liked);
        }
        all.name = LIBRARY_NAME;          // older versions saved these two as "All Songs" and "Liked Songs":
        liked.name = FAVOURITES_NAME;     // give them their new names
        for (Song s : songs.values()) {
            all.add(s.id, stamp());
            if (s.liked) liked.add(s.id, stamp());
            else liked.remove(s.id);
        }
        // Drop ids of songs that no longer exist, and lists we no longer use (ids below -2).
        playlists.keySet().removeIf(id -> id < LIKED_ID);
        for (Playlist p : playlists.values()) {
            for (Integer id : new ArrayList<>(p.songIds)) {
                if (!songs.containsKey(id)) p.remove(id);
            }
        }
        playback.cleanUp();
        for (int id : playlists.keySet()) nextPlaylistId = Math.max(nextPlaylistId, id + 1);
    }

    // ------------------------------------------------------------------ lookups

    Song song(int id) {
        return library.song(id);
    }

    Playlist playlist(int id) {
        Playlist p = playlists.get(id);
        if (p == null) throw new IllegalArgumentException("Playlist not found: " + id);
        return p;
    }

    /** A playlist the user made (not Library / Favourites). */
    private Playlist userPlaylist(int id) {
        Playlist p = playlist(id);
        if (p.isBuiltIn()) {
            throw new IllegalArgumentException("\"" + p.name + "\" is a built-in list and can't be edited this way");
        }
        return p;
    }

    Playlist activePlaylist() {
        return playback.activePlaylist();
    }

    Song currentSong() {
        return playback.currentSong();
    }

    List<Playlist> userPlaylists() {
        List<Playlist> out = new ArrayList<>();
        for (Playlist p : playlists.values()) {
            if (!p.isBuiltIn()) out.add(p);
        }
        return out;
    }

    // ------------------------------------------------------------------ 1. playlists, add / remove

    public Playlist createPlaylist(String name) {
        String clean = cleanName(name);
        checkNameFree(clean, 0);
        remember("Create playlist " + clean);
        Playlist p = new Playlist(nextPlaylistId++, clean);
        playlists.put(p.id, p);
        return p;
    }

    public Playlist renamePlaylist(int id, String name) {
        Playlist p = userPlaylist(id);
        String clean = cleanName(name);
        checkNameFree(clean, id);
        remember("Rename " + p.name + " to " + clean);
        p.name = clean;
        return p;
    }

    public void deletePlaylist(int id) {
        Playlist p = userPlaylist(id);
        remember("Delete playlist " + p.name);
        playlists.remove(id);
        playback.playlistDeleted(id);
    }

    public void addSong(int playlistId, int songId) {
        Song s = song(songId);
        Playlist p = userPlaylist(playlistId);
        if (p.contains(songId)) {
            throw new IllegalArgumentException("\"" + s.title + "\" is already in " + p.name);
        }
        remember("Add \"" + s.title + "\" to " + p.name);
        p.add(songId, stamp());
    }

    public void removeSong(int playlistId, int songId) {
        Song s = song(songId);
        Playlist p = userPlaylist(playlistId);
        if (!p.contains(songId)) {
            throw new IllegalArgumentException("\"" + s.title + "\" is not in " + p.name);
        }
        remember("Remove \"" + s.title + "\" from " + p.name);
        p.remove(songId);
    }

    private String cleanName(String name) {
        String clean = name == null ? "" : name.replaceAll("[|\\r\\n\\t]", " ").replaceAll(" +", " ").trim();
        if (clean.isEmpty()) throw new IllegalArgumentException("Playlist name can't be empty");
        if (clean.length() > 40) throw new IllegalArgumentException("Playlist name must be 40 characters or fewer");
        return clean;
    }

    private void checkNameFree(String name, int exceptId) {
        for (Playlist p : playlists.values()) {
            if (p.id != exceptId && p.name.equalsIgnoreCase(name)) {
                throw new IllegalArgumentException("A playlist called \"" + name + "\" already exists");
            }
        }
    }

    // ------------------------------------------------------------------ 2. next / previous, queue (PlaybackState)

    public void play(int playlistId, int songId) { playback.play(playlistId, songId); }
    public boolean next(boolean auto) { return playback.next(auto); }
    public void previous() { playback.previous(); }
    public void setRepeat(String mode) { playback.setRepeat(mode); }

    public void queueAdd(int songId) { playback.queueAdd(songId); }
    public void queueRemove(int index) {
        List<Song> queued = playback.queuedSongs();
        if (index < 0 || index >= queued.size()) throw new IllegalArgumentException("That song is no longer in the queue");
        history.push("Remove \"" + queued.get(index).title + "\" from the queue", this, false, true);
        playback.queueRemove(index);
    }

    public void queueClear() {
        if (playback.queue.isEmpty()) return;
        history.push("Clear the queue", this, false, true);
        playback.queueClear();
    }
    public List<Song> queuedSongs() { return playback.queuedSongs(); }
    public List<Song> upNext(int limit) { return playback.upNext(limit); }

    // ------------------------------------------------------------------ 3. shuffle

    /** Really reorders the playlist. The song that is playing keeps playing. */
    public void shuffle(int playlistId) {
        Playlist p = playlist(playlistId);
        remember("Shuffle " + p.name);
        Collections.shuffle(p.songIds);
    }

    // ------------------------------------------------------------------ 4. recently played (PlaybackState)

    void recordPlay(int songId) { playback.recordPlay(songId); }
    public List<Song> recentSongs(String query) { return playback.recentSongs(query); }
    public void recentClear() {
        if (playback.recent.isEmpty()) return;
        history.push("Clear history", this, true, false);
        playback.recentClear();
    }

    // ------------------------------------------------------------------ 5. search

    /** Songs of a playlist in play order, filtered by title or artist when a query is given. */
    public List<Song> songsOf(int playlistId, String query) {
        Playlist p = playlist(playlistId);
        String q = normalise(query);
        List<Song> out = new ArrayList<>();
        for (int id : p.songIds) {
            Song s = songs.get(id);
            if (s != null && (q.isEmpty() || s.matches(q))) out.add(s);
        }
        return out;
    }

    static String normalise(String query) {
        return query == null ? "" : query.trim().toLowerCase();
    }

    // ------------------------------------------------------------------ 6. sort

    /** Reorders the playlist so next / previous follow the sorted order. */
    public void sort(int playlistId, String field, String order) {
        Playlist p = playlist(playlistId);
        Comparator<Integer> cmp = comparator(p, field);
        if ("desc".equals(order)) cmp = cmp.reversed();
        else if (!"asc".equals(order)) throw new IllegalArgumentException("Order must be asc or desc");
        cmp = cmp.thenComparing(byText(s -> s.title));   // ties: alphabetical by title
        remember("Sort " + p.name + " by " + SORT_NAMES.getOrDefault(field, field));
        p.songIds.sort(cmp);
    }

    /** How each sort field is named in the undo label ("Sort Pop Hits by most played"). */
    private static final Map<String, String> SORT_NAMES = Map.of(
            "duration", "length", "plays", "most played", "added", "date added");

    private Comparator<Integer> comparator(Playlist p, String field) {
        if (field == null) field = "";
        switch (field) {
            case "title":    return byText(s -> s.title);
            case "artist":   return byText(s -> s.artist);
            case "album":    return byText(s -> s.album);
            case "genre":    return byText(s -> s.genre);
            case "year":     return byNumber(s -> s.year);
            case "duration": return byNumber(s -> s.duration);
            case "plays":    return byNumber(s -> s.playCount);
            case "added":    return Comparator.comparingLong(id -> p.addedAt.getOrDefault(id, 0L));
            default: throw new IllegalArgumentException("Unknown sort field: " + field);
        }
    }

    private Comparator<Integer> byText(Function<Song, String> key) {
        return Comparator.comparing(id -> key.apply(song(id)).toLowerCase());
    }

    private Comparator<Integer> byNumber(ToIntFunction<Song> key) {
        return Comparator.comparingInt(id -> key.applyAsInt(song(id)));
    }

    // ------------------------------------------------------------------ extra: Favourites (liked songs)

    public Song toggleLike(int songId) {
        Song s = song(songId);
        remember(s.liked ? "Remove \"" + s.title + "\" from " + FAVOURITES_NAME
                         : "Add \"" + s.title + "\" to " + FAVOURITES_NAME);
        s.liked = !s.liked;
        Playlist list = playlist(LIKED_ID);
        if (s.liked) list.add(s.id, stamp());
        else list.remove(s.id);
        return s;
    }

    // ------------------------------------------------------------------ extra: most heard (Home page)

    /** The most played songs, most plays first; ties in title order. Songs never played are left out. */
    public List<Song> topSongs(int limit) {
        List<Song> out = new ArrayList<>();
        for (Song s : songs.values()) {
            if (s.playCount > 0) out.add(s);
        }
        out.sort(Comparator.comparingInt((Song s) -> s.playCount).reversed()
                .thenComparing(s -> s.title.toLowerCase()));
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }

    // ------------------------------------------------------------------ extra: undo (UndoHistory)

    /** Saves a copy of the playlists and likes just before a change, so undo() can put them back. */
    private void remember(String label) {
        history.push(label, this, false, false);
    }

    /**
     * Puts the playlists and likes back as they were before the last change (and recently played / the queue,
     * if that change cleared them). Play counts, the current song and repeat are not touched.
     * @return the label of the change that was undone, e.g. "Remove "Attention" from Pop Hits"
     */
    public String undo() {
        UndoHistory.Snapshot s = history.pop();
        playlists.clear();                      // the same map PlaybackState uses, so clear and refill it
        for (UndoHistory.PlaylistCopy copy : s.playlists()) {
            Playlist p = new Playlist(copy.id(), copy.name());
            for (int songId : copy.songIds()) p.add(songId, copy.addedAt().get(songId));
            playlists.put(p.id, p);
        }
        for (Song song : songs.values()) song.liked = s.liked().contains(song.id);
        if (s.recent() != null) {
            playback.recent.clear();
            playback.recent.addAll(s.recent());
        }
        if (s.queue() != null) {
            playback.queue.clear();
            playback.queue.addAll(s.queue());
        }
        ensureBuiltIns();                       // also forgets a playlist that is playing but no longer exists
        return s.label();
    }

    // ------------------------------------------------------------------ extra: listening stats (ListeningStats)

    /** Everything the Insights page shows, counted as of today on this computer's clock. */
    public ListeningStats.Report stats() {
        return listening.report(songs, ZoneId.systemDefault(), LocalDate.now());
    }

    /** The browser measured a song's real length from its audio file. */
    public Song setDuration(int id, int seconds) { return library.setDuration(id, seconds); }

    // ------------------------------------------------------------------ new: move a song up or down

    /** Moves a song one place up or down in a playlist by swapping it with its neighbour. One undo step. */
    public void moveSong(int playlistId, int songId, String direction) {
        Playlist p = playlist(playlistId);
        Song s = song(songId);
        int from = p.songIds.indexOf(songId);
        if (from < 0) throw new IllegalArgumentException("\"" + s.title + "\" is not in " + p.name);

        int to;
        if ("up".equals(direction)) to = from - 1;
        else if ("down".equals(direction)) to = from + 1;
        else throw new IllegalArgumentException("Direction must be up or down");
        if (to < 0) throw new IllegalArgumentException("\"" + s.title + "\" is already at the top");
        if (to >= p.songIds.size()) throw new IllegalArgumentException("\"" + s.title + "\" is already at the bottom");

        remember("Move \"" + s.title + "\" " + direction + " in " + p.name);
        Collections.swap(p.songIds, from, to);
    }

    // ------------------------------------------------------------------ new: Smart Mixes (SmartMix and its subclasses)

    /** Only genres, artists and decades with at least this many songs are offered as mixes. */
    public static final int MIX_MIN_SONGS = 2;

    /** A mix you can make: its type ("genre", "artist", "decade"), value ("Pop"), name ("Pop Mix") and songs. */
    record MixChoice(String type, String value, String name, List<Song> songs) {}

    /** Every mix you can make right now: each genre, artist and decade with at least 2 songs, A to Z. */
    public List<MixChoice> mixChoices() {
        // TreeSets keep the values sorted and without repeats ("Pop" appears once however many Pop songs there are).
        Set<String> genres = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Set<String> artists = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Set<String> decades = new TreeSet<>();
        for (Song s : songs.values()) {
            genres.add(s.genre);
            artists.addAll(ArtistMix.namesOf(s));
            if (s.year > 0) decades.add(DecadeMix.decadeOf(s.year));
        }
        List<MixChoice> out = new ArrayList<>();
        addChoices(out, "genre", genres);
        addChoices(out, "artist", artists);
        addChoices(out, "decade", decades);
        return out;
    }

    /** Asks each mix which songs it would pick (its own selects rule), and keeps the ones big enough. */
    private void addChoices(List<MixChoice> out, String type, Set<String> values) {
        for (String value : values) {
            SmartMix mix = SmartMix.of(type, value);
            List<Song> picked = mix.pick(songs.values());
            if (picked.size() >= MIX_MIN_SONGS) out.add(new MixChoice(type, value, mix.name(), picked));
        }
    }

    /** Makes a Smart Mix playlist: makeMix("genre", "Pop") gives "Pop Mix" holding every Pop song. One undo step. */
    public Playlist makeMix(String type, String value) {
        SmartMix mix = SmartMix.of(type, value);
        List<Song> picked = mix.pick(songs.values());
        if (picked.isEmpty()) throw new IllegalArgumentException("No songs in the library fit \"" + mix.name() + "\"");
        return newPlaylistWith(mix.name(), picked, "Make");
    }

    // ------------------------------------------------------------------ new: export and import (PlaylistFile)

    /** The text of a playlist file for this playlist, ready to save. */
    public String exportPlaylist(int playlistId) {
        Playlist p = playlist(playlistId);
        return PlaylistFile.write(p.name, songsOf(playlistId, ""));
    }

    /** What an import did: the new playlist, and the songs in the file that are not in this library. */
    record ImportResult(Playlist playlist, List<String> skipped) {}

    /**
     * Makes a new playlist from the text of a playlist file. A bad file is refused with a message
     * naming the bad line (see PlaylistFile.read). Songs the library doesn't have are skipped and listed.
     */
    public ImportResult importPlaylist(String fileText) {
        PlaylistFile.Contents file = PlaylistFile.read(fileText);
        List<Song> found = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (PlaylistFile.Entry entry : file.songs()) {
            Song s = findSong(entry.title(), entry.artist());
            if (s == null) skipped.add(entry.title() + " by " + entry.artist());
            else if (!found.contains(s)) found.add(s);          // a song written twice is added once
        }
        if (found.isEmpty() && !skipped.isEmpty()) {
            throw new IllegalArgumentException("None of the songs in this file are in your library, so nothing was imported");
        }
        return new ImportResult(newPlaylistWith(file.name(), found, "Import"), skipped);
    }

    /** The song with this title and artist (capital letters don't matter), or null. */
    private Song findSong(String title, String artist) {
        for (Song s : songs.values()) {
            if (s.title.equalsIgnoreCase(title) && s.artist.equalsIgnoreCase(artist)) return s;
        }
        return null;
    }

    // ------------------------------------------------------------------ shared by Smart Mixes and import

    /**
     * Makes a new playlist that already holds songs, as ONE undo step ("Make Pop Mix", "Import Road Trip").
     * If the name is taken, a number is added: "Pop Mix 2", "Pop Mix 3", ...
     */
    private Playlist newPlaylistWith(String wantedName, List<Song> list, String undoVerb) {
        String name = freeName(cleanName(wantedName));
        remember(undoVerb + " " + name);
        Playlist p = new Playlist(nextPlaylistId++, name);
        for (Song s : list) p.add(s.id, stamp());
        playlists.put(p.id, p);
        return p;
    }

    /** The name itself if no playlist has it yet, otherwise the name with the first free number after it. */
    private String freeName(String name) {
        String base = name.length() > 36 ? name.substring(0, 36).trim() : name;    // leave room for " 99"
        String candidate = name;
        for (int n = 2; nameTaken(candidate); n++) candidate = base + " " + n;
        return candidate;
    }

    private boolean nameTaken(String name) {
        for (Playlist p : playlists.values()) {
            if (p.name.equalsIgnoreCase(name)) return true;
        }
        return false;
    }
}
