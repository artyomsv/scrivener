package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.overview;
import static docvault.pack.chzhtax.rules.OverviewPapers.totals;
import static docvault.pack.chzhtax.rules.TestYear.PARTNER;
import static docvault.pack.chzhtax.rules.TestYear.PRIMARY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Overview;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-PAC-02: the usual papers of a year are in the sums (docs/spec/07, section 9.1). */
@Covers("FR-87")
class OverviewHouseholdTest {

    /** The rule is strict, and still no paper of these two persons is left out. */
    @Test
    void thePapersOfAUsualHouseholdCount() {
        Overview found = household(bill().francs("amount_reimbursed", "0.00").build());

        assertEquals(
                Map.of(
                        "income_work", new BigDecimal("0.03"),
                        "income_assets", new BigDecimal("0.05"),
                        "assets", new BigDecimal("0.07"),
                        "withholding_claim", new BigDecimal("0.01"),
                        "insurance", new BigDecimal("0.04"),
                        "deduction_health", new BigDecimal("0.01")),
                totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    /** It waits for the answer that nothing came back. */
    @Test
    void aBillThatThePersonPaidAloneIsOpen() {
        Overview found = household(bill().build());

        assertNull(totals(found).get("deduction_health"));
        assertEquals(1, found.uncheckedValues());
    }

    private static Overview household(DocumentFact bill) {
        DocumentFact premiums =
                new TestPaper("5", "health_premiums", PRIMARY)
                        .francs("premiums_health", "0.04")
                        .build();
        return overview(
                salary("1", PRIMARY, "0.01"),
                salary("2", PARTNER, "0.02"),
                taxStatement(),
                account(),
                premiums,
                bill);
    }

    private static DocumentFact salary(String name, UUID person, String net) {
        return new TestPaper(name, "salary_certificate", person).francs("net_salary", net).build();
    }

    private static DocumentFact taxStatement() {
        return new TestPaper("3", "bank_tax_statement", PRIMARY)
                .issuer("TEST aaa")
                .word("client_last4", ValueType.IDENTIFIER, "TEST-1")
                .francs("income_a", "0.03")
                .francs("income_b", "0.01")
                .francs("tax_value_total", "0.05")
                .francs("withholding_claim", "0.01")
                .build();
    }

    private static DocumentFact account() {
        return new TestPaper("4", "bank_interest_statement", PARTNER)
                .issuer("TEST bbb")
                .word("account_last4", ValueType.IDENTIFIER, "TEST-2")
                .francs("interest_gross", "0.01")
                .francs("tax_value", "0.02")
                .francs("withholding_tax", "0.00")
                .build();
    }

    private static TestPaper bill() {
        return new TestPaper("6", "medical_bill", PARTNER)
                .francs("amount_total", "0.01")
                .word("in_insurer_overview", ValueType.YES_NO, "false");
    }
}
