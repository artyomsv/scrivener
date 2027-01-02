package docvault.service.export;

import jakarta.inject.Singleton;
import java.util.HashSet;
import java.util.Set;

/**
 * Who loads a part of an export at this moment: max one part for each user (docs/spec/05, section
 * 18.1). It is only in the memory, because there is one instance (TD3).
 */
@Singleton
class PartStreams {

    private final Set<String> running = new HashSet<>();

    /** False when this user loads one already. After true, the caller must call {@link #end}. */
    synchronized boolean start(String sub) {
        return running.add(sub);
    }

    synchronized void end(String sub) {
        running.remove(sub);
    }

    synchronized boolean isRunning(String sub) {
        return running.contains(sub);
    }
}
