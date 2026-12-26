package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.ExamplePapers.assertAmount;
import static docvault.pack.chzhtax.rules.ExamplePapers.donation;
import static docvault.pack.chzhtax.rules.ExamplePapers.salary;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-PAC-04: the filled-in return of the canton for 1 January to 31 May 2026. All numbers are from
 * the guide of 2026 (form 305, part-year edition), pages 34 to 38, read on 26.12.2026. The address
 * is in docs/spec/07, 18.1.
 *
 * <p>The pack does not calculate a part of a year. So an amount that the canton reduced to 150 days
 * is an own entry here, and never a result. The sums do not depend on the days.
 */
@Covers({"FR-80", "FR-81"})
class OfficialPartYearExampleTest {

    /** Pages 35 and 37. Line 283 is empty there. */
    private static AssetYear income(String premiums, String twoEarners, String children) {
        return ExamplePapers.couple()
                .document(salary("salary-1", TestYear.PRIMARY, "32247"))
                .document(salary("salary-2", TestYear.PARTNER, "16153"))
                .amount("line_150", "1872")
                .amount("line_188", "12250")
                .amount("line_220", "1926")
                .amount("line_240", "1333")
                .paper("debt_statement", "debt=750000", "interest=4688")
                .paper("pillar3a_certificate", "paid_ordinary=7258")
                .amount("line_270", premiums)
                .amount("line_283", "0")
                .amount("line_290", twoEarners)
                .document(donation("CHARITY", "120"))
                .amount("line_370", children);
    }

    private static AssetYear stateTax() {
        return income("3500", "2583", "7833").document(donation("PARTY", "100"));
    }

    private static AssetYear federalTax() {
        return income("2125", "5875", "5667").amount("line_365", "1167");
    }

    /** Page 34. */
    @Test
    void theListOfSecuritiesHasTheSumsOfTheCanton() {
        AssetYear year =
                ExamplePapers.securities(
                        "6060 0 53 0",
                        "0 0 19 0",
                        "20000 950 0 332.50",
                        "4350 200 0 70",
                        "5960 230 0 80.50",
                        "7610 0 0 0",
                        "10000 0 0 0",
                        "3795 0 0 0",
                        "0 0 420 0",
                        "24900 0 0 0");
        assertAmount(year, "securities.400", "82675");
        assertAmount(year, "securities.539", "1380");
        assertAmount(year, "securities.542", "492");
        assertAmount(year, "securities.150", "1872");
        assertAmount(year, "securities.540", "483.00");
    }

    @ParameterizedTest
    @CsvSource({
        "income.199, 62522",
        "deductions.250.state, 4688",
        "deductions.260.state, 7258",
        "deductions.284.state, 100",
        "deductions.299.state, 21388",
        "income_total.310.state, 41134",
        "income_total.324.state, 120",
        "income_total.350.state, 41014",
        "income_total.390.state, 33181"
    })
    void theStateColumnIsThatOfTheCanton(String line, String amount) {
        assertAmount(stateTax(), line, amount);
    }

    /**
     * Page 37. The federal column of the canton has CHF 100 in line 284, but its total of 23205 is
     * the sum of the other lines only. Without this donation each number is that of the canton.
     */
    @ParameterizedTest
    @CsvSource({
        "deductions.299.federal, 23205",
        "income_total.310.federal, 39317",
        "income_total.350.federal, 39197",
        "income_total.390.federal, 32363"
    })
    void theFederalColumnIsThatOfTheCantonWithoutThePartyDonation(String line, String amount) {
        assertAmount(federalTax(), line, amount);
    }

    /** The guide of 2025 counts the donation in its federal total, as we do. */
    @Test
    void theFederalTotalCountsThePartyDonationToo() {
        AssetYear year = federalTax().document(donation("PARTY", "100"));
        assertAmount(year, "deductions.299.federal", "23305");
        assertAmount(year, "income_total.390.federal", "32263");
    }

    /** Page 37, note to number 24.1: two children, before the reduction to 150 days. */
    @Test
    void twoChildrenHaveTheAmountOfAWholeYear() {
        ChildYear year = ChildYear.couple().born(2014, 2016);
        assertEquals("18800", AssetYear.digits(year.line("income_total.370.state")));
        assertEquals("13600", AssetYear.digits(year.line("income_total.370.federal")));
    }

    /** Page 38. */
    @Test
    void theAssetsAreThoseOfTheCanton() {
        AssetYear year = ExamplePapers.assets("82675");
        assertAmount(year, "assets.460", "1158145");
        assertAmount(year, "assets.490", "408145");
    }
}
