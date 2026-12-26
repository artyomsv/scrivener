package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.AssetYear.assertReady;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideFieldState;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-04: rules C04, C33 and C34. Two papers of one bank can show the same money. */
@Covers("FR-52")
class AssetTwiceTest {

    private static final String[] STATEMENT = {
        "tax_value_total=1.00", "income_a=1.00", "income_b=1.00", "withholding_claim=0.35"
    };

    private static final String[] INTEREST = {
        "tax_value=1.00", "interest_gross=1.00", "withholding_tax=0.35"
    };

    private static AssetYear bank() {
        return AssetYear.couple().issuer("TEST-bank");
    }

    /** The sum stays visible, and a person must look at it. */
    private static void assertTwice(AssetYear year, String line, String amount, ListColumn column) {
        assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf(line), line);
        assertEquals(amount, year.amountOf(line), line);
        assertEquals(
                List.of("paper_twice", "paper_twice"),
                year.list(column).stream().map(AssetYear::note).toList());
    }

    /** The tax statement holds the account too. */
    @Test
    void aTaxStatementAndAnInterestStatementOfOneBankAreAQuestion() {
        AssetYear year =
                bank().paper("bank_tax_statement", STATEMENT)
                        .paper("bank_interest_statement", INTEREST);
        assertTwice(year, "securities.400", "2", ListColumn.TAX_VALUE);
        assertTwice(year, "securities.539", "2", ListColumn.INCOME_A);
        assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf("income.150"));

        AssetYear other =
                bank().paper("bank_tax_statement", STATEMENT)
                        .issuer("TEST-other")
                        .paper("bank_interest_statement", INTEREST);
        assertReady(other, "securities.400", "2");
        assertReady(other, "securities.539", "2");
    }

    @ParameterizedTest
    @CsvSource({
        "bank_tax_statement, client_last4=0001, client_last4=0001, paper_twice",
        "bank_tax_statement, client_last4=0001, client_last4=0002, bank_depot_total",
        "bank_tax_statement, client_last4=0001, client_last4=0002?, paper_twice",
        "bank_interest_statement, account_last4=0001, account_last4=0001, paper_twice",
        "bank_interest_statement, account_last4=0001, account_last4=0002, bank_account",
        "bank_interest_statement, account_last4=0001, account_fees=0.01, paper_twice"
    })
    void onlyTwoCheckedNumbersMakeTwoAccounts(
            String type, String first, String second, String note) {
        String value =
                type.equals("bank_tax_statement") ? "tax_value_total=1.00" : "tax_value=1.00";
        AssetYear year = bank().paper(type, value, first).paper(type, value, second);
        assertEquals(
                List.of(note, note),
                year.list(ListColumn.TAX_VALUE).stream().map(AssetYear::note).toList());
    }

    @Test
    void theDebtsOfOneBankOnTwoPapersAreAQuestion() {
        AssetYear year =
                bank().paper("bank_tax_statement", "debt_total=1.00", "debt_interest=0.01")
                        .paper("debt_statement", "debt=1.00", "interest=0.01");
        assertTwice(year, "debts.3200", "2", ListColumn.DEBT);
        AssetYear interest =
                bank().paper("bank_tax_statement", "debt_total=1.00", "debt_interest=1.00")
                        .paper("debt_statement", "debt=1.00", "interest=1.00");
        assertTwice(interest, "debts.3201", "2", ListColumn.DEBT_INTEREST);

        AssetYear none =
                bank().paper("bank_tax_statement", "debt_total=0.00", "debt_interest=0.00")
                        .paper("debt_statement", "debt=1.00", "interest=0.01");
        assertEquals(
                List.of("", ""), none.list(ListColumn.DEBT).stream().map(AssetYear::note).toList());
    }

    @ParameterizedTest
    @CsvSource({"start_year=1970, true", "start_year=1971, false", "end_year=1971, true"})
    void twoInsurancesOfOneInsurerNeedAnotherYear(String second, boolean twice) {
        AssetYear year =
                bank().paper("life_insurance_value", "tax_value=1.00", "start_year=1970")
                        .paper("life_insurance_value", "tax_value=1.00", second);
        if (twice) {
            assertTwice(year, "assets.406", "2", ListColumn.INSURANCE);
        } else {
            assertReady(year, "assets.406", "2");
        }
    }

    @Test
    void thePapersOfTwoPersonsAreTwoAccounts() {
        String[] value = {"tax_value=1.00"};
        AssetYear year =
                bank().paper("life_insurance_value", value)
                        .paperOf(Optional.of(TestYear.PARTNER), "life_insurance_value", value);
        assertReady(year, "assets.406", "2");

        AssetYear nobody =
                bank().paper("life_insurance_value", value)
                        .paperOf(Optional.empty(), "life_insurance_value", value);
        assertTwice(nobody, "assets.406", "2", ListColumn.INSURANCE);
    }
}
