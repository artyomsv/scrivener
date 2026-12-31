package docvault.stack;

import docvault.stack.Browser.Page;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Trial, never merge. Measures how long Keycloak refuses the right code after a wrong one. */
class LoginRaceTest {

    private static final String LOGIN = "/api/auth/login";

    @Test
    void measure() throws Exception {
        List<String> lines = new ArrayList<>();
        int round = 0;
        for (String login : Stack.file("logins").lines().toList()) {
            int gap = login.indexOf(' ');
            round++;
            try {
                lines.add(round(round, login.substring(0, gap), login.substring(gap + 1)));
            } catch (Exception | AssertionError problem) {
                lines.add("round " + round + " problem " + problem);
            }
            Stack.write("race", String.join("\n", lines) + "\n");
        }
    }

    /** The right password directly after a wrong one: 8 times for each person, never 2 in a second. */
    @Test
    void warm() throws Exception {
        if (!Files.exists(Stack.path("warm"))) {
            return;
        }
        List<String> lines = new ArrayList<>();
        for (int turn = 1; turn <= 8; turn++) {
            for (String login : Stack.file("warm").lines().toList()) {
                int gap = login.indexOf(' ');
                Map<String, String> right =
                        Map.of(
                                "username", login.substring(0, gap),
                                "password", login.substring(gap + 1));
                try (Browser browser = new Browser()) {
                    browser.openApp(LOGIN);
                    browser.send(
                            Map.of("username", login.substring(0, gap), "password", "TEST-wrong"));
                    lines.add("warm " + until(browser, right, Page.SET_UP_OF_SECOND_FACTOR));
                }
            }
        }
        Stack.write("warm-race", String.join("\n", lines) + "\n");
    }

    private static String round(int round, String name, String password) throws Exception {
        boolean quick = false;
        try (Browser browser = new Browser()) {
            browser.openApp(LOGIN);
            browser.send(Map.of("username", name, "password", "TEST-wrong"));
            long firstFailure = System.nanoTime();
            Map<String, String> right = Map.of("username", name, "password", password);
            String first = until(browser, right, Page.SET_UP_OF_SECOND_FACTOR);
            String key = browser.field("totpSecret");
            browser.send(
                    Map.of("totpSecret", key, "totp", OneTimeCode.of(key, 0), "userLabel", "TEST"));
            browser.openApp("/api/me");
            browser.openApp("/api/auth/logout");
            browser.openApp(LOGIN);
            browser.send(right);
            long start = System.currentTimeMillis();
            Page wrong = browser.send(Map.of("otp", wrongCode(key)));
            long between = (System.nanoTime() - firstFailure) / 1_000_000;
            if (quick) {
                Thread.sleep(200);
                browser.send(Map.of("otp", wrongCode(key)));
                Thread.sleep(300);
            }
            String second =
                    until(browser, Map.of("otp", OneTimeCode.of(key, 1)), Page.START_OF_THE_APP);
            return "round %d %s at %d between-failures %d ms password[%s] wrong=%s code[%s]"
                    .formatted(
                            round, quick ? "TWO-WRONG" : "ONE-WRONG", start, between, first, wrong,
                            second);
        }
    }

    /** Sends the same again and again for 3 seconds, and says how long it was refused. */
    private static String until(Browser browser, Map<String, String> fields, Page wanted)
            throws Exception {
        long start = System.nanoTime();
        long lastRefused = -1;
        for (int tries = 1; ; tries++) {
            long sent = (System.nanoTime() - start) / 1000;
            Page page = browser.send(fields);
            if (page == wanted) {
                return "tries=%d last-refused-sent-us=%d good-sent-us=%d"
                        .formatted(tries, lastRefused, sent);
            }
            lastRefused = sent;
            if (sent > 3_000_000) {
                return "tries=%d still refused after 3 s: %s".formatted(tries, page);
            }
        }
    }

    private static String wrongCode(String key) throws Exception {
        for (String code : new String[] {"000000", "000001", "000002", "000003", "000004"}) {
            boolean isRight = false;
            for (int later = -1; later <= 2; later++) {
                isRight |= code.equals(OneTimeCode.of(key, later));
            }
            if (!isRight) {
                return code;
            }
        }
        throw new AssertionError();
    }
}
