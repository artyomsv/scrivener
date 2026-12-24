package docvault.fakeai;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The answers of the server, one per request and in this order. An empty line ends an answer, and a
 * line with "#" at its start is a comment:
 *
 * <pre>
 * kind: TEXT
 * text: TEST-answer with CHF 0.01
 * inputTokens: 7
 * outputTokens: 3
 * </pre>
 *
 * <p>Each kind has exactly its own fields. A missing, unknown or double field is an error.
 */
public final class Script {

    private static final String KIND = "kind";

    private final List<ScriptedAnswer> answers;

    private Script(List<ScriptedAnswer> answers) {
        this.answers = List.copyOf(answers);
    }

    public static Script load(Path file) throws IOException {
        return parse(Files.readString(file));
    }

    public static Script parse(String text) {
        List<ScriptedAnswer> answers = new ArrayList<>();
        Map<String, String> fields = new HashMap<>();
        for (String line : (text + "\n\n").lines().toList()) {
            if (line.startsWith("#")) {
                continue;
            }
            if (!line.isBlank()) {
                addField(fields, line);
            } else if (!fields.isEmpty()) {
                answers.add(answer(fields));
                fields.clear();
            }
        }
        if (answers.isEmpty()) {
            throw new IllegalArgumentException("The script has no answer");
        }
        return new Script(answers);
    }

    List<ScriptedAnswer> answers() {
        return answers;
    }

    private static void addField(Map<String, String> fields, String line) {
        int colon = line.indexOf(':');
        if (colon < 1) {
            throw new IllegalArgumentException("Not a field: " + line);
        }
        String name = line.substring(0, colon);
        if (fields.put(name, line.substring(colon + 1).strip()) != null) {
            throw new IllegalArgumentException("Double field: " + name);
        }
    }

    private static ScriptedAnswer answer(Map<String, String> fields) {
        AnswerKind kind = kind(fields.get(KIND));
        Map<String, String> own = new HashMap<>(fields);
        own.remove(KIND);
        if (!own.keySet().equals(fieldsOf(kind))) {
            throw new IllegalArgumentException(
                    kind + " needs " + fieldsOf(kind) + " and has " + own.keySet());
        }
        own.forEach(Script::check);
        return new ScriptedAnswer(kind, Map.copyOf(own));
    }

    private static AnswerKind kind(String name) {
        return Arrays.stream(AnswerKind.values())
                .filter(kind -> kind.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown kind: " + name));
    }

    private static Set<String> fieldsOf(AnswerKind kind) {
        return switch (kind) {
            case TEXT, CUT, REPEATS_KEY ->
                    Set.of(
                            ScriptedAnswer.TEXT,
                            ScriptedAnswer.INPUT_TOKENS,
                            ScriptedAnswer.OUTPUT_TOKENS);
            case LATE ->
                    Set.of(
                            ScriptedAnswer.TEXT,
                            ScriptedAnswer.INPUT_TOKENS,
                            ScriptedAnswer.OUTPUT_TOKENS,
                            ScriptedAnswer.DELAY);
            case TOOL_CALL ->
                    Set.of(
                            ScriptedAnswer.TOOL,
                            ScriptedAnswer.ARGUMENTS,
                            ScriptedAnswer.INPUT_TOKENS,
                            ScriptedAnswer.OUTPUT_TOKENS);
            case NO_USAGE, BROKEN_BODY, UNAUTHORIZED, SERVER_ERROR -> Set.of(ScriptedAnswer.TEXT);
            case RATE_LIMITED -> Set.of(ScriptedAnswer.TEXT, ScriptedAnswer.RETRY_AFTER);
            case REDIRECT -> Set.of(ScriptedAnswer.LOCATION);
        };
    }

    private static void check(String name, String value) {
        switch (name) {
            case ScriptedAnswer.TEXT, ScriptedAnswer.ARGUMENTS -> MadeUpText.check(value);
            case ScriptedAnswer.TOOL -> require(name, value, "[A-Za-z0-9_-]{1,64}");
            case ScriptedAnswer.LOCATION -> require(name, value, "/TEST-[A-Za-z0-9/-]*");
            default -> require(name, value, "\\d{1,9}");
        }
    }

    private static void require(String name, String value, String form) {
        if (!value.matches(form)) {
            throw new IllegalArgumentException(name + " is not " + form + ": " + value);
        }
    }
}
