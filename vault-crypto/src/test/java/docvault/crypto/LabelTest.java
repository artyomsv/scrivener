package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The labels in the code and in the tables of part 01, section 4 are the same. */
class LabelTest {

    private static final Pattern ROW = Pattern.compile("(?m)^\\| `(docvault/v1/[^`]+)` \\|");

    @Test
    void allLabelsAreDifferentAndStandInTheSpecification() throws IOException {
        String part = Files.readString(Path.of("../docs/spec/01-keys-and-sessions.md"));
        String section =
                part.substring(
                        part.indexOf("\n## 4. Fixed encoding"), part.indexOf("\n## 5. Envelopes"));
        List<String> specified =
                ROW.matcher(section).results().map(row -> row.group(1)).sorted().toList();

        assertEquals(specified, sortedLabels());
        assertEquals(new TreeSet<>(specified).size(), specified.size());
    }

    @Test
    void eachLabelHasATestVector() {
        List<String> tested =
                Vectors.encodings().stream()
                        .map((JsonObject entry) -> entry.get("label").getAsString())
                        .distinct()
                        .sorted()
                        .toList();

        assertEquals(sortedLabels(), tested);
    }

    private static List<String> sortedLabels() {
        return Arrays.stream(Label.values()).map(Label::text).sorted().toList();
    }
}
