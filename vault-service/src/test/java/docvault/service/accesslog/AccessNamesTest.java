package docvault.service.accesslog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The words of the access log are the lists of README, sections 18 and 9.2. T-ARC-14 finds a word
 * that the README does not know. This test also finds a word that the code does not have.
 */
@Covers("NFR-15")
class AccessNamesTest {

    private static final Pattern WORD = Pattern.compile("`([A-Z_]+)`");

    private static String readme;

    @BeforeAll
    static void readTheReadme() throws IOException {
        readme = Files.readString(Path.of("../docs/spec/README.md"));
    }

    @Test
    void theActionsAreTheListOfTheReadme() {
        assertEquals(List.of(), actions(readme));

        assertEquals(List.of("LOGOUT"), actions(changed("`LOGIN`, `LOGOUT`, ", "`LOGIN`, ")));
        assertEquals(
                List.of("TEST_ACTION"), actions(changed("`LOGIN`, ", "`LOGIN`, `TEST_ACTION`, ")));
    }

    @Test
    void theReasonsAreTheListOfTheReadme() {
        assertEquals(List.of(), reasons(readme));

        assertEquals(List.of("TOTAL"), reasons(changed("`IDLE`, `TOTAL`, ", "`IDLE`, ")));
        assertEquals(
                List.of("TEST_REASON"), reasons(changed("`IDLE`, ", "`IDLE`, `TEST_REASON`, ")));
    }

    @Test
    void onlyALockHasAReason() {
        Optional<LockReason> idle = Optional.of(LockReason.IDLE);

        assertEquals(idle, event(AccessAction.VAULT_LOCKED, idle).reason());
        assertThrows(IllegalArgumentException.class, () -> event(AccessAction.LOGIN, idle));
        assertThrows(
                IllegalArgumentException.class,
                () -> event(AccessAction.VAULT_LOCKED, Optional.empty()));
    }

    private static AccessEvent event(AccessAction action, Optional<LockReason> reason) {
        return new AccessEvent(action, reason, Optional.empty(), Optional.empty());
    }

    private static List<String> actions(String text) {
        return differences(AccessAction.values(), words(text, "## 18. ", "`"));
    }

    private static List<String> reasons(String text) {
        return differences(LockReason.values(), words(text, "### 9.2 ", "End reasons "));
    }

    /** The words that only one of the two lists has. */
    private static List<String> differences(Enum<?>[] constants, List<String> words) {
        assertFalse(words.isEmpty(), "the README has no such list");
        List<String> names = Arrays.stream(constants).map(Enum::name).toList();
        List<String> onlyInCode = new ArrayList<>(names);
        onlyInCode.removeAll(words);
        List<String> differences = new ArrayList<>(words);
        differences.removeAll(names);
        differences.addAll(onlyInCode);
        return differences;
    }

    /** The words of the lines with this start, below the heading. The line "Later" is no such. */
    private static List<String> words(String text, String heading, String start) {
        return text.lines()
                .dropWhile(line -> !line.startsWith(heading))
                .skip(1)
                .takeWhile(line -> !line.startsWith("#"))
                .filter(line -> line.startsWith(start))
                .flatMap(line -> WORD.matcher(line).results())
                .map(word -> word.group(1))
                .toList();
    }

    /** The README with a planted fault. */
    private static String changed(String old, String planted) {
        String text = readme.replace(old, planted);
        assertFalse(text.equals(readme), "the README does not have the text " + old);
        return text;
    }
}
