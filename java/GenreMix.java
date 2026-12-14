/**
 * A Smart Mix of one genre: GenreMix("Pop") picks every Pop song and is called "Pop Mix".
 */
class GenreMix extends SmartMix {

    GenreMix(String genre) {
        super(genre);
    }

    /** The rule: the song's genre is this mix's genre (capital letters don't matter). */
    @Override
    boolean selects(Song song) {
        return song.genre.equalsIgnoreCase(value);
    }

    @Override
    String name() {
        return value + " Mix";
    }
}
