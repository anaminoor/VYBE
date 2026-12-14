import java.util.ArrayList;
import java.util.List;

/**
 * A Smart Mix of one artist: ArtistMix("Bruno Mars") is called "Best of Bruno Mars".
 *
 * A song can have several artists, written with commas ("Lady Gaga, Bruno Mars"), so the rule
 * checks each name on its own. That way a Bruno Mars mix also gets the songs he is featured on.
 */
class ArtistMix extends SmartMix {

    ArtistMix(String artist) {
        super(artist);
    }

    /** The rule: one of the song's artists is this mix's artist (capital letters don't matter). */
    @Override
    boolean selects(Song song) {
        for (String name : namesOf(song)) {
            if (name.equalsIgnoreCase(value)) return true;
        }
        return false;
    }

    @Override
    String name() {
        return "Best of " + value;
    }

    /** "Lady Gaga, Bruno Mars" -> ["Lady Gaga", "Bruno Mars"]. Also used to list the artists you can pick. */
    static List<String> namesOf(Song song) {
        List<String> names = new ArrayList<>();
        for (String part : song.artist.split(",")) {
            if (!part.isBlank()) names.add(part.trim());
        }
        return names;
    }
}
