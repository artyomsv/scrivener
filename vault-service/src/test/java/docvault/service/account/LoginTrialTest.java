package docvault.service.account;

import static org.junit.jupiter.api.Assertions.fail;

import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/** Trial, never merge. Each test is red by plan, so its numbers are in the log. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
class LoginTrialTest {

    private static final int TRIES = 400;
    private static final int FROM = 975;
    private static final int WIDTH = 30;

    @Test
    void measuredAtRest() throws Exception {
        fail("MEASURED at rest: " + measure());
    }

    @Test
    void measuredWithLoad() throws Exception {
        AtomicBoolean runs = new AtomicBoolean(true);
        List<Thread> load = new ArrayList<>();
        for (int i = 0; i < Runtime.getRuntime().availableProcessors() * 2; i++) {
            load.add(
                    Thread.ofPlatform().daemon().start(() -> {
                        while (runs.get()) {
                            Thread.onSpinWait();
                        }
                    }));
        }
        try {
            fail("MEASURED with load: " + measure());
        } finally {
            runs.set(false);
        }
    }

    /** The stand-in reads the request for the tokens and ends the connection. */
    @Test
    void measuredCutAnswer() throws Exception {
        fail("MEASURED cut answer: " + tryOnce(", \"test\": \"TEST-cut\""));
    }

    @Test
    void measuredSlowAnswer() throws Exception {
        long start = System.nanoTime();
        String end = tryOnce(", \"test\": \"TEST-slow\"");
        fail("MEASURED slow answer: " + end + " after ms " + (System.nanoTime() - start) / 1_000_000);
    }

    private static String measure() throws Exception {
        Random random = new Random(1);
        Map<String, Integer> ends = new TreeMap<>();
        Map<Integer, Integer> when = new TreeMap<>();
        tryOnce("");
        long last = System.nanoTime();
        for (int i = 0; i < TRIES; i++) {
            long wait = (FROM * 1_000L + random.nextInt(WIDTH * 1_000)) * 1_000L;
            while (System.nanoTime() - last < wait) {
                long left = wait - (System.nanoTime() - last);
                if (left > 3_000_000) {
                    Thread.sleep(left / 1_000_000 - 2);
                }
            }
            String end = tryOnce("");
            last = System.nanoTime();
            ends.merge(end, 1, Integer::sum);
            if (!end.equals("good")) {
                when.merge((int) (wait / 1_000_000), 1, Integer::sum);
            }
        }
        return TRIES + " logins, waits of " + FROM + " to " + (FROM + WIDTH) + " ms, ends " + ends
                + ", refused after ms " + when;
    }

    private static String tryOnce(String more) throws Exception {
        try {
            TestBrowser.open().logIn(TestBrowser.person("TEST-a", "TEST-sid") + more, "");
            return "good";
        } catch (AssertionError e) {
            return e.getMessage().replaceAll("\\s+", " ");
        }
    }
}
