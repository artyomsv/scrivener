package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.overview;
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
class OverviewNumberTest {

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

    /** The overview of the insurer holds the bill already, by one of the two answers. */
    @Test
    void oneBillWithTwoAnswersAboutTheOverviewIsOpen() {
        DocumentFact insurer =
                new TestPaper("insurer", "health_costs_overview", TestYear.PRIMARY)
                        .francs("own_share_total", "0.05")
                        .build();
        DocumentFact own = bill("1", "false", "TEST-1");
        DocumentFact listed = bill("2", "true", "TEST-1");
        for (DocumentFact same : List.of(listed, unchecked(listed, "invoice_number"))) {
            Overview found = overview(insurer, own, same);
            assertEquals(Map.of("deduction_health", new BigDecimal("0.05")), totals(found));
            assertEquals(1, found.uncheckedValues());
        }
        assertCounted("deduction_health", "0.10", insurer, own, bill("2", "true", "TEST-2"));
    }

    /** An ID is of one statement, whatever client was read of it. */
    @Test
    void oneStatementWithTwoClientsIsOpen() {
        DocumentFact first = statement("1", "TEST-1", "TEST-a");
        assertEquals(Map.of(), totals(overview(first, statement("2", "TEST-1", "TEST-b"))));
        // A corrected statement has another ID, and it is the same money.
        assertEquals(Map.of(), totals(overview(first, statement("2", "TEST-2", "TEST-a"))));
        Overview two = overview(first, statement("2", "TEST-2", "TEST-b"));
        assertEquals(new BigDecimal("0.10"), totals(two).get("assets"));
    }

    private static DocumentFact bill(String name, String listed, String number) {
        return new TestPaper(name, "medical_bill", TestYear.PRIMARY)
                .issuer("TEST practice")
                .francs("amount_total", "0.05")
                .francs("amount_reimbursed", "0.00")
                .word("in_insurer_overview", ValueType.YES_NO, listed)
                .word("invoice_number", NUMBER, number)
                .build();
    }

    private static DocumentFact statement(String name, String id, String client) {
        return new TestPaper(name, "bank_tax_statement", TestYear.PRIMARY)
                .issuer("TEST bank")
                .francs("tax_value_total", "0.05")
                .francs("income_a", "0.00")
                .francs("income_b", "0.00")
                .word("statement_id", NUMBER, id)
                .word("client_last4", NUMBER, client)
                .build();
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
