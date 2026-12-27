package docvault.service.document;

import java.util.HashMap;
import java.util.Map;

/**
 * L14: how many files each user sends at this moment. It is only in the memory, because there is
 * one instance (TD3). A user without a stream has no entry.
 */
final class UserStreams {

    private final int most;
    private final Map<String, Integer> running = new HashMap<>();

    UserStreams(int most) {
        this.most = most;
    }

    /** False when this user has no free place. After true, the caller must call {@link #end}. */
    synchronized boolean start(String sub) {
        int now = running.getOrDefault(sub, 0);
        if (now >= most) {
            return false;
        }
        running.put(sub, now + 1);
        return true;
    }

    synchronized void end(String sub) {
        running.computeIfPresent(sub, (user, now) -> now == 1 ? null : now - 1);
    }

    synchronized int users() {
        return running.size();
    }
}
