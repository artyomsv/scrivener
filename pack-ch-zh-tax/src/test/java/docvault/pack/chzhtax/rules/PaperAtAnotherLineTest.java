package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.PaperNumberTest.assertReady;
import static docvault.pack.chzhtax.rules.PaperNumberTest.assertTwice;
import static docvault.pack.chzhtax.rules.PaperNumberTest.ordinary;
import static docvault.pack.chzhtax.rules.PaperNumberTest.unchecked;
import static docvault.pack.chzhtax.rules.PaperNumberTest.year;

import docvault.arch.Covers;
import docvault.pack.api.ValueType;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * T-PAC-04: a word or a person can send the second paper with one number to another line. The money
 * is then in both (docs/spec/07, section 11, "Two papers, one amount").
 */
@Covers({"FR-80", "FR-81"})
class PaperAtAnotherLineTest {

    private static final String ORDINARY = "deductions.262";
    private static final String PURCHASE = "deductions.276";
    private static final ValueType NUMBER = ValueType.IDENTIFIER;

    /** One bill that two kinds send to two lines. */
    @Test
    void oneNumberAtTwoLinesIsAQuestionAtBoth() {
        AssetYear premiums =
                year(premium("1", "LIFE", "TEST-1"), premium("2", "ACCIDENT", "TEST-1"));
        assertTwice(premiums, "premiums.602");
        assertTwice(premiums, "premiums.603");

        AssetYear two = year(premium("1", "LIFE", "TEST-1"), premium("2", "ACCIDENT", "TEST-2"));
        assertReady(two, "premiums.602");
        assertReady(two, "premiums.603");
    }

    /** The overview of the insurer has this bill already, by one of the two answers. */
    @Test
    void oneBillWithTwoAnswersAboutTheOverviewIsAQuestion() {
        for (String line : List.of("health.302", "health.308")) {
            assertTwice(year(bill("1", "false", "TEST-1"), bill("2", "true", "TEST-1")), line);
            assertReady(year(bill("1", "false", "TEST-1"), bill("2", "true", "TEST-2")), line);
        }
    }

    /** A wrong reading can be the other number, so the equal one is only a hint. That is enough. */
    @Test
    void anUncheckedNumberIsFoundAtAnotherLineToo() {
        assertTwice(
                unchecked(
                        "invoice_number",
                        bill("1", "false", "TEST-1"),
                        bill("2", "true", "TEST-1")),
                "health.302");
        assertTwice(
                unchecked(
                        "contract_last4",
                        ordinary("1", TestYear.PRIMARY, "TEST-1"),
                        ordinary("2", TestYear.PARTNER, "TEST-1")),
                ORDINARY);
    }

    @Test
    void oneContractOfTwoPersonsIsAQuestionAtBothLines() {
        AssetYear same =
                year(
                        ordinary("1", TestYear.PRIMARY, "TEST-1"),
                        ordinary("2", TestYear.PARTNER, "TEST-1"));
        assertTwice(same, ORDINARY);
        assertTwice(same, "deductions.263");

        AssetYear two =
                year(
                        ordinary("1", TestYear.PRIMARY, "TEST-1"),
                        ordinary("2", TestYear.PARTNER, "TEST-2"));
        assertReady(two, ORDINARY);
        assertReady(two, "deductions.263");
    }

    /** One certificate for the ordinary payment and one for the purchase: each amount is once. */
    @Test
    void twoAmountsOfOneContractOnTwoPapersAreNotOne() {
        TestPaper purchase =
                new TestPaper("2", "pillar3a_certificate", TestYear.PRIMARY)
                        .issuer("TEST issuer")
                        .francs("paid_purchase", "0.01")
                        .word("purchase_for_year", ValueType.YEAR, "2025")
                        .word("contract_last4", NUMBER, "TEST-1");
        AssetYear year = year(ordinary("1", TestYear.PRIMARY, "TEST-1"), purchase);
        assertReady(year, ORDINARY);
        assertReady(year, PURCHASE);
    }

    private static TestPaper premium(String name, String kind, String number) {
        return new TestPaper(name, "insurance_premium", TestYear.PRIMARY)
                .issuer("TEST issuer")
                .francs("amount", "0.01")
                .word("premium_kind", ValueType.TEXT, kind)
                .word("invoice_number", NUMBER, number);
    }

    private static TestPaper bill(String name, String listed, String number) {
        return new TestPaper(name, "medical_bill", TestYear.PRIMARY)
                .issuer("TEST issuer")
                .francs("amount_total", "0.01")
                .francs("amount_reimbursed", "0.00")
                .word("cost_group", ValueType.TEXT, "DENTIST")
                .word("in_insurer_overview", ValueType.YES_NO, listed)
                .word("invoice_number", NUMBER, number);
    }
}
