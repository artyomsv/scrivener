package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.complete;
import static docvault.pack.chzhtax.rules.OverviewPapers.unchecked;
import static docvault.pack.chzhtax.rules.TwoYears.CENT;
import static docvault.pack.chzhtax.rules.TwoYears.HIGH;
import static docvault.pack.chzhtax.rules.TwoYears.changes;
import static docvault.pack.chzhtax.rules.TwoYears.year;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.OverviewRow.Part;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** T-AGT-07: a section that waits for a paper gives no question (docs/spec/07, section 9.3). */
@Covers("FR-66")
class OpenSectionTest {

    /** Each kind of paper of each section. */
    private record Case(OverviewRow row, Part part) {

        /** A sum of another section, so both years can be compared. */
        private DocumentFact other() {
            return row.id().equals("income_work")
                    ? new TestPaper("other", "donation_receipt", TestYear.PRIMARY)
                            .francs("amount", CENT)
                            .build()
                    : new TestPaper("other", "salary_certificate", TestYear.PRIMARY)
                            .francs("net_salary", CENT)
                            .build();
        }

        private DocumentFact paper(String issuer, String amount) {
            return complete(issuer, part, amount);
        }

        /** One that nobody checked, and one on which nobody read an amount. */
        private List<DocumentFact> openPapers() {
            return List.of(
                    unchecked(paper("open", CENT)),
                    new TestPaper("empty", part.type(), TestYear.PRIMARY).build());
        }

        @Override
        public String toString() {
            return row.id() + " " + part.type();
        }
    }

    static List<Case> cases() {
        return OverviewRow.ALL.stream()
                .flatMap(row -> row.parts().stream().map(part -> new Case(row, part)))
                .toList();
    }

    /** Without this, a year without a question would prove nothing. */
    @ParameterizedTest
    @MethodSource("cases")
    void aSureSectionIsCompared(Case one) {
        DocumentFact high = one.paper("high", HIGH);
        DocumentFact low = one.paper("low", CENT);
        DocumentFact other = one.other();
        String change = "change_" + one.row().id();
        String alone = "new_or_gone_" + one.row().id();

        assertTrue(changes(year(2026, high, other), year(2025, low, other)).contains(change));
        assertTrue(changes(year(2026, low, other), year(2025, high, other)).contains(change));
        assertTrue(changes(year(2026, high, other), year(2025, other)).contains(alone));
        assertTrue(changes(year(2026, other), year(2025, high, other)).contains(alone));
    }

    /** The sum is there, and one more paper waits. So it is not the sum of the year. */
    @ParameterizedTest
    @MethodSource("cases")
    void aSumBesideAnOpenPaperIsNotCompared(Case one) {
        DocumentFact high = one.paper("high", HIGH);
        DocumentFact low = one.paper("low", CENT);
        DocumentFact other = one.other();
        for (DocumentFact open : one.openPapers()) {
            assertEquals(List.of(), changes(year(2026, high, open, other), year(2025, low, other)));
            assertEquals(List.of(), changes(year(2026, high, other), year(2025, low, open, other)));
        }
    }

    /** The only paper waits. The section is not "gone", and in the other year it is not "new". */
    @ParameterizedTest
    @MethodSource("cases")
    void aPaperThatIsThereIsNotMissing(Case one) {
        DocumentFact high = one.paper("high", HIGH);
        DocumentFact other = one.other();
        for (DocumentFact open : one.openPapers()) {
            assertEquals(List.of(), changes(year(2026, open, other), year(2025, high, other)));
            assertEquals(List.of(), changes(year(2026, high, other), year(2025, open, other)));
        }
    }

    /** It is in the net salary, so the section does not wait for it, whosever it is. */
    @Test
    void anOpenPaperThatACheckedWordSendsOutDoesNotCount() {
        DocumentFact outside =
                new TestPaper("outside", "family_allowance", TestYear.CHILD)
                        .word("paid_directly", ValueType.YES_NO, "false")
                        .build();
        DocumentFact direct =
                new TestPaper("direct", "family_allowance", TestYear.PRIMARY)
                        .francs("amount", HIGH)
                        .word("paid_directly", ValueType.YES_NO, "true")
                        .build();
        DocumentFact salary =
                new TestPaper("salary", "salary_certificate", TestYear.PRIMARY)
                        .francs("net_salary", CENT)
                        .build();

        assertEquals(
                List.of("new_or_gone_income_allowances"),
                changes(year(2026, outside, salary), year(2025, direct, salary)));
    }

    /** A part of one person beside a total without a name: nobody knows the sum of this year. */
    @Test
    void aTotalWithoutANameGivesNoQuestion() {
        DocumentFact low = premiums("low").francs("premiums_health", CENT).build();
        DocumentFact other =
                new TestPaper("other", "salary_certificate", TestYear.PRIMARY)
                        .francs("net_salary", CENT)
                        .build();
        for (boolean isNamed : List.of(true, false)) {
            TestPaper high = premiums("high").francs("premiums_health", CENT, TestYear.PARTNER);
            if (isNamed) {
                high.francs("premiums_health", HIGH, TestYear.PRIMARY);
            } else {
                high.francs("premiums_health", HIGH);
            }
            DocumentFact bill = high.build();
            List<String> change = isNamed ? List.of("change_insurance") : List.of();
            assertEquals(change, changes(couple(2026, bill, other), couple(2025, low, other)));
            assertEquals(change, changes(couple(2026, low, other), couple(2025, bill, other)));

            List<String> alone = isNamed ? List.of("new_or_gone_insurance") : List.of();
            assertEquals(alone, changes(couple(2026, bill, other), couple(2025, other)));
            assertEquals(alone, changes(couple(2026, other), couple(2025, bill, other)));
        }
    }

    private static TestPaper premiums(String name) {
        return new TestPaper(name, "health_premiums", TestYear.PRIMARY);
    }

    private static YearFacts couple(int year, DocumentFact... papers) {
        return year(year, TestYear.couple(), papers);
    }

    /** Nothing of this year is proven, so each sum of the other one would be "new". */
    @Test
    void aYearWithOnlyOpenPapersIsNotCompared() {
        DocumentFact salary =
                new TestPaper("salary", "salary_certificate", TestYear.PRIMARY)
                        .francs("net_salary", CENT)
                        .build();
        DocumentFact donation =
                new TestPaper("donation", "donation_receipt", TestYear.PRIMARY)
                        .francs("amount", HIGH)
                        .build();

        assertEquals(List.of(), changes(year(2026, donation), year(2025, unchecked(salary))));
        assertEquals(List.of(), changes(year(2026, unchecked(salary)), year(2025, donation)));
    }
}
