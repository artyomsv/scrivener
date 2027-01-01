package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.overview;
import static docvault.pack.chzhtax.rules.OverviewPapers.totals;
import static docvault.pack.chzhtax.rules.TestYear.PARTNER;
import static docvault.pack.chzhtax.rules.TestYear.PRIMARY;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Overview;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-PAC-02: the accounts, debts and insurances of a year (docs/spec/07, section 9.1). */
@Covers("FR-87")
class OverviewListTest {

    private static final String BANK = "TEST bank";

    /** Each of the two gets a paper of it. */
    @Test
    void oneAccountOnThePapersOfTwoPersonsIsOpen() {
        DocumentFact first = account("1", PRIMARY, "TEST-1");
        Overview joint = overview(first, account("2", PARTNER, "TEST-1"));
        assertEquals(Map.of(), totals(joint));
        // Two papers in each of the sections income_assets, assets and withholding_claim
        assertEquals(6, joint.uncheckedValues());

        Overview own = overview(first, account("2", PARTNER, "TEST-2"));
        assertEquals(new BigDecimal("0.02"), totals(own).get("assets"));
        assertEquals(new BigDecimal("0.02"), totals(own).get("income_assets"));
        assertEquals(new BigDecimal("0.02"), totals(own).get("withholding_claim"));
        assertEquals(0, own.uncheckedValues());
    }

    @Test
    void oneLoanOnThePapersOfTwoPersonsIsOpen() {
        Overview found = overview(loan("1", PRIMARY), loan("2", PARTNER));

        assertEquals(Map.of(), totals(found));
        assertEquals(4, found.uncheckedValues());
    }

    @Test
    void twoCopiesOfAJointTaxStatementAreOpen() {
        Overview joint =
                overview(statement("1", PRIMARY, "TEST-1"), statement("2", PARTNER, "TEST-1"));
        assertEquals(Map.of(), totals(joint));
        assertEquals(4, joint.uncheckedValues());

        Overview own =
                overview(statement("1", PRIMARY, "TEST-1"), statement("2", PARTNER, "TEST-2"));
        assertEquals(new BigDecimal("0.02"), totals(own).get("assets"));
        assertEquals(0, own.uncheckedValues());
    }

    /** A total is on a statement once, also if the second one names another person. */
    @Test
    void twoTotalsOnOneTaxStatementAreOpen() {
        DocumentFact paper =
                new TestPaper("1", "bank_tax_statement", PRIMARY)
                        .francs("tax_value_total", "0.01")
                        .francs("tax_value_total", "0.01", PARTNER)
                        .francs("income_a", "0.00")
                        .francs("income_b", "0.00")
                        .build();

        assertEquals(Map.of(), totals(overview(paper)));
        // Income and assets
        assertEquals(2, overview(paper).uncheckedValues());
    }

    /** The certificate of the year has another date than the receipt. */
    @Test
    void twoDatesProveNoSecondDonation() {
        DocumentFact first = donation("1", "1970-01-01");
        Overview found = OverviewRules.of(in1970(first, donation("2", "1970-12-31")));
        assertEquals(Map.of(), totals(found));
        assertEquals(2, found.uncheckedValues());
        assertEquals(
                Map.of("deduction_other", new BigDecimal("0.01")),
                totals(OverviewRules.of(in1970(first))));
    }

    private static YearFacts in1970(DocumentFact... papers) {
        return new YearFacts(1970, TestYear.couple().facts().persons(), List.of(papers));
    }

    private static DocumentFact donation(String name, String date) {
        return new TestPaper(name, "donation_receipt", TestYear.PRIMARY)
                .issuer("TEST receiver")
                .francs("amount", "0.01")
                .word("date", ValueType.DATE, date)
                .build();
    }

    private static TestPaper number(TestPaper paper, String number) {
        return paper.word("account_last4", ValueType.IDENTIFIER, number);
    }

    private static DocumentFact account(String name, UUID person, String number) {
        return number(new TestPaper(name, "bank_interest_statement", person).issuer(BANK), number)
                .francs("tax_value", "0.01")
                .francs("interest_gross", "0.01")
                .francs("withholding_tax", "0.01")
                .build();
    }

    private static DocumentFact loan(String name, UUID person) {
        return new TestPaper(name, "debt_statement", person)
                .issuer(BANK)
                .francs("debt", "0.01")
                .francs("interest", "0.01")
                .build();
    }

    private static DocumentFact statement(String name, UUID person, String number) {
        return new TestPaper(name, "bank_tax_statement", person)
                .issuer(BANK)
                .francs("tax_value_total", "0.01")
                .francs("income_a", "0.00")
                .francs("income_b", "0.01")
                .word("client_last4", ValueType.IDENTIFIER, number)
                .build();
    }
}
