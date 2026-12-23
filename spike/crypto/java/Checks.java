import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Named comparisons. A suite runs once as it is, and then once more for each comparison with one
 * planted fault in it. Exactly this comparison must then fail. So no comparison can pass by mistake.
 */
final class Checks {
    interface Suite {
        void run(Checks checks) throws GeneralSecurityException;
    }

    interface Attempt {
        void run() throws GeneralSecurityException;
    }

    private final String planted;
    private final Set<String> names = new LinkedHashSet<>();
    private final List<String> failed = new ArrayList<>();

    private Checks(String planted) {
        this.planted = planted;
    }

    /** Planted fault: one changed bit in the expected value. */
    void same(String name, byte[] expected, byte[] actual) {
        byte[] wanted = expected.clone();
        if (name.equals(planted)) {
            wanted[wanted.length - 1] ^= 1;
        }
        record(name, Arrays.equals(wanted, actual));
    }

    /** Planted fault: the right input instead of the wrong one, so nothing is refused. */
    void refused(String name, Attempt right, Attempt wrong) {
        Attempt attempt = name.equals(planted) ? right : wrong;
        boolean refused = false;
        try {
            attempt.run();
        } catch (GeneralSecurityException expected) {
            refused = true;
        }
        record(name, refused);
    }

    private void record(String name, boolean passed) {
        if (!names.add(name)) {
            throw new IllegalStateException("Two comparisons with the name " + name);
        }
        if (!passed) {
            failed.add(name);
        }
    }

    /** Gives the names of the comparisons. Stops the program if one fails, or if a planted fault is not found. */
    static Set<String> run(String title, Suite suite) throws GeneralSecurityException {
        Checks real = new Checks(null);
        suite.run(real);
        if (!real.failed.isEmpty()) {
            throw new GeneralSecurityException("DIFFERENT " + title + ": " + real.failed);
        }
        for (String name : real.names) {
            Checks withFault = new Checks(name);
            suite.run(withFault);
            if (!withFault.failed.equals(List.of(name))) {
                throw new GeneralSecurityException("PLANTED FAULT NOT FOUND " + title + ": " + name);
            }
        }
        return real.names;
    }
}
