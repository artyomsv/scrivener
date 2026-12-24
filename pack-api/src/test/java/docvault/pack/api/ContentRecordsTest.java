package docvault.pack.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.IOException;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** T-ARC-13 for this module: a record with data of the user shows only IDs and sizes. */
@Covers("NFR-62")
class ContentRecordsTest {

    @Test
    void contentShowsOnlyIdsAndSizes() {
        Samples.CONTENT.forEach((content, shown) -> {
            assertEquals(shown, content.toString());
            assertFalse(shown.contains(Samples.MARK));
        });
    }

    /** The control: a toString() of Java shows the leak marker. */
    @Test
    void definitionsShowTheirTexts() {
        Samples.DEFINITIONS.forEach(
                definition -> assertTrue(definition.toString().contains(Samples.MARK)));
    }

    /** A new record must be put into one of the two lists. */
    @Test
    void eachRecordIsInOneList() throws IOException {
        Set<String> sampled =
                Stream.concat(Samples.CONTENT.keySet().stream(), Samples.DEFINITIONS.stream())
                        .map(sample -> sample.getClass().getSimpleName())
                        .collect(Collectors.toSet());
        Set<String> records =
                PublicTypes.all().stream()
                        .filter(Class::isRecord)
                        .map(Class::getSimpleName)
                        .collect(Collectors.toSet());

        assertEquals(records, sampled);
    }
}
