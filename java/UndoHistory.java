import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Undo: a stack of snapshots.
 *
 * Just before a change to the playlists or likes, MusicEngine pushes a copy of them with a label
 * such as "Remove Attention from Pop Hits". Undo pops the newest copy and puts it back.
 *
 * Data structure: an ArrayDeque used as a stack (push / pop at the front, last in first out),
 * so the most recent change is always the first one undone. Only the last 20 steps are kept:
 * when a 21st arrives, the oldest falls off the bottom (removeLast).
 *
 * A snapshot is plain data (ids, names, lists), not the live objects, so later changes can't alter it.
 * The history lives in memory only; it starts empty each time the app starts.
 */
class UndoHistory {
    static final int LIMIT = 20;

    /** One playlist as it was: its name, song order and when each song was added. */
    record PlaylistCopy(int id, String name, List<Integer> songIds, Map<Integer, Long> addedAt) {}

    /**
     * Everything one step can change. recent and queue are only copied by the steps that clear them
     * (null otherwise), so undoing a playlist edit never rewinds what you have played since.
     */
    record Snapshot(String label, List<PlaylistCopy> playlists, Set<Integer> liked,
                    List<Integer> recent, List<Integer> queue) {}

    private final ArrayDeque<Snapshot> stack = new ArrayDeque<>();

    /** Copies the engine's playlists and likes (and, if asked, recently played / the queue) onto the stack. */
    void push(String label, MusicEngine e, boolean withRecent, boolean withQueue) {
        List<PlaylistCopy> lists = new ArrayList<>();
        for (Playlist p : e.playlists.values()) {
            lists.add(new PlaylistCopy(p.id, p.name, List.copyOf(p.songIds), new HashMap<>(p.addedAt)));
        }
        Set<Integer> liked = new HashSet<>();
        for (Song s : e.songs.values()) {
            if (s.liked) liked.add(s.id);
        }
        stack.push(new Snapshot(label, lists, liked,
                withRecent ? List.copyOf(e.playback.recent) : null,
                withQueue ? List.copyOf(e.playback.queue) : null));
        while (stack.size() > LIMIT) stack.removeLast();      // forget the oldest step
    }

    /** Takes the newest step off the stack. */
    Snapshot pop() {
        if (stack.isEmpty()) throw new IllegalArgumentException("Nothing to undo");
        return stack.pop();
    }

    /** The label of the step Undo would reverse next, or null when there is none. */
    String nextLabel() {
        Snapshot top = stack.peek();
        return top == null ? null : top.label();
    }

    int size() {
        return stack.size();
    }

    void clear() {
        stack.clear();
    }
}
