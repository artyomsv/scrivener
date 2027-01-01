package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideFieldState;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * T-PAC-04: a list with several accounts or insurances beside a second paper. A number proves
 * something only if each thing on the list has one (docs/spec/07, section 11, "Two papers, one
 * amount").
 */
@Covers({"FR-80", "FR-81"})
class PaperListTest {

    private static final String INSURANCE = "life_insurance_value";
    private static final String ACCOUNT = "bank_interest_statement";
    private static final String TWICE = "paper_twice";

    /** A reading gives no row, so nobody knows whose year the only one is. */
    @Test
    void withoutRowsEachInsuranceNeedsItsYear() {
        AssetYear year =
                twoPapers(
                        INSURANCE,
                        "start_year=1961",
                        "tax_value=1.00",
                        "tax_value=1.00",
                        "start_year=1960");
        assertEquals(List.of(TWICE, TWICE), notes(year, ListColumn.INSURANCE));
        assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf("assets.406"));
        assertEquals("3", year.amountOf("assets.406"));
    }

    @Test
    void withoutRowsEachAccountNeedsItsNumber() {
        AssetYear year =
                twoPapers(
                        ACCOUNT,
                        "account_last4=0002",
                        "tax_value=1.00",
                        "tax_value=1.00",
                        "account_last4=0001");
        assertEquals(List.of(TWICE, TWICE), notes(year, ListColumn.TAX_VALUE));
        assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf("securities.400"));
        assertEquals("3", year.amountOf("securities.400"));
    }

    /** Only one amount was read, but two starts: the end can be that of the other insurance. */
    @Test
    void twoYearsOfOneKindAreTwoInsurancesToo() {
        AssetYear year =
                twoPapers(
                        INSURANCE,
                        "end_year=1971",
                        "tax_value=1.00",
                        "start_year=1960",
                        "start_year=1961",
                        "end_year=1970");
        assertEquals(List.of(TWICE, TWICE), notes(year, ListColumn.INSURANCE));
    }

    /** Two numbers in one row are no number for the other row. */
    @Test
    void theNumbersOfOneRowProveNothingForAnotherOne() {
        AssetYear year =
                twoPapers(
                        ACCOUNT,
                        "account_last4=0002",
                        "tax_value@1=1.00",
                        "account_last4@1=0001",
                        "account_last4@1=0003",
                        "tax_value@2=1.00");
        assertEquals(List.of(TWICE, TWICE, TWICE), notes(year, ListColumn.TAX_VALUE));
    }

    /** No real second contract gets a note. */
    @Test
    void aNumberForEachThingIsAProof() {
        AssetYear insurances =
                twoPapers(
                        INSURANCE,
                        "end_year=1972",
                        "tax_value=1.00",
                        "tax_value=1.00",
                        "end_year=1970",
                        "end_year=1971");
        assertEquals(List.of("", ""), notes(insurances, ListColumn.INSURANCE));
        AssetYear.assertReady(insurances, "assets.406", "3");

        AssetYear accounts =
                twoPapers(
                        ACCOUNT,
                        "account_last4=0003",
                        "tax_value=1.00",
                        "tax_value=1.00",
                        "account_last4=0001",
                        "account_last4=0002");
        assertEquals(
                List.of("bank_account", "bank_account"), notes(accounts, ListColumn.TAX_VALUE));
    }

    /** The second paper has one thing with this number. */
    private static AssetYear twoPapers(String type, String number, String... first) {
        return AssetYear.couple()
                .issuer("TEST-issuer")
                .paper(type, first)
                .paper(type, "tax_value=1.00", number);
    }

    private static List<String> notes(AssetYear year, ListColumn column) {
        return year.list(column).stream().map(AssetYear::note).toList();
    }
}
