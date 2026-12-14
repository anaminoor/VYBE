import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Listening stats: a log of every play, and the numbers the Insights page shows.
 *
 * Data structures:
 *   - log     : ArrayDeque of plays (song id + time), oldest first. At 2000 plays the oldest is dropped.
 *   - HashMap : counts plays per artist, per genre, per day and per part of the day.
 *               map.merge(key, value, sum) adds to a key's total, or starts it if the key is new.
 *   - the totals are then copied into a list and sorted with a Comparator (most plays first).
 *
 * "All time" numbers come from each song's play count (so plays from before the log existed count too);
 * "last 7 days" and "favourite time" come from the log, because they need to know when each play was.
 */
class ListeningStats {
    static final int LOG_LIMIT = 2000;
    static final int TOP = 5;                 // how many artists / genres the page lists
    static final List<String> PARTS = List.of("Morning", "Afternoon", "Evening", "Night");

    /** One play: which song, and when (milliseconds since 1970, like System.currentTimeMillis). */
    record Play(int songId, long time) {}

    /** A total for one artist or genre: number of plays and seconds of music. */
    record Count(String name, int plays, int seconds) {
        Count plus(Count other) {
            return new Count(name, plays + other.plays, seconds + other.seconds);
        }
    }

    record Day(LocalDate date, int plays, int seconds) {}

    record Report(int totalPlays, int totalSeconds, int songsPlayed, int songCount, Song topSong,
                  List<Count> topArtists, List<Count> topGenres,
                  List<Day> week, int weekPlays, int weekSeconds, String favouriteTime) {}

    final ArrayDeque<Play> log = new ArrayDeque<>();

    void record(int songId, long time) {
        log.addLast(new Play(songId, time));
        while (log.size() > LOG_LIMIT) log.removeFirst();
    }

    /** Works out every number on the Insights page. today and zone decide which days count as "the last 7". */
    Report report(Map<Integer, Song> songs, ZoneId zone, LocalDate today) {
        // ---- all time, from each song's play count
        int totalPlays = 0;
        int totalSeconds = 0;
        int songsPlayed = 0;
        Song topSong = null;
        Map<String, Count> artists = new HashMap<>();
        Map<String, Count> genres = new HashMap<>();
        for (Song s : songs.values()) {
            if (s.playCount == 0) continue;
            int seconds = s.playCount * s.duration;
            totalPlays += s.playCount;
            totalSeconds += seconds;
            songsPlayed++;
            if (topSong == null || s.playCount > topSong.playCount
                    || (s.playCount == topSong.playCount && s.title.compareToIgnoreCase(topSong.title) < 0)) {
                topSong = s;
            }
            artists.merge(s.artist, new Count(s.artist, s.playCount, seconds), Count::plus);
            genres.merge(s.genre, new Count(s.genre, s.playCount, seconds), Count::plus);
        }

        // ---- from the log: plays per day (last 7 days) and per part of the day (all of the log)
        LocalDate first = today.minusDays(6);
        Map<LocalDate, Integer> playsPerDay = new HashMap<>();
        Map<LocalDate, Integer> secondsPerDay = new HashMap<>();
        Map<String, Integer> perPart = new HashMap<>();
        for (Play p : log) {
            Song s = songs.get(p.songId());
            if (s == null) continue;                               // a song that no longer exists
            ZonedDateTime when = Instant.ofEpochMilli(p.time()).atZone(zone);
            perPart.merge(partOfDay(when.getHour()), 1, Integer::sum);
            LocalDate day = when.toLocalDate();
            if (day.isBefore(first) || day.isAfter(today)) continue;
            playsPerDay.merge(day, 1, Integer::sum);
            secondsPerDay.merge(day, s.duration, Integer::sum);
        }

        List<Day> week = new ArrayList<>();
        int weekPlays = 0;
        int weekSeconds = 0;
        for (LocalDate d = first; !d.isAfter(today); d = d.plusDays(1)) {
            int plays = playsPerDay.getOrDefault(d, 0);
            int seconds = secondsPerDay.getOrDefault(d, 0);
            week.add(new Day(d, plays, seconds));
            weekPlays += plays;
            weekSeconds += seconds;
        }

        String favourite = null;                                   // the part of the day with the most plays
        for (String part : PARTS) {
            int n = perPart.getOrDefault(part, 0);
            if (n > 0 && (favourite == null || n > perPart.get(favourite))) favourite = part;
        }

        return new Report(totalPlays, totalSeconds, songsPlayed, songs.size(), topSong,
                top(artists), top(genres), week, weekPlays, weekSeconds, favourite);
    }

    /** The biggest totals first (ties in name order), at most TOP of them. */
    private static List<Count> top(Map<String, Count> totals) {
        List<Count> list = new ArrayList<>(totals.values());
        list.sort(Comparator.comparingInt(Count::plays).reversed()
                .thenComparing(c -> c.name().toLowerCase()));
        return list.size() > TOP ? new ArrayList<>(list.subList(0, TOP)) : list;
    }

    static String partOfDay(int hour) {
        if (hour >= 5 && hour < 12) return "Morning";
        if (hour >= 12 && hour < 17) return "Afternoon";
        if (hour >= 17 && hour < 21) return "Evening";
        return "Night";
    }
}
