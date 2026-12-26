package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.ExamplePapers.assertAmount;
import static docvault.pack.chzhtax.rules.ExamplePapers.donation;
import static docvault.pack.chzhtax.rules.ExamplePapers.salary;

import docvault.arch.Covers;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-PAC-04: the filled-in return of the canton for a whole year. All numbers are from the guide of
 * 2025 (form 305), pages 33 to 38, read on 26.12.2026. The address is in docs/spec/07, 18.1.
 *
 * <p>The rules are those of 2026. The amounts that this example needs are the same in both years,
 * with two exceptions for the tax of the canton: line 290 had CHF 6'100, and line 370 CHF 9'300 for
 * a child. These two lines are own entries in the state column. The federal column has none.
 */
@Covers({"FR-80", "FR-81"})
class OfficialExampleTest {

    /** Pages 35 and 37. The canton shows only the result of the lines 188, 240 and 283. */
    private static AssetYear federalTax() {
        return withChildren(ExamplePapers.couple())
                .document(salary("salary-1", TestYear.PRIMARY, "83841"))
                .document(salary("salary-2", TestYear.PARTNER, "42000"))
                .amount("line_150", "3843")
                .amount("line_188", "15680")
                .says("travel_kind_p1", "PUBLIC")
                .amount("travel_ticket_cost_p1", "700")
                .says("meal_days_p1", "240")
                .says("part_time_p1", "NO")
                .amount("line_240", "3200")
                .paper("debt_statement", "debt=750000", "interest=8000")
                .paper("pillar3a_certificate", "paid_ordinary=7258")
                .amount("line_601", "7260")
                .amount("line_603", "850")
                .amount("line_604", "3843")
                .amount("line_283", "240")
                .document(donation("PARTY", "100"))
                .document(donation("CHARITY", "400"));
    }

    /** With an own amount in line 370, the pack asks for the children in line 613 too. */
    private static AssetYear stateTax() {
        return federalTax()
                .amount("line_290", "6100")
                .amount("line_370", "18600")
                .amount("line_613", "2600");
    }

    private static AssetYear withChildren(AssetYear year) {
        UUID first = TestYear.id("TEST-child-1");
        UUID second = TestYear.id("TEST-child-2");
        return year.person(first, "CHILD", 2013)
                .person(second, "CHILD", 2015)
                .says("shared_custody", "NO")
                .says(ChildUpkeep.ENTRY, first + "=YES," + second + "=YES");
    }

    /** Page 34. */
    @Test
    void theListOfSecuritiesHasTheSumsOfTheCanton() {
        AssetYear year =
                ExamplePapers.securities(
                        "6060 0 53 0",
                        "3350 0 68 0",
                        "1967 0 47 0",
                        "0 113 0 39.55",
                        "5000 0 0 0",
                        "4750 200 0 70",
                        "11800 300 0 105",
                        "47659 796 547 278.60",
                        "2806 0 38 0",
                        "0 0 25 0",
                        "24711 0 218 0",
                        "0 0 407 0",
                        "24800 0 1031 0");
        assertAmount(year, "securities.400", "132903");
        assertAmount(year, "securities.539", "1409");
        assertAmount(year, "securities.542", "2434");
        assertAmount(year, "securities.150", "3843");
        // The canton prints 1345.05, which is 35% of 3843. Its form says 35% of the total of A.
        assertAmount(year, "securities.540", "493.15");
    }

    /** Pages 35 to 37. The meal days are not in the example: 240 days reach the limit of 1600. */
    @ParameterizedTest
    @CsvSource({
        "income.199, 145364",
        "job_costs.205.federal, 700",
        "job_costs.206.federal, 1600",
        "job_costs.212.federal, 2515",
        "deductions.220.federal, 4815",
        "deductions.250.federal, 8000",
        "deductions.260.federal, 7258",
        "premiums.606, 11953",
        "premiums.611.federal, 3700",
        "premiums.613.federal, 1400",
        "premiums.616.federal, 5100",
        "deductions.270.federal, 5100",
        "deductions.284.federal, 100",
        "deductions.290.federal, 14100",
        "deductions.299.federal, 42813",
        "income_total.310.federal, 102551",
        "income_total.324.federal, 400",
        "income_total.350.federal, 102151",
        "income_total.370.federal, 13600",
        "income_total.365.federal, 2800",
        "income_total.390.federal, 85751"
    })
    void theFederalColumnIsThatOfTheCanton(String line, String amount) {
        assertAmount(federalTax(), line, amount);
    }

    @ParameterizedTest
    @CsvSource({
        "deductions.220.state, 4815",
        "deductions.299.state, 38113",
        "income_total.310.state, 107251",
        "income_total.324.state, 400",
        "income_total.350.state, 106851",
        "income_total.390.state, 88251"
    })
    void theStateColumnIsThatOfTheCanton(String line, String amount) {
        assertAmount(stateTax(), line, amount);
    }

    /** Page 36: these lines do not need the two own entries. */
    @ParameterizedTest
    @CsvSource({
        "premiums.611.state, 5800",
        "premiums.613.state, 2600",
        "premiums.616.state, 8400",
        "deductions.270.state, 8400"
    })
    void thePremiumsOfTheStateTaxAreThoseOfTheCanton(String line, String amount) {
        assertAmount(federalTax(), line, amount);
    }

    /** Page 38. */
    @Test
    void theAssetsAreThoseOfTheCanton() {
        AssetYear year = ExamplePapers.assets("132903");
        assertAmount(year, "assets.406", "5470");
        assertAmount(year, "assets.460", "1208373");
        assertAmount(year, "assets.470", "750000");
        assertAmount(year, "assets.490", "458373");
    }
}
