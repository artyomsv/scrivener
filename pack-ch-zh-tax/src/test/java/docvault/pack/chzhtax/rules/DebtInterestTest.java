package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.AssetYear.assertDoubt;
import static docvault.pack.chzhtax.rules.AssetYear.assertReady;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import java.util.List;
import org.junit.jupiter.api.Test;

/** T-PAC-04: the rule C13, line 250 (docs/spec/07, section 11). */
@Covers({"FR-80", "FR-81"})
class DebtInterestTest {

    private static final String LIST = "debts.3201";
    private static final List<String> BOTH =
            List.of("deductions.250.state", "deductions.250.federal");
    private static final String LIMIT = "debt_interest_limit";

    private static AssetYear debt(String interest) {
        return AssetYear.couple().paper("debt_statement", "debt=1.00", "interest=" + interest);
    }

    private static AssetYear withIncome(AssetYear year) {
        return year.paper(
                "bank_tax_statement",
                "tax_value_total=1.00",
                "income_a=0.00",
                "income_b=1000.00",
                "withholding_claim=0.00");
    }

    @Test
    void withoutAPaperTheLineIsEmpty() {
        for (String line : BOTH) {
            assertEquals(GuideFieldState.EMPTY, AssetYear.couple().stateOf(line), line);
        }
    }

    @Test
    void theInterestOfEachPaperIsAdded() {
        AssetYear year = debt("100.40").paper("debt_statement", "debt=1.00", "interest=200.40");
        assertEquals(
                List.of("100", "200"),
                year.list(ListColumn.DEBT_INTEREST).stream().map(AssetYear::digits).toList());
        assertReady(year, LIST, "300");
        for (String line : BOTH) {
            assertReady(year, line, "300");
            assertEquals("debt_interest_private", year.noteOf(line), line);
        }
    }

    /** The limit is the income from assets and CHF 50000. */
    @Test
    void aboveTheLimitAPersonMustLook() {
        for (String line : BOTH) {
            assertReady(debt("50000.00"), line, "50000");
            assertDoubt(debt("50001.00"), line, LIMIT);
            assertEquals("50000", debt("50001.00").amountOf(line), line);

            assertReady(withIncome(debt("51000.00")), line, "51000");
            assertDoubt(withIncome(debt("51001.00")), line, LIMIT);
            assertEquals("51000", withIncome(debt("51001.00")).amountOf(line), line);
        }
    }

    /** Real estate has no rule, so only an own amount raises the limit. */
    @Test
    void anOwnAmountOfRealEstateRaisesTheLimit() {
        AssetYear year = debt("60000.00").amount("line_188", "10000");
        for (String line : BOTH) {
            assertReady(year, line, "60000");
        }
    }

    @Test
    void openRealEstateKeepsTheLineFromReady() {
        AssetYear year = debt("1.00").paper("unsupported_tax_paper");
        for (String line : BOTH) {
            assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf(line), line);
            assertEquals("1", year.amountOf(line), line);
        }
    }

    @Test
    void aPaperWithoutInterestLeavesTheLineOpen() {
        AssetYear year = debt("1.00").paper("debt_statement", "debt=1.00");
        for (String line : BOTH) {
            assertDoubt(year, line, "list_open");
            assertEquals("-", year.amountOf(line), line);
        }
        for (String line : BOTH) {
            assertDoubt(debt("1.00 EUR"), line, "list_open");
        }
    }

    /** ZHprivateTax could have the interest already. */
    @Test
    void theInterestOfAnImportHasTheNoteOfTheDebt() {
        AssetYear year =
                AssetYear.couple()
                        .paper(
                                "bank_tax_statement",
                                "e_statement=true",
                                "debt_total=1.00",
                                "debt_interest=1.00");
        GuideField entry = year.list(ListColumn.DEBT_INTEREST).getFirst();
        assertEquals(GuideFieldState.READY, entry.state());
        assertEquals("bank_imported_debt", AssetYear.note(entry));
        assertReady(year, LIST, "1");
    }

    @Test
    void anOwnAmountInAnotherCurrencyIsNotCounted() {
        AssetYear year = debt("1.00").amount("line_188", "1", "EUR");
        for (String line : BOTH) {
            assertDoubt(year, line, "pension_amount_unusable");
            assertEquals("-", year.amountOf(line), line);
        }
    }
}
