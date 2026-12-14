import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tests for the engine. No test library needed: run from the project folder with
 *
 *     java java/Tests.java
 *
 * Every test starts from a fresh engine holding all the sample songs (loaded from an empty temp folder).
 * On a fresh library the songs have ids 1, 2, 3, ... in the order of DataStore.SAMPLE_SONGS.
 */
public class Tests {
    static int passed = 0;
    static int failed = 0;
    static final int SONGS = DataStore.SAMPLE_SONGS.length;   // how many sample songs; the last one has id SONGS

    interface Body { void run() throws Exception; }

    static void test(String name, Body body) {
        try {
            body.run();
            passed++;
            System.out.println("PASS  " + name);
        } catch (Throwable t) {
            failed++;
            System.out.println("FAIL  " + name + "  ->  " + t);
        }
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void equal(Object expected, Object actual, String what) {
        if (!expected.equals(actual)) throw new AssertionError(what + ": expected " + expected + " but got " + actual);
    }

    /** Runs the code and checks that it throws IllegalArgumentException (the engine's "bad input" error). */
    static void rejects(Body body, String what) {
        try {
            body.run();
        } catch (IllegalArgumentException e) {
            return;
        } catch (Exception e) {
            throw new AssertionError(what + ": wrong kind of error " + e);
        }
        throw new AssertionError(what + ": should have been rejected");
    }

    static MusicEngine fresh() throws Exception {
        Path dir = Files.createTempDirectory("playlist-test");
        MusicEngine e = new MusicEngine();
        new DataStore(dir).load(e);
        return e;
    }

    static List<Integer> ids(List<Song> songs) {
        List<Integer> out = new ArrayList<>();
        for (Song s : songs) out.add(s.id);
        return out;
    }

    public static void main(String[] args) {
        // ---- 1. add and remove
        test("sample data loads every sample song, ids in list order", () -> {
            MusicEngine e = fresh();
            equal(SONGS, e.songs.size(), "song count");
            equal("What Do You Mean?", e.song(1).title, "first song");
            equal(DataStore.SAMPLE_SONGS[SONGS - 1].split("\\|")[0], e.song(SONGS).title, "last song");
        });

        test("add and remove a song in a playlist", () -> {
            MusicEngine e = fresh();
            int p = e.createPlaylist("Test").id;
            e.addSong(p, 1);
            e.addSong(p, 2);
            equal(List.of(1, 2), e.playlist(p).songIds, "after add");
            e.removeSong(p, 1);
            equal(List.of(2), e.playlist(p).songIds, "after remove");
        });

        test("duplicate add and removing a missing song are rejected", () -> {
            MusicEngine e = fresh();
            int p = e.createPlaylist("Test").id;
            e.addSong(p, 1);
            rejects(() -> e.addSong(p, 1), "duplicate add");
            rejects(() -> e.removeSong(p, 2), "remove missing");
        });

        test("built-in lists can't be edited, duplicate playlist names refused", () -> {
            MusicEngine e = fresh();
            rejects(() -> e.addSong(MusicEngine.LIBRARY_ID, 1), "edit All Songs");
            e.createPlaylist("Gym");
            rejects(() -> e.createPlaylist("gym"), "same name, other case");
            rejects(() -> e.createPlaylist("   "), "empty name");
        });

        // ---- 2. next / previous
        test("next and previous walk through the playlist", () -> {
            MusicEngine e = fresh();
            e.play(MusicEngine.LIBRARY_ID, 1);
            e.next(false);
            equal(2, e.playback.currentSongId, "after next");
            e.previous();
            equal(1, e.playback.currentSongId, "after previous");
        });

        test("repeat off stops at the end, repeat all wraps", () -> {
            MusicEngine e = fresh();
            e.play(MusicEngine.LIBRARY_ID, SONGS);
            check(e.next(true), "off: should report the end");
            equal(SONGS, e.playback.currentSongId, "off: stays on last song");
            e.setRepeat("all");
            check(!e.next(true), "all: should not end");
            equal(1, e.playback.currentSongId, "all: wraps to first");
            e.previous();
            equal(SONGS, e.playback.currentSongId, "all: previous wraps to last");
        });

        test("repeat one replays the same song when it ends by itself", () -> {
            MusicEngine e = fresh();
            e.setRepeat("one");
            e.play(MusicEngine.LIBRARY_ID, 3);
            e.next(true);
            equal(3, e.playback.currentSongId, "auto next");
            e.next(false);
            equal(4, e.playback.currentSongId, "pressing next still moves on");
            rejects(() -> e.setRepeat("sometimes"), "bad repeat mode");
        });

        test("queue is first-in first-out and the playlist resumes after it", () -> {
            MusicEngine e = fresh();
            e.play(MusicEngine.LIBRARY_ID, 1);
            e.queueAdd(7);
            e.queueAdd(5);
            e.next(false);
            equal(7, e.playback.currentSongId, "first queued");
            e.next(false);
            equal(5, e.playback.currentSongId, "second queued");
            e.next(false);
            equal(2, e.playback.currentSongId, "playlist resumes after song 1");
        });

        // ---- 3. shuffle
        test("shuffle keeps exactly the same songs", () -> {
            MusicEngine e = fresh();
            List<Integer> before = new ArrayList<>(e.playlist(MusicEngine.LIBRARY_ID).songIds);
            e.shuffle(MusicEngine.LIBRARY_ID);
            List<Integer> after = e.playlist(MusicEngine.LIBRARY_ID).songIds;
            equal(before.size(), after.size(), "size");
            equal(new HashSet<>(before), new HashSet<>(after), "same songs");
        });

        // ---- 4. recently played
        test("recently played: newest first, no duplicates, max 20", () -> {
            MusicEngine e = fresh();
            for (int i = 0; i < 2 * SONGS; i++) e.recordPlay(1 + i % SONGS);   // every song, twice
            equal(Math.min(20, SONGS), e.playback.recent.size(), "limit");
            equal(new HashSet<>(e.playback.recent).size(), e.playback.recent.size(), "no duplicates");
            e.recordPlay(4);
            equal(4, e.recentSongs("").get(0).id, "newest first");
        });

        test("clearing recently played empties it but keeps play counts", () -> {
            MusicEngine e = fresh();
            int before = e.song(2).playCount;
            e.recordPlay(2);
            e.recordPlay(5);
            e.recentClear();
            equal(0, e.recentSongs("").size(), "recent after clear");
            equal(before + 1, e.song(2).playCount, "play count kept");
        });

        test("most played: most plays first, ties by title, unplayed songs left out", () -> {
            MusicEngine e = fresh();
            for (int i = 0; i < 3; i++) e.recordPlay(5);      // Tu Aake Dekhle x3
            for (int i = 0; i < 2; i++) e.recordPlay(3);      // Blinding Lights x2
            for (int i = 0; i < 2; i++) e.recordPlay(8);      // Attention x2 (comes before Blinding Lights by title)
            equal(List.of(5, 8, 3), ids(e.topSongs(10)), "order");
            equal(List.of(5, 8), ids(e.topSongs(2)), "limit");
            equal(0, fresh().topSongs(10).size(), "nothing played yet");
        });

        // ---- 5. search
        test("search finds by title or artist, ignoring case", () -> {
            MusicEngine e = fresh();
            int weeknd = 0;                                  // sample songs with "weeknd" in the title or artist
            for (String row : DataStore.SAMPLE_SONGS) {
                String[] f = row.split("\\|");
                if ((f[0] + " " + f[1]).toLowerCase().contains("weeknd")) weeknd++;
            }
            List<Integer> byArtist = ids(e.songsOf(MusicEngine.LIBRARY_ID, "WEEKND"));
            equal(weeknd, byArtist.size(), "The Weeknd songs");
            List<Integer> byTitle = ids(e.songsOf(MusicEngine.LIBRARY_ID, "blinding"));
            equal(List.of(3), byTitle, "title search");
            equal(0, e.songsOf(MusicEngine.LIBRARY_ID, "zzzz").size(), "no match");
            equal(SONGS, e.songsOf(MusicEngine.LIBRARY_ID, "").size(), "empty query = everything");
        });

        // ---- 6. sort
        test("every sort field works, ascending and descending", () -> {
            MusicEngine e = fresh();
            for (String field : List.of("title", "artist", "album", "genre", "year", "duration", "plays", "added")) {
                e.sort(MusicEngine.LIBRARY_ID, field, "asc");
                List<Integer> asc = new ArrayList<>(e.playlist(MusicEngine.LIBRARY_ID).songIds);
                e.sort(MusicEngine.LIBRARY_ID, field, "desc");
                equal(SONGS, e.playlist(MusicEngine.LIBRARY_ID).songIds.size(), field + " keeps all songs");
                check(!asc.isEmpty(), field);
            }
            e.sort(MusicEngine.LIBRARY_ID, "title", "asc");
            List<Song> sorted = e.songsOf(MusicEngine.LIBRARY_ID, "");
            for (int i = 1; i < sorted.size(); i++) {
                check(sorted.get(i - 1).title.compareToIgnoreCase(sorted.get(i).title) <= 0, "title order");
            }
            e.sort(MusicEngine.LIBRARY_ID, "duration", "desc");
            sorted = e.songsOf(MusicEngine.LIBRARY_ID, "");
            for (int i = 1; i < sorted.size(); i++) {
                check(sorted.get(i - 1).duration >= sorted.get(i).duration, "duration desc");
            }
            rejects(() -> e.sort(MusicEngine.LIBRARY_ID, "colour", "asc"), "unknown field");
            rejects(() -> e.sort(MusicEngine.LIBRARY_ID, "title", "sideways"), "bad order");
        });

        // ---- extras
        test("queue: remove one song and clear", () -> {
            MusicEngine e = fresh();
            e.queueAdd(4);
            e.queueAdd(6);
            e.queueAdd(8);
            e.queueRemove(1);
            equal(List.of(4, 8), ids(e.queuedSongs()), "after removing the middle one");
            rejects(() -> e.queueRemove(5), "position out of range");
            e.queueClear();
            equal(0, e.queuedSongs().size(), "after clear");
        });

        test("liking a song puts it in Liked Songs", () -> {
            MusicEngine e = fresh();
            e.toggleLike(2);
            check(e.playlist(MusicEngine.LIKED_ID).contains(2), "liked");
            e.toggleLike(2);
            check(!e.playlist(MusicEngine.LIKED_ID).contains(2), "unliked");
        });

        // ---- undo (a stack: the last change is undone first)
        test("undo puts back a removed song in its old place, then the add before it", () -> {
            MusicEngine e = fresh();
            int p = e.createPlaylist("Undo me").id;
            e.addSong(p, 1);
            e.addSong(p, 2);
            e.addSong(p, 3);
            e.removeSong(p, 2);
            equal("Remove \"Die For You\" from Undo me", e.history.nextLabel(), "label of the newest step");
            e.undo();
            equal(List.of(1, 2, 3), e.playlist(p).songIds, "song back in the middle");
            e.undo();
            equal(List.of(1, 2), e.playlist(p).songIds, "then the last add is undone");
        });

        test("undo reverses shuffle, sort, rename, delete and create", () -> {
            MusicEngine e = fresh();
            List<Integer> order = new ArrayList<>(e.playlist(MusicEngine.LIBRARY_ID).songIds);
            e.sort(MusicEngine.LIBRARY_ID, "title", "desc");
            e.shuffle(MusicEngine.LIBRARY_ID);
            e.undo();
            e.undo();
            equal(order, e.playlist(MusicEngine.LIBRARY_ID).songIds, "original order back");

            int p = e.userPlaylists().get(0).id;
            String name = e.playlist(p).name;
            List<Integer> songs = new ArrayList<>(e.playlist(p).songIds);
            e.renamePlaylist(p, "Renamed");
            e.deletePlaylist(p);
            check(!e.playlists.containsKey(p), "deleted");
            e.undo();
            equal("Renamed", e.playlist(p).name, "playlist back after undoing delete");
            equal(songs, e.playlist(p).songIds, "with its songs in order");
            e.undo();
            equal(name, e.playlist(p).name, "old name back");

            int made = e.createPlaylist("Brand new").id;
            e.undo();
            check(!e.playlists.containsKey(made), "undoing create removes the playlist");
        });

        test("undo brings back likes and cleared history, but keeps play counts", () -> {
            MusicEngine e = fresh();
            e.toggleLike(4);
            e.undo();
            check(!e.song(4).liked && !e.playlist(MusicEngine.LIKED_ID).contains(4), "like undone");

            e.recordPlay(7);
            e.recordPlay(8);
            int plays = e.song(8).playCount;
            e.recentClear();
            equal(0, e.recentSongs("").size(), "cleared");
            equal("Clear recently played", e.history.nextLabel(), "label");
            e.undo();
            equal(List.of(8, 7), ids(e.recentSongs("")), "history back, newest first");
            equal(plays, e.song(8).playCount, "play count unchanged");
        });

        test("undo with nothing to undo is refused; only the last 20 steps are kept", () -> {
            MusicEngine e = fresh();
            rejects(e::undo, "empty history");
            rejects(() -> e.addSong(MusicEngine.LIBRARY_ID, 1), "a refused change");
            equal(0, e.history.size(), "refused changes are not remembered");
            for (int i = 0; i < 25; i++) e.shuffle(MusicEngine.LIBRARY_ID);
            equal(UndoHistory.LIMIT, e.history.size(), "capped at the limit");
        });

        // ---- listening stats (HashMap counting)
        test("stats: totals, top artists and genres, top song", () -> {
            MusicEngine e = fresh();
            for (int i = 0; i < 3; i++) e.recordPlay(2);   // Die For You, The Weeknd, R&B, 260 s
            e.recordPlay(3);                                // Blinding Lights, The Weeknd, Synth-pop, 200 s
            e.recordPlay(8);                                // Attention, Charlie Puth, Pop, 211 s
            e.recordPlay(8);
            ListeningStats.Report r = e.stats();
            equal(6, r.totalPlays(), "total plays");
            equal(3 * 260 + 200 + 2 * 211, r.totalSeconds(), "total seconds");
            equal(3, r.songsPlayed(), "different songs played");
            equal("Die For You", r.topSong().title, "top song");
            equal("The Weeknd", r.topArtists().get(0).name(), "top artist");
            equal(4, r.topArtists().get(0).plays(), "The Weeknd's plays add up across songs");
            equal("R&B", r.topGenres().get(0).name(), "top genre");
            equal(6, r.weekPlays(), "today's plays are in the last 7 days");
        });

        test("stats: plays per day for the last 7 days and favourite time of day", () -> {
            MusicEngine e = fresh();
            java.time.ZoneId zone = java.time.ZoneId.of("UTC");
            java.time.LocalDate today = java.time.LocalDate.of(2026, 12, 14);
            long day = 24L * 3600 * 1000;
            long midnightToday = today.atStartOfDay(zone).toInstant().toEpochMilli();
            e.listening.record(1, midnightToday + 20 * 3600 * 1000);        // today, 8 pm (evening)
            e.listening.record(2, midnightToday + 19 * 3600 * 1000);        // today, 7 pm (evening)
            e.listening.record(3, midnightToday - 2 * day + 9 * 3600 * 1000);  // 2 days ago, 9 am (morning)
            e.listening.record(4, midnightToday - 10 * day);                // too old for the week
            ListeningStats.Report r = e.listening.report(e.songs, zone, today);
            equal(7, r.week().size(), "seven days");
            equal(today, r.week().get(6).date(), "ends today");
            equal(2, r.week().get(6).plays(), "two plays today");
            equal(1, r.week().get(4).plays(), "one play two days ago");
            equal(3, r.weekPlays(), "week total leaves out the old play");
            equal("Evening", r.favouriteTime(), "favourite time");
            equal("Night", ListeningStats.partOfDay(2), "2 am is night");
        });

        test("save then load gives back the same data", () -> {
            Path dir = Files.createTempDirectory("playlist-roundtrip");
            MusicEngine a = new MusicEngine();
            DataStore store = new DataStore(dir);
            store.load(a);
            int p = a.createPlaylist("Round trip").id;
            a.addSong(p, 3);
            a.addSong(p, 1);
            a.toggleLike(5);
            a.play(p, 3);
            a.queueAdd(8);
            store.save(a);

            MusicEngine b = new MusicEngine();
            new DataStore(dir).load(b);
            equal(List.of(3, 1), b.playlist(p).songIds, "playlist order");
            check(b.song(5).liked, "like kept");
            equal(3, b.playback.currentSongId, "current song");
            equal(List.of(8), new ArrayList<>(b.playback.queue), "queue");
            Set<Integer> recent = new HashSet<>(b.playback.recent);
            check(recent.contains(3), "recently played kept");
            equal(a.listening.log.size(), b.listening.log.size(), "stats log kept");
            equal(3, b.listening.log.peekLast().songId(), "newest play in the log");
        });

        test("a song added to SAMPLE_SONGS later joins an existing library; nothing else changes", () -> {
            Path dir = Files.createTempDirectory("playlist-new-songs");
            MusicEngine a = new MusicEngine();
            DataStore store = new DataStore(dir);
            store.load(a);
            a.songs.remove(SONGS);                 // pretend the database was made before the last song was in the list
            a.ensureBuiltIns();
            int p = a.createPlaylist("Mine").id;
            a.addSong(p, 3);
            a.toggleLike(5);
            a.recordPlay(2);
            store.save(a);

            MusicEngine b = new MusicEngine();
            new DataStore(dir).load(b);
            equal(SONGS, b.songs.size(), "the missing song was added");
            equal(DataStore.SAMPLE_SONGS[SONGS - 1].split("\\|")[0], b.song(SONGS).title, "with the next free id");
            check(b.playlist(MusicEngine.LIBRARY_ID).contains(SONGS), "and is in All Songs");
            equal(List.of(3), b.playlist(p).songIds, "playlist unchanged");
            check(b.song(5).liked, "like kept");
            equal(a.song(2).playCount, b.song(2).playCount, "play count kept");
            equal(a.listening.log.size(), b.listening.log.size(), "stats log kept");

            MusicEngine c = new MusicEngine();
            new DataStore(dir).load(c);
            equal(SONGS, c.songs.size(), "the next start adds nothing twice");
        });

        System.out.println();
        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
