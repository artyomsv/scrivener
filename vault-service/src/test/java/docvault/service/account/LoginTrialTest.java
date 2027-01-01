package docvault.service.account;

import static org.junit.jupiter.api.Assertions.fail;

import docvault.service.db.PoolSettings;
import docvault.service.log.SeenLines;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestTokenKey;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Trial, never merge. The test is red by plan, so its numbers are in the log. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
class LoginTrialTest {

    private static final long STEP = 100_000;
    private static final Pattern STATE = Pattern.compile("[?&]state=([^&]+)");
    private static final Pattern NONCE = Pattern.compile("[?&]nonce=([^&]+)");

    /** Follows the moment in which the stand-in closes the waiting connection. */
    @Test
    void measuredAtTheEdge() throws Exception {
        Map<String, Integer> ends = new TreeMap<>();
        long wait = 995_000_000;
        long shortest = Long.MAX_VALUE;
        long longest = 0;
        long last = System.nanoTime();
        String port = "";
        long[] waits = java.util.stream.Stream.of(System.getProperty("trial.waits").split("_", -1)).mapToLong(Long::parseLong).toArray();
        for (int i = 0; i < waits.length; i++) {
            wait = waits[i] * 1_000_000;
            TestBrowser browser = TestBrowser.open();
            HttpResponse<String> login = browser.get("/api/auth/login");
            String target = login.headers().firstValue("Location").orElseThrow();
            String cookie = 
                    login.headers().allValues("Set-Cookie").stream()
                            .filter(line -> line.startsWith("q_auth"))
                            .findFirst()
                            .orElseThrow()
                            .split(";", 2)[0];
            String person =
                    TestBrowser.person("TEST-a", "TEST-sid") + ", \"test\": \"TEST-try\"";
            String code =
                    TestTokenKey.code(
                            person + ", \"nonce\": \"" + word(target, NONCE) + "\"", person);
            System.setProperty("trial.port", "none");
            SeenLines log = SeenLines.start();
            Thread.sleep(Math.max(0, (wait - (System.nanoTime() - last)) / 1_000_000 - 3));
            while (System.nanoTime() - last < wait) {
                Thread.onSpinWait();
            }
            HttpResponse<String> back;
            try {
                back =
                        browser.get(
                                "/api/auth/callback?code=" + code + "&state=" + word(target, STATE),
                                "Cookie",
                                cookie);
            } finally {
                log.end();
            }
            last = System.nanoTime();
            String now = System.getProperty("trial.port");
            boolean isGood = back.headers().firstValue("Location").orElse("").endsWith("callback");
            String way = now.equals("none") ? "no request seen" : now.equals(port) ? "kept" : "new";
            ends.merge(
                    String.format("%6d ms: ", waits[i]) + (isGood ? "good" : "refused " + log.codesOf("login_refused")) + ", " + way,
                    1,
                    Integer::sum);
            if (i > 100) {
                shortest = Math.min(shortest, wait);
                longest = Math.max(longest, wait);
            }
            wait += isGood && way.equals("kept") ? STEP : -STEP;
            port = now;
        }
        fail("MEASURED " + waits.length + " logins, waits of " + shortest / 1_000 + " to " + longest / 1_000
                + " us, ends " + ends);
    }

    private static String word(String target, Pattern word) {
        Matcher found = word.matcher(target);
        if (!found.find()) {
            throw new AssertionError("no word");
        }
        return found.group(1);
    }
}
