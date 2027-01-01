package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.totals;
import static docvault.pack.chzhtax.rules.OverviewPapers.unchecked;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Overview;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * T-PAC-02: an equal number keeps two papers open, whatever else is different on them
 * (docs/spec/07, section 9.1).
 */
@Covers("FR-87")
class OldOverviewNumberTest {

    private static final ValueType NUMBER = ValueType.IDENTIFIER;

    /** Else the ordinary payment is in the sum twice: each certificate shows it beside one gap. */
    @Test
    void twoGapsOfOneContractAreOpen() {
        DocumentFact first = provision("1", "0.01", "2024", "TEST-1");
        DocumentFact second = provision("2", "0.02", "2025", "TEST-1");
        assertOpen(first, second);
        // A number that nobody checked is a hint too.
        assertOpen(first, unchecked(second, "contract_last4"));
        // A corrected certificate: only the year of the gap is another one.
        assertOpen(first, provision("2", "0.01", "2025", "TEST-1"));

        assertCounted(
                "deduction_provision", "0.13", first, provision("2", "0.02", "2024", "TEST-2"));
    }

    @Test
    void oneBillWithTwoKindsIsOpen() {
        DocumentFact first = premium("1", "LIFE").word("invoice_number", NUMBER, "TEST-1").build();
        TestPaper same = premium("2", "ACCIDENT").word("invoice_number", NUMBER, "TEST-1");
        assertOpen(first, same.build());
        assertOpen(first, unchecked(same.build(), "invoice_number"));

        TestPaper other = premium("2", "LIFE").word("invoice_number", NUMBER, "TEST-2");
        assertCounted("insurance", "0.10", first, other.build());
    }

    /** They say something about the paper, and not which one it is. */
    @Test
    void aKindOrTheYearOfAGapIsNoNumber() {
        assertOpen(premium("1", "LIFE").build(), premium("2", "ACCIDENT").build());
        assertOpen(allowance("1", "ILLNESS"), allowance("2", "ACCIDENT"));
        assertOpen(provision("1", "0.01", "2024"), provision("2", "0.02", "2025"));
    }

    /** One start can be one insurance, also if the end was corrected. */
    @Test
    void twoInsurancesWithOneEqualYearAreOpen() {
        DocumentFact first = policy("1", "1960", "1970");
        assertOpen(first, policy("2", "1960", "1971"));
        assertOpen(first, policy("2", "1961", "1970"));

        assertCounted("assets", "0.10", first, policy("2", "1961", "1971"));
    }

    private static Overview overview(DocumentFact... papers) {
        TestYear year = TestYear.couple();
        List.of(papers).forEach(year::document);
        return OldOverviewRules.of(year.facts());
    }

    private static void assertOpen(DocumentFact... papers) {
        Overview found = overview(papers);
        assertEquals(Map.of(), totals(found));
        // Each paper is of one section, so it counts as one.
        assertEquals(papers.length, found.uncheckedValues());
    }

    private static void assertCounted(String section, String sum, DocumentFact... papers) {
        Overview found = overview(papers);
        assertEquals(Map.of(section, new BigDecimal(sum)), totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    private static DocumentFact provision(
            String name, String purchase, String year, String... contracts) {
        TestPaper paper =
                new TestPaper(name, "pillar3a_certificate", TestYear.PRIMARY)
                        .issuer("TEST foundation")
                        .francs("paid_ordinary", "0.05")
                        .francs("paid_purchase", purchase)
                        .word("purchase_for_year", ValueType.YEAR, year);
        List.of(contracts).forEach(contract -> paper.word("contract_last4", NUMBER, contract));
        return paper.build();
    }

    private static TestPaper premium(String name, String kind) {
        return new TestPaper(name, "insurance_premium", TestYear.PRIMARY)
                .issuer("TEST insurer")
                .francs("amount", "0.05")
                .word("premium_kind", ValueType.TEXT, kind);
    }

    private static DocumentFact allowance(String name, String kind) {
        return new TestPaper(name, "daily_allowance", TestYear.PRIMARY)
                .issuer("TEST insurer")
                .francs("amount", "0.05")
                .word("paid_directly", ValueType.YES_NO, "true")
                .word("kind", ValueType.TEXT, kind)
                .build();
    }

    private static DocumentFact policy(String name, String start, String end) {
        return new TestPaper(name, "life_insurance_value", TestYear.PRIMARY)
                .issuer("TEST insurer")
                .francs("tax_value", "0.05")
                .word("start_year", ValueType.YEAR, start)
                .word("end_year", ValueType.YEAR, end)
                .build();
    }
}
