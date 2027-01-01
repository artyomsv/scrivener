package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.document.StoredOriginals.StoredOriginal;
import docvault.service.document.UploadId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-DOC-19: the parts of an export (docs/spec/05, section 18.1). */
@Covers("FR-09")
class ExportPlanTest {

    private static final int MOST = 10;

    /** Each part is "the sizes of its originals", and a bar stands between two parts. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '>',
            value = {
                "4 > 4",
                "4 6 > 4 6",
                "4 6 1 > 4 6 | 1",
                "4 7 > 4 | 7",
                "10 10 > 10 | 10",
                "9 2 1 8 > 9 | 2 1 | 8",
                // One that is larger than a part is never cut, and it is alone.
                "11 > 11",
                "3 11 3 > 3 | 11 | 3",
                "11 25 > 11 | 25",
                // An empty file has its place too.
                "10 0 1 > 10 0 | 1"
            })
    void eachPartHasOnlyWholeOriginals(String sizes, String expected) {
        ExportPlan plan = ExportPlan.of(originals(sizes), MOST);

        assertEquals(
                expected,
                plan.parts().stream()
                        .map(part ->
                                part.originals().stream()
                                        .map(original -> Long.toString(original.bytes()))
                                        .collect(Collectors.joining(" ")))
                        .collect(Collectors.joining(" | ")));
    }

    @Test
    void theNumbersGoOnOverAllPartsAndEachUploadIsThereOnce() {
        List<StoredOriginal> stored = originals("4 7 2 9");

        ExportPlan plan = ExportPlan.of(stored, MOST);

        assertEquals(List.of(1, 2, 3), plan.parts().stream().map(ExportPlan.Part::number).toList());
        assertEquals(
                List.of(4L, 9L, 9L), plan.parts().stream().map(ExportPlan.Part::bytes).toList());
        List<ExportPlan.Original> all =
                plan.parts().stream().flatMap(part -> part.originals().stream()).toList();
        assertEquals(List.of(1, 2, 3, 4), all.stream().map(ExportPlan.Original::number).toList());
        assertEquals(
                stored,
                all.stream()
                        .map(one -> new StoredOriginal(one.upload(), one.version(), one.bytes()))
                        .toList());
    }

    /** Part 1 also holds the tables, for example the access log. */
    @Test
    void withoutAnOriginalThereIsStillPartOne() {
        ExportPlan plan = ExportPlan.of(List.of(), MOST);

        assertEquals(List.of(new ExportPlan.Part(1, List.of())), plan.parts());
        assertEquals(0, plan.parts().getFirst().bytes());
    }

    @Test
    void noTextOfAPlanShowsAnIdOrANumber() {
        List<StoredOriginal> stored = originals("7");
        ExportPlan plan = ExportPlan.of(stored, MOST);
        ExportPlan.Part part = plan.parts().getFirst();

        for (Object one : List.of(plan, part, part.originals().getFirst(), stored.getFirst())) {
            String text = one.toString();
            assertFalse(text.contains(plan.id().value().toString()), text);
            assertFalse(text.contains(stored.getFirst().upload().value().toString()), text);
            assertFalse(text.contains("7"), text);
        }
    }

    private static List<StoredOriginal> originals(String sizes) {
        List<StoredOriginal> originals = new ArrayList<>();
        for (String size : sizes.split(" ", -1)) {
            UploadId upload = new UploadId(UUID.randomUUID());
            originals.add(new StoredOriginal(upload, originals.size() + 1, Long.parseLong(size)));
        }
        return originals;
    }
}
