package docvault.pack.chzhtax.rules;

import java.util.HashSet;
import java.util.Set;

/** A test run, not for merge: one planted fault at a time, only while FaultsTest names it. */
final class Fault {

    /** Only a test writes to it, and the tests of a module run one after the other. */
    static final Set<String> ACTIVE = new HashSet<>();

    private Fault() {}

    static boolean is(String name) {
        return ACTIVE.contains(name);
    }
}
