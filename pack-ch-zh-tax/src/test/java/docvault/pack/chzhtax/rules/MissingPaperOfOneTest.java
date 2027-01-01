package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.ChecklistPapers.keyField;
import static docvault.pack.chzhtax.rules.TwoYears.year;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.ChecklistItem;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Finding;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.ZurichTaxPack;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * T-AGT-07: a household with two issuers or two persons. The item of the checklist says which one a
 * question is about, and the page shows it (docs/spec/07, section 9.3).
 */
@Covers("FR-66")
class MissingPaperOfOneTest {

    private static final ZurichTaxPack PACK = new ZurichTaxPack();

    static List<ChecklistRow> rowsPerIssuer() {
        return ChecklistRow.ALL.stream().filter(ChecklistRow::hasIssuers).toList();
    }

    @ParameterizedTest
    @MethodSource("rowsPerIssuer")
    void onlyTheIssuerWithoutAPaperIsAskedFor(ChecklistRow row) {
        DocumentFact first = paper(row, "first", "TEST one");
        DocumentFact second = paper(row, "second", "TEST two");
        YearFacts now = year(2026, paper(row, "now", "TEST one"));
        YearFacts before = year(2025, first, second);

        List<Finding> found = questions(row, now, before);

        assertEquals(1, found.size());
        assertEquals(List.of(second.documentId()), found.getFirst().documentIds());
        ChecklistItem item = itemOf(found.getFirst(), now, before);
        assertEquals(Optional.of("TEST two"), item.issuer());
        assertEquals(
                row.hasPersons() ? Optional.of(TestYear.PRIMARY) : Optional.empty(),
                item.personId());
    }

    /** Both questions have the same text, so only the name keeps them apart. */
    @ParameterizedTest
    @MethodSource("rowsPerIssuer")
    void twoMissingPapersNameTwoIssuers(ChecklistRow row) {
        YearFacts now = year(2026);
        YearFacts before =
                year(2025, paper(row, "first", "TEST one"), paper(row, "second", "TEST two"));

        assertEquals(
                List.of("TEST one", "TEST two"),
                questions(row, now, before).stream()
                        .flatMap(finding -> itemOf(finding, now, before).issuer().stream())
                        .sorted()
                        .toList());
    }

    /** There is no name to show, so the page shows the paper of the year before. */
    @Test
    void aPaperWithoutAnIssuerIsNamedByItself() {
        for (ChecklistRow row : rowsPerIssuer()) {
            DocumentFact old = paper(row, "old", "");
            YearFacts now = year(2026);
            YearFacts before = year(2025, old);
            List<Finding> found = questions(row, now, before);

            assertEquals(row.showsOnlyMissing() ? 0 : 1, found.size(), row.id());
            found.forEach(finding -> {
                assertEquals(List.of(old.documentId()), finding.documentIds(), row.id());
                assertEquals(Optional.empty(), itemOf(finding, now, before).issuer(), row.id());
            });
        }
    }

    @Test
    void eachPersonHasAnOwnQuestion() {
        YearFacts now = TestYear.couple().person(TestYear.CHILD, "CHILD").facts();

        assertEquals(sorted(TestYear.PRIMARY, TestYear.PARTNER), personsOf("salary", now));
        assertEquals(
                sorted(TestYear.PRIMARY, TestYear.PARTNER, TestYear.CHILD),
                personsOf("premiums", now));
    }

    private static List<UUID> sorted(UUID... persons) {
        return Stream.of(persons).sorted().toList();
    }

    private static List<UUID> personsOf(String row, YearFacts now) {
        YearFacts before = new YearFacts(2025, now.persons(), List.of());
        return ChecklistRow.ALL.stream()
                .filter(one -> one.id().equals(row))
                .flatMap(one -> questions(one, now, before).stream())
                .flatMap(finding -> itemOf(finding, now, before).personId().stream())
                .sorted()
                .toList();
    }

    private static List<Finding> questions(ChecklistRow row, YearFacts now, YearFacts before) {
        return PACK.findings(now, Optional.of(before)).stream()
                .filter(finding ->
                        finding.textKey().equals(FindingRules.PREFIX + "missing_" + row.id()))
                .toList();
    }

    /** As the page finds it: both IDs have the same end. */
    private static ChecklistItem itemOf(Finding finding, YearFacts now, YearFacts before) {
        String id = finding.id().replace(FindingRules.PREFIX + "missing_", ChecklistRules.PREFIX);
        List<ChecklistItem> items =
                Stream.of(PACK.checklist(now, Optional.of(before)))
                        .flatMap(List::stream)
                        .filter(item -> item.id().equals(id))
                        .toList();
        assertEquals(1, items.size(), id);
        return items.getFirst();
    }

    private static DocumentFact paper(ChecklistRow row, String name, String issuer) {
        String type = row.types().getFirst();
        return new TestPaper(name, type, TestYear.PRIMARY)
                .francs(keyField(type), "0.01")
                .issuer(issuer)
                .build();
    }
}
