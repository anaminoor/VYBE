import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Saves and loads everything in a SQLite database (data/music.db) through JDBC.
 *
 * Tables:
 *   songs           id, title, artist, album, genre, year, duration, play_count, liked
 *   playlists       id, name
 *   playlist_songs  playlist_id, position, song_id, added_at      (position = play order)
 *   recent          position, song_id                             (position 0 = newest)
 *   queue_items     position, song_id                             (position 0 = plays next)
 *   state           key, value                                    (repeat, current song, ...)
 *   plays           position, song_id, played_at                  (the stats log, position 0 = oldest)
 *
 * The engine keeps its lists in memory while running; load() reads the tables once at start-up and
 * save() rewrites them inside one transaction (all or nothing) after every change.
 * The first time the app runs the database is empty, so sample songs and playlists are created.
 * On every later start, songs added to SAMPLE_SONGS since then are added to the library too.
 */
public class DataStore {
    private final Path dir;

    DataStore(Path dir) {
        this.dir = dir;
    }

    /** Opens the database file (creating it and its tables on first use). */
    private Connection open() throws SQLException, IOException {
        Files.createDirectories(dir);
        Connection c = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("music.db"));
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS songs (id INTEGER PRIMARY KEY, title TEXT NOT NULL, artist TEXT NOT NULL,"
                    + " album TEXT NOT NULL, genre TEXT NOT NULL, year INTEGER NOT NULL, duration INTEGER NOT NULL,"
                    + " play_count INTEGER NOT NULL DEFAULT 0, liked INTEGER NOT NULL DEFAULT 0)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS playlists (id INTEGER PRIMARY KEY, name TEXT NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS playlist_songs (playlist_id INTEGER NOT NULL, position INTEGER NOT NULL,"
                    + " song_id INTEGER NOT NULL, added_at INTEGER NOT NULL, PRIMARY KEY (playlist_id, position))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS recent (position INTEGER PRIMARY KEY, song_id INTEGER NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS queue_items (position INTEGER PRIMARY KEY, song_id INTEGER NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS state (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS plays (position INTEGER PRIMARY KEY, song_id INTEGER NOT NULL,"
                    + " played_at INTEGER NOT NULL)");
        }
        return c;
    }

    void load(MusicEngine e) throws IOException {
        try (Connection c = open()) {
            boolean empty;
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM songs")) {
                empty = rs.getInt(1) == 0;
            }
            if (empty) {
                seed(e);
                e.history.clear();          // making the sample playlists is not something to undo
                save(e);
                System.out.println("First run: created sample songs in " + dir.resolve("music.db"));
                return;
            }

            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT * FROM songs ORDER BY id")) {
                while (rs.next()) {
                    Song s = new Song(rs.getInt("id"), rs.getString("title"), rs.getString("artist"), rs.getString("album"),
                            rs.getString("genre"), rs.getInt("year"), rs.getInt("duration"),
                            rs.getInt("play_count"), rs.getInt("liked") != 0);
                    e.songs.put(s.id, s);
                }
            }
            int added = addMissingSamples(e);   // songs added to SAMPLE_SONGS since this database was made

            // Built-in lists have negative ids, so ordering by id descending keeps the user's playlists first
            // and then Liked Songs and All Songs, matching the order they were created in.
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT * FROM playlists ORDER BY rowid")) {
                while (rs.next()) {
                    Playlist p = new Playlist(rs.getInt("id"), rs.getString("name"));
                    e.playlists.put(p.id, p);
                }
            }
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT * FROM playlist_songs ORDER BY playlist_id, position")) {
                while (rs.next()) {
                    Playlist p = e.playlists.get(rs.getInt("playlist_id"));
                    if (p == null) continue;
                    long time = rs.getLong("added_at");
                    p.add(rs.getInt("song_id"), time);
                    e.lastStamp = Math.max(e.lastStamp, time);
                }
            }
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT song_id FROM recent ORDER BY position")) {
                while (rs.next()) e.playback.recent.addLast(rs.getInt(1));
            }
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT song_id FROM queue_items ORDER BY position")) {
                while (rs.next()) e.playback.queue.addLast(rs.getInt(1));
            }
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT song_id, played_at FROM plays ORDER BY position")) {
                while (rs.next()) e.listening.record(rs.getInt(1), rs.getLong(2));
            }

            Map<String, String> state = new HashMap<>();
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT key, value FROM state")) {
                while (rs.next()) state.put(rs.getString(1), rs.getString(2));
            }
            try {
                e.playback.repeat = state.getOrDefault("repeat", "off");
                if (!List.of("off", "all", "one").contains(e.playback.repeat)) e.playback.repeat = "off";
                e.playback.activePlaylistId = Integer.parseInt(state.getOrDefault("activePlaylist", "-1"));
                e.playback.currentSongId = Integer.parseInt(state.getOrDefault("currentSong", "-1"));
                e.playback.playlistPosSongId = Integer.parseInt(state.getOrDefault("playlistPos", "" + e.playback.currentSongId));
                e.nextPlaylistId = Integer.parseInt(state.getOrDefault("nextPlaylistId", "1"));
            } catch (RuntimeException ex) {
                System.out.println("Could not read the saved player state fully, using defaults where needed");
            }
            e.ensureBuiltIns();                 // also puts the new songs in All Songs
            if (added > 0) {
                save(e);
                System.out.println("New sample songs added to the library: " + added);
            }
        } catch (SQLException ex) {
            throw new IOException("Database error: " + ex.getMessage(), ex);
        }
    }

    /** Rewrites every table inside one transaction: either everything is saved or nothing changes. */
    void save(MusicEngine e) throws IOException {
        try (Connection c = open()) {
            c.setAutoCommit(false);
            try {
                try (Statement st = c.createStatement()) {
                    for (String table : List.of("songs", "playlists", "playlist_songs", "recent", "queue_items", "state", "plays")) {
                        st.executeUpdate("DELETE FROM " + table);
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO songs VALUES (?,?,?,?,?,?,?,?,?)")) {
                    for (Song s : e.songs.values()) {
                        ps.setInt(1, s.id);
                        ps.setString(2, s.title);
                        ps.setString(3, s.artist);
                        ps.setString(4, s.album);
                        ps.setString(5, s.genre);
                        ps.setInt(6, s.year);
                        ps.setInt(7, s.duration);
                        ps.setInt(8, s.playCount);
                        ps.setInt(9, s.liked ? 1 : 0);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                try (PreparedStatement pl = c.prepareStatement("INSERT INTO playlists (id, name) VALUES (?,?)");
                     PreparedStatement ps = c.prepareStatement("INSERT INTO playlist_songs VALUES (?,?,?,?)")) {
                    for (Playlist p : e.playlists.values()) {
                        pl.setInt(1, p.id);
                        pl.setString(2, p.name);
                        pl.addBatch();
                        int position = 0;
                        for (int songId : p.songIds) {
                            ps.setInt(1, p.id);
                            ps.setInt(2, position++);
                            ps.setInt(3, songId);
                            ps.setLong(4, p.addedAt.get(songId));
                            ps.addBatch();
                        }
                    }
                    pl.executeBatch();
                    ps.executeBatch();
                }
                saveIds(c, "recent", e.playback.recent);
                saveIds(c, "queue_items", e.playback.queue);
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO plays VALUES (?,?,?)")) {
                    int position = 0;
                    for (ListeningStats.Play play : e.listening.log) {
                        ps.setInt(1, position++);
                        ps.setInt(2, play.songId());
                        ps.setLong(3, play.time());
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO state VALUES (?,?)")) {
                    Map<String, String> state = Map.of(
                            "repeat", e.playback.repeat,
                            "activePlaylist", "" + e.playback.activePlaylistId,
                            "currentSong", "" + e.playback.currentSongId,
                            "playlistPos", "" + e.playback.playlistPosSongId,
                            "nextPlaylistId", "" + e.nextPlaylistId);
                    for (Map.Entry<String, String> entry : state.entrySet()) {
                        ps.setString(1, entry.getKey());
                        ps.setString(2, entry.getValue());
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                c.commit();
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            }
        } catch (SQLException ex) {
            throw new IOException("Database error: " + ex.getMessage(), ex);
        }
    }

    private static void saveIds(Connection c, String table, Iterable<Integer> ids) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + table + " VALUES (?,?)")) {
            int position = 0;
            for (int id : ids) {
                ps.setInt(1, position++);
                ps.setInt(2, id);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    // ------------------------------------------------------------------ sample data

    /**
     * The sample library: the songs listed in songs/Songs.txt. New songs go at the end of the list;
     * they join an existing library on the next start (see addMissingSamples).
     * Lengths are the album versions; when you add a song's audio file, its real length replaces this.
     * Year is the year the album came out; 0 means not known. (Bure Din's album and year could not be
     * confirmed; Bure Din and Tu Aake Dekhle get their real length from the audio file.)
     * Not private, so the tests can count the songs.
     */
    static final String[] SAMPLE_SONGS = {
        // title | artist | album | genre | year | seconds
        "What Do You Mean?|Justin Bieber|Purpose|Pop|2015|205",
        "Die For You|The Weeknd|Starboy|R&B|2016|260",
        "Blinding Lights|The Weeknd|After Hours|Synth-pop|2020|200",
        "Bure Din|Seedhe Maut|Unknown album|Hip-hop|0|180",
        "Tu Aake Dekhle|King|The Carnival|Hip-hop|2020|180",
        "Call Out My Name|The Weeknd|My Dear Melancholy,|R&B|2018|228",
        "Ivy|Frank Ocean|Blonde|R&B|2016|249",
        "Attention|Charlie Puth|Voicenotes|Pop|2018|211",
        "Treat You Better|Shawn Mendes|Illuminate|Pop|2016|187",
        "Die With A Smile|Lady Gaga, Bruno Mars|Mayhem|Pop|2025|251",
        "APT.|ROSÉ, Bruno Mars|Rosie|Pop|2024|169",
        "Espresso|Sabrina Carpenter|Short n' Sweet|Pop|2024|175",
        "Perfect|Ed Sheeran|÷ (Divide)|Pop|2017|263",
        "Until I Found You|Stephen Sanchez|Easy on My Eyes|Pop|2022|177",
        "BIRDS OF A FEATHER|Billie Eilish|Hit Me Hard and Soft|Pop|2024|210",
        "Levitating|Dua Lipa, DaBaby|Future Nostalgia|Pop|2020|203",
        "good 4 u|Olivia Rodrigo|SOUR|Pop|2021|178",
        "Heat Waves|Glass Animals|Dreamland|Indie|2020|238",
        "Dandelions|Ruth B.|Safe Haven|Pop|2017|233",
        "Beggin'|Måneskin|Chosen|Rock|2017|211",
        "As It Was|Harry Styles|Harry's House|Synth-pop|2022|167",
        "Night Changes|One Direction|Four|Pop|2014|226",
        "Kiss Me More|Doja Cat, SZA|Planet Her|Pop|2021|208",
        "Let Me Down Slowly|Alec Benjamin|Narrated for You|Pop|2018|169",
        "I Wanna Be Yours|Arctic Monkeys|AM|Indie|2013|184",
        "Sweater Weather|The Neighbourhood|I Love You.|Indie|2013|240",
        "Starboy|The Weeknd, Daft Punk|Starboy|R&B|2016|230",
        "Señorita|Shawn Mendes, Camila Cabello|Romance|Pop|2019|191",
        "Cruel Summer|Taylor Swift|Lover|Synth-pop|2019|178",
        "End of Beginning|Djo|Decide|Indie|2022|159",
    };

    /**
     * Adds every sample song that is not in the library yet (same title and artist), each with the next
     * free id. On the first run that is all of them (ids 1, 2, 3, ...); later, only songs added to
     * SAMPLE_SONGS since. Songs already in the library are never changed. Returns how many were added.
     */
    private static int addMissingSamples(MusicEngine e) {
        int nextId = 1;
        for (int id : e.songs.keySet()) nextId = Math.max(nextId, id + 1);

        int added = 0;
        for (String row : SAMPLE_SONGS) {
            String[] f = row.split("\\|");
            boolean inLibrary = false;
            for (Song s : e.songs.values()) {
                if (s.title.equalsIgnoreCase(f[0]) && s.artist.equalsIgnoreCase(f[1])) inLibrary = true;
            }
            if (!inLibrary) {
                Song s = new Song(nextId, f[0], f[1], f[2], f[3], Integer.parseInt(f[4]), Integer.parseInt(f[5]), 0, false);
                e.songs.put(s.id, s);
                nextId++;
                added++;
            }
        }
        return added;
    }

    /** First run only: every sample song, then the sample playlists. */
    private void seed(MusicEngine e) {
        addMissingSamples(e);
        e.ensureBuiltIns();
        samplePlaylist(e, "The Weeknd Mix", "Blinding Lights", "Die For You", "Call Out My Name", "Starboy");
        samplePlaylist(e, "Desi Hip-Hop", "Bure Din", "Tu Aake Dekhle");
        samplePlaylist(e, "Late Night R&B", "Ivy", "Die For You", "Call Out My Name", "Kiss Me More");
        samplePlaylist(e, "Pop Hits", "What Do You Mean?", "Attention", "Treat You Better", "Blinding Lights",
                "Espresso", "APT.", "Die With A Smile", "As It Was", "Levitating", "good 4 u", "Señorita",
                "Cruel Summer", "BIRDS OF A FEATHER");
        samplePlaylist(e, "Love Songs", "Perfect", "Until I Found You", "Die With A Smile", "Dandelions",
                "Night Changes", "Let Me Down Slowly", "I Wanna Be Yours");
        samplePlaylist(e, "Indie & Rock", "Heat Waves", "Sweater Weather", "End of Beginning",
                "I Wanna Be Yours", "Beggin'");
    }

    /** Makes a playlist from song titles. A title with no sample song stops the app, so a typo shows up at once. */
    private static void samplePlaylist(MusicEngine e, String name, String... titles) {
        Playlist p = e.createPlaylist(name);
        for (String title : titles) {
            Song found = null;
            for (Song s : e.songs.values()) {
                if (s.title.equals(title)) found = s;
            }
            if (found == null) throw new IllegalStateException("No sample song called " + title);
            e.addSong(p.id, found.id);
        }
    }
}
