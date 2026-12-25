package docvault.service.account;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Holds back what the service and a test write. So a test can look for secrets before the text is
 * in the report, which everybody can read.
 */
final class HeldOutput {

    private static final Pattern TOKEN = Pattern.compile("eyJ[\\w-]{8,}\\.");

    private final PrintStream output = System.out;
    private final PrintStream errors = System.err;
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

    void start() {
        PrintStream held = new PrintStream(bytes, true, StandardCharsets.UTF_8);
        System.setOut(held);
        System.setErr(held);
    }

    /** What was written since the start. From now on, the output is as before. */
    String end() {
        System.setOut(output);
        System.setErr(errors);
        return bytes.toString(StandardCharsets.UTF_8);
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
