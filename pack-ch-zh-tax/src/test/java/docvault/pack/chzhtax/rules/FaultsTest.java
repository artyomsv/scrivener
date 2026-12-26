package docvault.pack.chzhtax.rules;

import docvault.arch.Covers;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.function.Executable;

/**
 * A test run, not for merge: each test here must be red. The same tests are green without a fault.
 */
@Covers("FR-80")
@SuppressWarnings("JUnitMethodInvoked") // each test runs once more with one fault
class FaultsTest {

    private record Planted(String fault, String test, Executable run) {}

    @TestFactory
    Stream<DynamicTest> eachFaultIsFound() {
        return Stream.of(one())
                .flatMap(List::stream)
                .map(planted ->
                        DynamicTest.dynamicTest(
                                planted.fault() + " in " + planted.test(), () -> run(planted)));
    }

    private static void run(Planted planted) throws Throwable {
        Fault.ACTIVE.add(planted.fault());
        try {
            planted.run().execute();
        } finally {
            Fault.ACTIVE.clear();
        }
    }

    private static List<Planted> one() {
        return List.of(
                new Planted(
                        "party_date",
                        "aPartyDonationOfAnotherYearIsAQuestion",
                        () ->
                                new TaxableIncomeTest()
                                        .aPartyDonationOfAnotherYearIsAQuestion(
                                                "2025-12-31",
                                                docvault.pack.api.GuideFieldState.NEEDS_CHECK)),
                new Planted(
                        "no_party",
                        "theFederalTotalCountsThePartyDonationToo",
                        () ->
                                new OfficialPartYearExampleTest()
                                        .theFederalTotalCountsThePartyDonationToo()),
                new Planted(
                        "flat",
                        "theFederalColumnIsThatOfTheCanton",
                        () ->
                                new OfficialExampleTest()
                                        .theFederalColumnIsThatOfTheCanton(
                                                "job_costs.212.federal", "2515")),
                new Planted(
                        "couple",
                        "theFederalColumnIsThatOfTheCanton",
                        () ->
                                new OfficialExampleTest()
                                        .theFederalColumnIsThatOfTheCanton(
                                                "income_total.390.federal", "85751")),
                new Planted(
                        "premium",
                        "thePremiumsOfTheStateTaxAreThoseOfTheCanton",
                        () ->
                                new OfficialExampleTest()
                                        .thePremiumsOfTheStateTaxAreThoseOfTheCanton(
                                                "deductions.270.state", "8400")));
    }
}
