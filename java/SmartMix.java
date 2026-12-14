import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * A Smart Mix: a playlist VYBE makes for you from a rule, such as "every Pop song".
 *
 * This is an abstract class. It holds what every mix has in common (the value it is about, and how to
 * collect its songs), but it leaves two methods without a body: selects(song), the rule itself, and name().
 * Each kind of mix is a subclass that overrides them:
 *
 *   GenreMix   - songs of one genre                            "Pop Mix"
 *   ArtistMix  - songs by one artist, also where featured      "Best of Bruno Mars"
 *   DecadeMix  - songs from one decade                         "2010s Mix"
 *
 * pick() is written once, here. It calls selects() without knowing which kind of mix it is,
 * and Java runs the subclass's own version of selects() (this is polymorphism).
 */
abstract class SmartMix {
    /** The genre, artist or decade this mix is about, e.g. "Pop", "The Weeknd" or "2010s". */
    final String value;

    SmartMix(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Choose a genre, artist or decade for the mix");
        }
        this.value = value.trim();
    }

    /** The rule: true if this song belongs in the mix. Every subclass overrides it with its own rule. */
    abstract boolean selects(Song song);

    /** The name the new playlist gets, e.g. "Pop Mix". Every subclass overrides it too. */
    abstract String name();

    /** Every song the rule selects, most played first (songs with the same plays in title order). */
    List<Song> pick(Collection<Song> songs) {
        List<Song> out = new ArrayList<>();
        for (Song s : songs) {
            if (selects(s)) out.add(s);
        }
        out.sort(Comparator.comparingInt((Song s) -> s.playCount).reversed()
                .thenComparing(s -> s.title.toLowerCase()));
        return out;
    }

    /** Makes the right kind of mix from its type: "genre", "artist" or "decade". */
    static SmartMix of(String type, String value) {
        switch (type == null ? "" : type.toLowerCase()) {
            case "genre":  return new GenreMix(value);
            case "artist": return new ArtistMix(value);
            case "decade": return new DecadeMix(value);
            default: throw new IllegalArgumentException("Unknown kind of mix: \"" + type + "\" (use genre, artist or decade)");
        }
    }
}
