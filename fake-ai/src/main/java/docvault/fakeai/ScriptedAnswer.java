package docvault.fakeai;

import java.time.Duration;
import java.util.Map;

/** One answer of the script. The script has checked that the fields of its kind are there. */
record ScriptedAnswer(AnswerKind kind, Map<String, String> fields) {

    static final String TEXT = "text";
    static final String TOOL = "tool";
    static final String ARGUMENTS = "arguments";
    static final String INPUT_TOKENS = "inputTokens";
    static final String OUTPUT_TOKENS = "outputTokens";
    static final String RETRY_AFTER = "retryAfterSeconds";
    static final String LOCATION = "location";
    static final String DELAY = "delayMillis";

    String field(String name) {
        String value = fields.get(name);
        if (value == null) {
            throw new IllegalStateException(kind + " has no field " + name);
        }
        return value;
    }

    /** Zero for an answer without token numbers. */
    long inputTokens() {
        return Long.parseLong(fields.getOrDefault(INPUT_TOKENS, "0"));
    }

    /** Zero for an answer without token numbers. */
    long outputTokens() {
        return Long.parseLong(fields.getOrDefault(OUTPUT_TOKENS, "0"));
    }

    Duration delay() {
        return Duration.ofMillis(Long.parseLong(fields.getOrDefault(DELAY, "0")));
    }
}
