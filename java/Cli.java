import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * VYBE in the terminal: the same MusicEngine and database as the website, with typed commands instead of pages.
 * There is no sound here; "play", "next" and "prev" move through the playlist and count plays just like the website.
 *
 * Start it with:   java -cp "lib/*" java/Main.java cli
 *
 * Before each command the data is loaded fresh from data/music.db and saved again afterwards,
 * so changes made here show up on the website after a restart of the server (and the other way round).
 * The undo history is kept here between commands, so 'undo' works across them.
 * Older command names still work next to the new ones: 'liked' = 'favourites', 'recent' = 'history',
 * 'stats' = 'insights'.
 */
public class Cli {
    private final Path base;               // the project folder: exported files go to its "exports" folder
    private final DataStore store;
    private final UndoHistory history = new UndoHistory();
    private MusicEngine engine;

    Cli(Path base) {
        this.base = base;
        this.store = new DataStore(base.resolve("data"));
    }

    void run() throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        System.out.println("VYBE (terminal). Type 'help' for commands, 'quit' to leave.");
        while (true) {
            System.out.print("\nvybe> ");
            System.out.flush();
            String line = in.readLine();
            if (line == null) break;
            line = line.trim();
            if (line.isEmpty()) continue;
            if (line.equalsIgnoreCase("quit") || line.equalsIgnoreCase("exit") || line.equalsIgnoreCase("q")) break;

            engine = new MusicEngine();
            store.load(engine);
            engine.history = history;
            try {
                if (handle(line)) store.save(engine);
            } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
                System.out.println("! " + e.getMessage());
            }
        }
        System.out.println("Bye.");
    }

    /** Runs one command. Returns true if something changed and must be saved. */
    private boolean handle(String line) {
        String[] parts = line.split("\\s+", 2);
        String cmd = parts[0].toLowerCase();
        String rest = parts.length > 1 ? parts[1].trim() : "";
        String[] a = rest.isEmpty() ? new String[0] : rest.split("\\s+");

        switch (cmd) {
            case "help", "?" -> help();
            case "songs", "library" -> printSongs(MusicEngine.LIBRARY_NAME, engine.songsOf(MusicEngine.LIBRARY_ID, rest));
            case "search" -> {
                need(a, 1, "search <text>");
                printSongs("Search: " + rest, engine.songsOf(MusicEngine.LIBRARY_ID, rest));
            }
            case "playlists", "lists" -> printPlaylists();
            case "show" -> {
                need(a, 1, "show <playlist>");
                Playlist p = engine.playlist(playlistId(a[0]));
                String query = rest.contains(" ") ? rest.substring(rest.indexOf(' ') + 1) : "";
                printSongs(p.name, engine.songsOf(p.id, query));
            }
            case "favourites", "favorites", "liked" -> printSongs(MusicEngine.FAVOURITES_NAME, engine.songsOf(MusicEngine.LIKED_ID, ""));
            case "new", "create" -> {
                need(a, 1, "new <name>");
                Playlist p = engine.createPlaylist(rest);
                System.out.println("Created playlist " + p.id + ": " + p.name);
                return true;
            }
            case "rename" -> {
                need(a, 2, "rename <playlist> <new name>");
                Playlist p = engine.renamePlaylist(playlistId(a[0]), rest.substring(rest.indexOf(' ') + 1));
                System.out.println("Renamed to " + p.name);
                return true;
            }
            case "delete" -> {
                need(a, 1, "delete <playlist>");
                Playlist p = engine.playlist(playlistId(a[0]));
                engine.deletePlaylist(p.id);
                System.out.println("Deleted " + p.name);
                return true;
            }
            case "add" -> {
                need(a, 2, "add <playlist> <song> [more songs...]");
                int pl = playlistId(a[0]);
                for (int id : songIds(a, 1)) {
                    engine.addSong(pl, id);
                    System.out.println("Added " + engine.song(id).title + " to " + engine.playlist(pl).name);
                }
                return true;
            }
            case "remove", "rm" -> {
                need(a, 2, "remove <playlist> <song> [more songs...]");
                int pl = playlistId(a[0]);
                for (int id : songIds(a, 1)) {
                    engine.removeSong(pl, id);
                    System.out.println("Removed " + engine.song(id).title + " from " + engine.playlist(pl).name);
                }
                return true;
            }
            case "shuffle" -> {
                need(a, 1, "shuffle <playlist>");
                int pl = playlistId(a[0]);
                engine.shuffle(pl);
                printSongs(engine.playlist(pl).name + " (shuffled)", engine.songsOf(pl, ""));
                return true;
            }
            case "sort" -> {
                need(a, 2, "sort <playlist> <title|artist|album|genre|year|duration|plays|added> [asc|desc]");
                int pl = playlistId(a[0]);
                engine.sort(pl, a[1].toLowerCase(), a.length > 2 ? a[2].toLowerCase() : "asc");
                printSongs(engine.playlist(pl).name, engine.songsOf(pl, ""));
                return true;
            }
            case "play" -> {
                need(a, 1, "play <song>   or   play <playlist> <song>");
                if (a.length == 1) engine.play(MusicEngine.LIBRARY_ID, number(a[0]));
                else engine.play(playlistId(a[0]), number(a[1]));
                nowPlaying();
                return true;
            }
            case "next", "n" -> {
                if (engine.next(false)) System.out.println("End of the playlist.");
                nowPlaying();
                return true;
            }
            case "prev", "previous", "p" -> {
                engine.previous();
                nowPlaying();
                return true;
            }
            case "now" -> nowPlaying();
            case "repeat" -> {
                need(a, 1, "repeat <off|all|one>");
                engine.setRepeat(a[0].toLowerCase());
                System.out.println("Repeat: " + a[0].toLowerCase());
                return true;
            }
            case "like" -> {
                need(a, 1, "like <song>");
                Song s = engine.toggleLike(number(a[0]));
                System.out.println(s.liked ? "Added " + s.title + " to Favourites" : "Removed " + s.title + " from Favourites");
                return true;
            }
            case "history", "recent" -> printSongs("History", engine.recentSongs(rest));
            case "top" -> printSongs("Most heard", engine.topSongs(10));
            case "clear-history", "clear-recent" -> {
                engine.recentClear();
                System.out.println("History cleared. (Type 'undo' to bring it back.)");
                return true;
            }
            case "undo" -> {
                System.out.println("Undone: " + engine.undo());
                String next = history.nextLabel();
                if (next != null) System.out.println("Next undo would be: " + next);
                return true;
            }
            case "insights", "stats" -> printStats();
            case "move" -> {
                need(a, 3, "move <playlist> <song> <up|down>");
                int pl = playlistId(a[0]);
                engine.moveSong(pl, number(a[1]), a[2].toLowerCase());
                printSongs(engine.playlist(pl).name, engine.songsOf(pl, ""));
                return true;
            }
            case "mixes" -> printMixes();
            case "mix" -> {
                need(a, 2, "mix <genre|artist|decade> <value>   (type 'mixes' to see what you can make)");
                Playlist p = engine.makeMix(a[0], rest.substring(rest.indexOf(' ') + 1));
                printSongs("Made " + p.name + ", playlist " + p.id, engine.songsOf(p.id, ""));
                return true;
            }
            case "export" -> {
                need(a, 1, "export <playlist> [file]");
                Playlist p = engine.playlist(playlistId(a[0]));
                Path file = a.length > 1 ? path(rest.substring(rest.indexOf(' ') + 1))
                                         : base.resolve("exports").resolve(PlaylistFile.fileName(p.name));
                writeFile(file, engine.exportPlaylist(p.id));
                System.out.println("Exported " + p.name + " (" + p.songIds.size() + " songs) to " + file);
            }
            case "import" -> {
                need(a, 1, "import <file>");
                MusicEngine.ImportResult r = engine.importPlaylist(readFile(path(rest)));
                Playlist p = r.playlist();
                printSongs("Imported " + p.name + ", playlist " + p.id, engine.songsOf(p.id, ""));
                if (!r.skipped().isEmpty()) {
                    System.out.println("Skipped, not in your library: " + String.join(", ", r.skipped()));
                }
                return true;
            }
            case "queue" -> {
                if (a.length == 0) {
                    printSongs("Queue", engine.queuedSongs());
                    return false;
                }
                switch (a[0].toLowerCase()) {
                    case "add" -> {
                        need(a, 2, "queue add <song>");
                        for (int id : songIds(a, 1)) engine.queueAdd(id);
                        printSongs("Queue", engine.queuedSongs());
                    }
                    case "remove", "rm" -> {
                        need(a, 2, "queue remove <position>");
                        engine.queueRemove(number(a[1]) - 1);
                        printSongs("Queue", engine.queuedSongs());
                    }
                    case "clear" -> {
                        engine.queueClear();
                        System.out.println("Queue cleared.");
                    }
                    default -> throw new IllegalArgumentException("Use: queue, queue add <song>, queue remove <position>, queue clear");
                }
                return true;
            }
            default -> System.out.println("Unknown command '" + cmd + "'. Type 'help'.");
        }
        return false;
    }

    // ------------------------------------------------------------------ printing

    private void help() {
        System.out.println("""
            Songs and playlists are referred to by their number (#). For playlists you can also use 'library' or 'favourites'.

              songs [text]                 the library: every song (optionally filtered)
              search <text>                search by title or artist
              playlists                    list playlists
              show <playlist> [text]       songs in a playlist
              favourites                   your favourite songs
              new <name>                   create a playlist
              rename <playlist> <name>     rename a playlist
              delete <playlist>            delete a playlist
              add <playlist> <song>...     add one or more songs
              remove <playlist> <song>...  remove one or more songs
              move <playlist> <song> <up|down>   move a song one place up or down
              shuffle <playlist>           shuffle the order
              sort <playlist> <field> [asc|desc]
                                           field: title artist album genre year duration plays added
              mixes                        the Smart Mixes you can make
              mix <genre|artist|decade> <value>   make one, e.g. mix genre Pop, mix decade 2010s
              export <playlist> [file]     save a playlist as a text file (default: the exports folder)
              import <file>                make a playlist from a playlist file
              play <song>                  play from the library
              play <playlist> <song>       play from a playlist
              next / prev / now            move through the playlist (no sound)
              repeat <off|all|one>
              like <song>                  add to / remove from Favourites
              queue                        show the queue
              queue add <song>... / queue remove <pos> / queue clear
              history [text]               songs you played lately
              clear-history                empty the history
              top                          your 10 most heard songs
              insights                     listening insights: totals, top artists and genres, last 7 days
              undo                         undo the last change to playlists, favourites, the queue or history
              quit""");
    }

    private void printSongs(String heading, List<Song> list) {
        System.out.println(heading + " (" + list.size() + ")");
        if (list.isEmpty()) {
            System.out.println("  (empty)");
            return;
        }
        Song current = engine.currentSong();
        int pos = 1;
        for (Song s : list) {
            String mark = current != null && current.id == s.id ? ">" : " ";
            System.out.printf("%s %2d. #%-3d %-28s %-22s %5s %s%n", mark, pos++, s.id,
                    cut(s.title, 28), cut(s.artist, 22), time(s.duration), s.liked ? "<3" : "");
        }
    }

    private void printPlaylists() {
        System.out.printf("  %-11s %-30s %s%n", "#", "Name", "Songs");
        System.out.printf("  %-11s %-30s %d%n", "library", MusicEngine.LIBRARY_NAME, engine.playlist(MusicEngine.LIBRARY_ID).songIds.size());
        System.out.printf("  %-11s %-30s %d%n", "favourites", MusicEngine.FAVOURITES_NAME, engine.playlist(MusicEngine.LIKED_ID).songIds.size());
        for (Playlist p : engine.userPlaylists()) {
            System.out.printf("  %-11d %-30s %d%n", p.id, cut(p.name, 30), p.songIds.size());
        }
    }

    private void printMixes() {
        System.out.println("Smart Mixes you can make (type: mix <kind> <value>)");
        for (MusicEngine.MixChoice c : engine.mixChoices()) {
            System.out.printf("  %-7s %-22s -> %-26s %d songs%n", c.type(), cut(c.value(), 22), cut(c.name(), 26), c.songs().size());
        }
    }

    private void printStats() {
        ListeningStats.Report r = engine.stats();
        System.out.println("Insights");
        System.out.println("  All time:  " + plays(r.totalPlays()) + ", " + r.totalSeconds() / 60 + " minutes, "
                + r.songsPlayed() + " of " + r.songCount() + " songs played");
        if (r.topSong() != null) System.out.println("  Top song:  " + r.topSong().title + " - " + r.topSong().artist);
        if (r.favouriteTime() != null) System.out.println("  You listen most in the " + r.favouriteTime().toLowerCase());
        printCounts("Top artists", r.topArtists());
        printCounts("Top genres", r.topGenres());
        System.out.println("  Last 7 days (" + plays(r.weekPlays()) + ", " + r.weekSeconds() / 60 + " minutes)");
        int most = 1;
        for (ListeningStats.Day d : r.week()) most = Math.max(most, d.plays());
        for (ListeningStats.Day d : r.week()) {
            String day = d.date().getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);   // "Mon"
            System.out.printf("    %s  %-30s %d%n", day, "#".repeat(d.plays() * 30 / most), d.plays());
        }
    }

    private static void printCounts(String heading, List<ListeningStats.Count> counts) {
        System.out.println("  " + heading + ":");
        if (counts.isEmpty()) System.out.println("    (nothing played yet)");
        int rank = 1;
        for (ListeningStats.Count c : counts) {
            System.out.printf("    %d. %-24s %9s  %4d min%n", rank++, cut(c.name(), 24), plays(c.plays()), c.seconds() / 60);
        }
    }

    private static String plays(int n) {
        return n + (n == 1 ? " play" : " plays");
    }

    private void nowPlaying() {
        Song s = engine.currentSong();
        if (s == null) {
            System.out.println("Nothing is playing.");
            return;
        }
        System.out.println("Now playing: " + s.title + " - " + s.artist + "  (" + time(s.duration) + ", no sound)");
        System.out.println("From: " + engine.activePlaylist().name + "   Repeat: " + engine.playback.repeat);
        List<String> names = new ArrayList<>();              // what plays next: queued songs first, then the playlist
        for (Song q : engine.queuedSongs()) names.add(q.title);
        for (Song u : engine.upNext(3)) names.add(u.title);
        if (!names.isEmpty()) System.out.println("Queue: " + String.join(", ", names.subList(0, Math.min(3, names.size()))));
    }

    // ------------------------------------------------------------------ parsing helpers

    private static void need(String[] a, int n, String usage) {
        if (a.length < n) throw new IllegalArgumentException("Use: " + usage);
    }

    private static int number(String text) {
        try {
            return Integer.parseInt(text.replace("#", ""));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + text + "' is not a number");
        }
    }

    private static int playlistId(String text) {
        return switch (text.toLowerCase()) {
            case "library", "all" -> MusicEngine.LIBRARY_ID;
            case "favourites", "favorites", "fav", "liked" -> MusicEngine.LIKED_ID;
            default -> number(text);
        };
    }

    private static List<Integer> songIds(String[] a, int from) {
        List<Integer> ids = new ArrayList<>();
        for (String s : Arrays.copyOfRange(a, from, a.length)) ids.add(number(s));
        return ids;
    }

    /** A path you typed. Quotes (added when you drag a file into the terminal) are removed;
     *  a relative path starts in the project folder. */
    private Path path(String typed) {
        Path p = Path.of(typed.replace("\"", "").trim());
        return p.isAbsolute() ? p : base.resolve(p);
    }

    private static String readFile(Path file) {
        try {
            if (!Files.isRegularFile(file)) throw new IllegalArgumentException("No file at " + file);
            if (Files.size(file) > PlaylistFile.MAX_SIZE) throw new IllegalArgumentException(PlaylistFile.TOO_BIG);
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not read " + file + ": " + e.getMessage());
        }
    }

    private static void writeFile(Path file, String text) {
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Files.writeString(file, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not write " + file + ": " + e.getMessage());
        }
    }

    private static String time(int seconds) {
        return seconds / 60 + ":" + String.format("%02d", seconds % 60);
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
