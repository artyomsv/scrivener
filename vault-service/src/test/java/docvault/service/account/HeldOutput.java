package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.log.HeldLog;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Holds back what the service and a test write. So a test can look for secrets before the text is
 * in the report, which everybody can read.
 */
final class HeldOutput {

    /** Shaped like a secret and like a token. */
    private static final String PLANTED = "CANARY-planted-secret";

    private static final String PLANTED_TOKEN = "eyJTESTTEST.TEST";

    private static final Pattern TOKEN = Pattern.compile("eyJ[\\w-]{8,}\\.");

    private final PrintStream output = System.out;
    private final PrintStream errors = System.err;
    private HeldLog log;

    void start() {
        log = HeldLog.start();
        PrintStream held = new PrintStream(log, true, StandardCharsets.UTF_8);
        System.setOut(held);
        System.setErr(held);
    }

    /**
     * What was written since the start, with the last line of each request. A test without a
     * request is red. From now on, the output is as before.
     */
    String end() {
        try {
            log.afterTheRequests();
            // Also the start of a line that is not at its end.
            return log.toString(StandardCharsets.UTF_8);
        } finally {
            System.setOut(output);
            System.setErr(errors);
        }
    }

    /**
     * The end of a test with a real login. Red when the output holds a secret. The search must find
     * a planted secret and a planted token first.
     */
    void endWithout(Set<String> secrets) {
        System.out.println(PLANTED + " " + PLANTED_TOKEN);
        String text = end();

        assertEquals(2, secretsIn(text, Set.of(PLANTED)), "the search finds secrets");
        assertTrue(text.contains("\"route\""), "the log of the service is a part of the output");
        assertEquals(1, secretsIn(text, secrets), "only the planted token is there");
        System.out.print(text.replace(PLANTED_TOKEN, ""));
    }

    /** How many secrets and tokens the text holds. */
    static long secretsIn(String text, Set<String> secrets) {
        return secrets.stream().filter(secret -> holds(text, secret)).count()
                + TOKEN.matcher(text).results().count();
    }

    /** A one-time code can also be a part of a longer number. */
    private static boolean holds(String text, String secret) {
        return Pattern.compile("(?<!\\d)" + Pattern.quote(secret) + "(?!\\d)").matcher(text).find();
    }
}
