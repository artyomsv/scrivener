package docvault.pack.chzhtax.rules;

import java.util.Optional;

/** A test run, not for merge: one planted fault at a time, only while FaultsTest names it. */
final class Fault {

    static final ThreadLocal<Optional<String>> NOW = ThreadLocal.withInitial(Optional::empty);

    private Fault() {}

    static boolean is(String name) {
        return NOW.get().equals(Optional.of(name));
    }
}
