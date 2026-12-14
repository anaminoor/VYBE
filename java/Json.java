import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

/**
 * Turns engine objects into JSON text for the web page.
 * Only output is needed: the page sends its input as URL parameters.
 */
public class Json {

    /** Text that is already JSON, so it must not be put in quotes again. */
    record Raw(String json) {}

    // ------------------------------------------------------------------ building blocks

    static String str(String s) {
        if (s == null) return "null";
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"':  b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.append('"').toString();
    }

    /** obj("id", 3, "name", "Chill") -> {"id":3,"name":"Chill"} */
    static String obj(Object... keysAndValues) {
        StringBuilder b = new StringBuilder("{");
        for (int i = 0; i < keysAndValues.length; i += 2) {
            if (i > 0) b.append(',');
            b.append(str((String) keysAndValues[i])).append(':').append(value(keysAndValues[i + 1]));
        }
        return b.append('}').toString();
    }

    private static String value(Object v) {
        if (v == null) return "null";
        if (v instanceof Raw r) return r.json();
        if (v instanceof Song s) return song(s);
        if (v instanceof Number || v instanceof Boolean) return v.toString();
        return str(v.toString());
    }

    /** A JSON array, using the given function to write each item. */
    static <T> Raw list(Collection<T> items, Function<T, String> writer) {
        StringBuilder b = new StringBuilder("[");
        boolean first = true;
        for (T item : items) {
            if (!first) b.append(',');
            b.append(writer.apply(item));
            first = false;
        }
        return new Raw(b.append(']').toString());
    }

    static Raw songs(Collection<Song> list) {
        return list(list, Json::song);
    }

    // ------------------------------------------------------------------ songs and playlists

    /** Where the real audio and cover files are (set by Main); null means none. */
    static MediaFiles media;

    static String song(Song s) {
        return obj("id", s.id, "title", s.title, "artist", s.artist, "album", s.album, "genre", s.genre,
                "year", s.year, "duration", s.duration, "plays", s.playCount, "liked", s.liked,
                "audio", media == null ? null : media.audioUrl(s),
                "cover", media == null ? null : media.coverUrl(s));
    }

    /** Name, size and total length of a playlist (no songs). */
    static String summary(Playlist p, MusicEngine e) {
        int total = 0;
        for (int id : p.songIds) {
            Song s = e.songs.get(id);
            if (s != null) total += s.duration;
        }
        return obj("id", p.id, "name", p.name, "builtIn", p.isBuiltIn(),
                "count", p.songIds.size(), "duration", total);
    }

    /** Every playlist, for the sidebar. */
    static String playlists(MusicEngine e) {
        List<Playlist> all = List.copyOf(e.playlists.values());
        return obj("playlists", list(all, p -> summary(p, e)));
    }

    /** A playlist with its (possibly filtered) songs. */
    static String playlist(Playlist p, List<Song> songs, MusicEngine e) {
        String summary = summary(p, e);
        return summary.substring(0, summary.length() - 1) + ",\"songs\":" + songs(songs).json() + "}";
    }

    static String recent(List<Song> songs) {
        return obj("songs", songs(songs));
    }

    // ------------------------------------------------------------------ home page

    static final int HOME_ROW = 6;   // songs per row on the Home page

    /** Everything the Home page shows: a tile per playlist, history and most heard. */
    static String home(MusicEngine e) {
        List<Playlist> tiles = new ArrayList<>();
        tiles.add(e.playlist(MusicEngine.LIBRARY_ID));
        tiles.add(e.playlist(MusicEngine.LIKED_ID));
        tiles.addAll(e.userPlaylists());

        List<Song> recent = e.recentSongs("");
        if (recent.size() > HOME_ROW) recent = recent.subList(0, HOME_ROW);

        return obj("songCount", e.songs.size(), "playlistCount", e.userPlaylists().size(),
                "playlists", list(tiles, p -> homeTile(p, e)),
                "recent", songs(recent),
                "top", songs(e.topSongs(HOME_ROW)));
    }

    /** A playlist's summary plus its first song (for the play button) and up to 4 different covers from it. */
    private static String homeTile(Playlist p, MusicEngine e) {
        Integer firstSongId = p.songIds.isEmpty() ? null : p.songIds.get(0);
        List<Song> songs = new ArrayList<>();
        for (int id : p.songIds) {
            if (e.songs.containsKey(id)) songs.add(e.songs.get(id));
        }
        List<String> covers = covers(songs);
        String summary = summary(p, e);
        return summary.substring(0, summary.length() - 1)
                + ",\"firstSongId\":" + firstSongId
                + ",\"cover\":" + str(covers.isEmpty() ? null : covers.get(0))
                + ",\"covers\":" + list(covers, Json::str).json() + "}";
    }

    /** Up to 4 different cover pictures from these songs (songs without a cover are passed over). */
    private static List<String> covers(List<Song> songs) {
        List<String> covers = new ArrayList<>();
        for (Song s : songs) {
            String cover = media == null ? null : media.coverUrl(s);
            if (cover != null && !covers.contains(cover)) covers.add(cover);
            if (covers.size() == 4) break;
        }
        return covers;
    }

    // ------------------------------------------------------------------ Smart Mixes and import

    /** The Smart Mixes page: one entry per mix you can make, with how many songs it would have and a few covers. */
    static String mixes(List<MusicEngine.MixChoice> choices) {
        return obj("mixes", list(choices, c -> obj("type", c.type(), "value", c.value(), "name", c.name(),
                "count", c.songs().size(), "covers", list(covers(c.songs()), Json::str))));
    }

    /** Answer to an import: the new playlist, and the songs from the file that were not in the library. */
    static String imported(MusicEngine.ImportResult r, MusicEngine e) {
        return obj("playlist", new Raw(summary(r.playlist(), e)), "skipped", list(r.skipped(), Json::str));
    }

    // ------------------------------------------------------------------ player and queue

    static String player(MusicEngine e, boolean ended) {
        Playlist p = e.activePlaylist();
        return obj("playlistId", p.id, "playlistName", p.name, "repeat", e.playback.repeat, "ended", ended,
                "queueCount", e.playback.queue.size(),
                "song", e.currentSong());
    }

    static String queue(MusicEngine e) {
        return obj("current", e.currentSong(),
                "playlistName", e.activePlaylist().name,
                "queued", songs(e.queuedSongs()),
                "next", songs(e.upNext(10)));
    }

    // ------------------------------------------------------------------ undo and stats

    /** What Undo would reverse next (null when there is nothing to undo). */
    static String undo(MusicEngine e) {
        return obj("next", e.history.nextLabel(), "steps", e.history.size());
    }

    /** Answer to an undo: what was undone, and what Undo would reverse after that. */
    static String undone(String label, MusicEngine e) {
        return obj("undone", label, "next", e.history.nextLabel(), "steps", e.history.size());
    }

    static String stats(ListeningStats.Report r) {
        return obj("totalPlays", r.totalPlays(), "totalSeconds", r.totalSeconds(),
                "songsPlayed", r.songsPlayed(), "songCount", r.songCount(),
                "topSong", r.topSong(),
                "topArtists", list(r.topArtists(), Json::count),
                "topGenres", list(r.topGenres(), Json::count),
                "week", list(r.week(), d -> obj("date", d.date().toString(), "plays", d.plays(), "seconds", d.seconds())),
                "weekPlays", r.weekPlays(), "weekSeconds", r.weekSeconds(),
                "favouriteTime", r.favouriteTime());
    }

    private static String count(ListeningStats.Count c) {
        return obj("name", c.name(), "plays", c.plays(), "seconds", c.seconds());
    }

    // ------------------------------------------------------------------ results

    static String ok() {
        return "{\"ok\":true}";
    }

    static String error(String message) {
        return obj("error", message);
    }
}
