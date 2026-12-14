import java.util.ArrayList;
import java.util.List;

/**
 * Playlist files: a playlist saved as plain text (export), and read back in (import).
 *
 * You can open one in Notepad. It looks like this:
 *
 *     VYBE playlist
 *     Name: Pop Hits
 *     # One song per line: title | artist
 *     What Do You Mean? | Justin Bieber
 *     Attention | Charlie Puth
 *
 * Line 1 says what the file is, line 2 gives the playlist's name, then comes one song per line.
 * Lines starting with # are notes, and empty lines are skipped.
 * Songs are written by title and artist, not by id, because ids can be different on another computer.
 *
 * read() checks the file line by line. When something is wrong it throws IllegalArgumentException with a
 * message saying which line and what is wrong; the web page and the terminal show that message as it is.
 */
class PlaylistFile {
    static final String HEADER = "VYBE playlist";
    static final int MAX_SIZE = 100_000;     // characters (bytes when uploaded): far more than any playlist needs
    static final String TOO_BIG = "The file is too big (over 100 KB), so it can't be a VYBE playlist file";

    /** One song line of the file. */
    record Entry(String title, String artist) {}

    /** A file that passed every check: the playlist's name and its songs in order. */
    record Contents(String name, List<Entry> songs) {}

    // ------------------------------------------------------------------ export

    /** The text of a playlist file. */
    static String write(String name, List<Song> songs) {
        StringBuilder b = new StringBuilder();
        b.append(HEADER).append('\n');
        b.append("Name: ").append(name).append('\n');
        b.append("# One song per line: title | artist\n");
        for (Song s : songs) {
            b.append(s.title).append(" | ").append(s.artist).append('\n');
        }
        return b.toString();
    }

    /** A safe file name for a playlist: "Late Night R&B" -> "late-night-r-b.txt". */
    static String fileName(String playlistName) {
        String slug = playlistName.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return (slug.isEmpty() ? "playlist" : slug) + ".txt";
    }

    // ------------------------------------------------------------------ import

    /** Reads and checks a playlist file. Throws an error that names the bad line if anything is wrong. */
    static Contents read(String text) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("The file is empty");
        if (text.length() > MAX_SIZE) throw new IllegalArgumentException(TOO_BIG);
        if (text.startsWith("﻿")) text = text.substring(1);     // an invisible mark Notepad can put at the start

        String[] lines = text.split("\\R");                          // \R = a line break of any kind (Windows, Mac, Linux)

        // Line 1: what the file is
        if (!lines[0].trim().equalsIgnoreCase(HEADER)) {
            throw new IllegalArgumentException("This is not a VYBE playlist file: line 1 should say \"" + HEADER + "\"");
        }

        // Line 2: the playlist's name
        String nameLine = lines.length > 1 ? lines[1].trim() : "";
        if (!nameLine.toLowerCase().startsWith("name:")) {
            throw new IllegalArgumentException("Line 2 should give the playlist's name, like \"Name: Road Trip\"");
        }
        String name = nameLine.substring("name:".length()).trim();
        if (name.isEmpty()) throw new IllegalArgumentException("Line 2: the playlist's name is empty");
        if (name.length() > 40) throw new IllegalArgumentException("Line 2: the playlist's name is longer than 40 characters");

        // Line 3 onwards: one song per line
        List<Entry> songs = new ArrayList<>();
        for (int i = 2; i < lines.length; i++) {
            String line = lines[i].trim();
            int lineNumber = i + 1;                                  // people count lines from 1
            if (line.isEmpty() || line.startsWith("#")) continue;

            String[] parts = line.split("\\|");
            if (parts.length != 2) {
                throw new IllegalArgumentException("Line " + lineNumber + " should be \"title | artist\", but it is: " + shorten(line));
            }
            String title = parts[0].trim();
            String artist = parts[1].trim();
            if (title.isEmpty()) throw new IllegalArgumentException("Line " + lineNumber + ": the song's title is missing");
            if (artist.isEmpty()) throw new IllegalArgumentException("Line " + lineNumber + ": the artist is missing");
            songs.add(new Entry(title, artist));
        }
        return new Contents(name, songs);
    }

    private static String shorten(String line) {
        return line.length() <= 50 ? line : line.substring(0, 49) + "…";
    }
}
