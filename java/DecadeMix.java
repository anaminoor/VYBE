/**
 * A Smart Mix of one decade: DecadeMix("2010s") picks every song from 2010 to 2019 and is called "2010s Mix".
 * Songs whose year is not known are saved with year 0, so they are never picked.
 */
class DecadeMix extends SmartMix {
    final int firstYear;     // 2010 for "2010s"

    DecadeMix(String decade) {
        super(decade);
        if (!value.matches("[1-9][0-9][0-9]0s")) {      // four digits ending in 0, then "s"
            throw new IllegalArgumentException("Write a decade like 2010s, not \"" + value + "\"");
        }
        firstYear = Integer.parseInt(value.substring(0, 4));
    }

    /** The rule: the song's year is known and falls inside this decade. */
    @Override
    boolean selects(Song song) {
        return song.year > 0 && song.year >= firstYear && song.year <= firstYear + 9;
    }

    @Override
    String name() {
        return value + " Mix";
    }

    /** 2016 -> "2010s". Used to list the decades you can pick. */
    static String decadeOf(int year) {
        return (year / 10 * 10) + "s";
    }
}
