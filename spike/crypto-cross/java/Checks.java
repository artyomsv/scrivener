import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Counts and names. The run is red if one name failed. */
final class Checks {
    interface Attempt {
        byte[] run() throws Exception;
    }

    private final List<String> failed = new ArrayList<>();
    private int passed;

    int passed() {
        return passed;
    }

    int failures() {
        return failed.size();
    }

    void that(String name, boolean good) {
        if (good) {
            passed++;
        } else {
            failed.add(name);
        }
    }

    void same(String name, byte[] expected, byte[] actual) {
        that(name, Arrays.equals(expected, actual));
    }

    void opens(String name, byte[] expected, Attempt attempt) {
        try {
            same(name, expected, attempt.run());
        } catch (Exception e) {
            that(name + ": " + e, false);
        }
    }

    void refused(String name, Attempt attempt) {
        try {
            attempt.run();
            that(name, false);
        } catch (Suite1.NotOpened e) {
            that(name, true);
        } catch (Exception e) { // A crash is not a clean refusal.
            that(name + ": " + e.getClass().getSimpleName(), false);
        }
    }

    void end(String title) {
        failed.stream().limit(20).forEach(name -> System.out.println("FAIL   " + name));
        System.out.printf("java %s: %d passed, %d failed%n", title, passed, failed.size());
        if (!failed.isEmpty() || passed == 0) {
            System.exit(1);
        }
    }
}
