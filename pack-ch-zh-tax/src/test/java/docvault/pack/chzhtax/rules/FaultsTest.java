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
@Covers("FR-89")
@SuppressWarnings("JUnitMethodInvoked") // each test runs once more with one fault
class FaultsTest {

    private record Planted(String fault, String test, Executable run) {}

    @TestFactory
    Stream<DynamicTest> eachFaultIsFound() {
        return Stream.of(one(), two(), three(), four())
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
                        "never_import",
                        "aStatementWithBarcodePagesIsImportedAndNotTyped",
                        () ->
                                new BankPaperTest()
                                        .aStatementWithBarcodePagesIsImportedAndNotTyped()),
                new Planted(
                        "source_not_ready",
                        "theTotalsOfAnImportAreCountedOnceAndAreThereToCompare",
                        () ->
                                new BankPaperTest()
                                        .theTotalsOfAnImportAreCountedOnceAndAreThereToCompare()),
                new Planted(
                        "step_not_ready",
                        "theTotalsOfAnImportAreCountedOnceAndAreThereToCompare",
                        () ->
                                new BankPaperTest()
                                        .theTotalsOfAnImportAreCountedOnceAndAreThereToCompare()),
                new Planted(
                        "import_not_counted",
                        "theTotalsOfAnImportAreCountedOnceAndAreThereToCompare",
                        () ->
                                new BankPaperTest()
                                        .theTotalsOfAnImportAreCountedOnceAndAreThereToCompare()),
                new Planted(
                        "compare_note",
                        "theTotalsOfAnImportAreCountedOnceAndAreThereToCompare",
                        () ->
                                new BankPaperTest()
                                        .theTotalsOfAnImportAreCountedOnceAndAreThereToCompare()));
    }

    private static List<Planted> two() {
        return List.of(
                new Planted(
                        "debt_note",
                        "theDebtOfAnImportHasItsOwnNote",
                        () -> new BankPaperTest().theDebtOfAnImportHasItsOwnNote()),
                new Planted(
                        "debt_imported",
                        "theDebtOfAnImportHasItsOwnNote",
                        () -> new BankPaperTest().theDebtOfAnImportHasItsOwnNote()),
                new Planted(
                        "depot_note",
                        "aStatementWithoutBarcodePagesAsksForTheTotalOfTheDepot",
                        () ->
                                new BankPaperTest()
                                        .aStatementWithoutBarcodePagesAsksForTheTotalOfTheDepot()),
                new Planted(
                        "silent_is_typed",
                        "anUnclearKindOfStatementKeepsItsLinesOpen",
                        () -> new BankPaperTest().anUnclearKindOfStatementKeepsItsLinesOpen("")),
                new Planted(
                        "unchecked_kind",
                        "anUnclearKindOfStatementKeepsItsLinesOpen",
                        () ->
                                new BankPaperTest()
                                        .anUnclearKindOfStatementKeepsItsLinesOpen(
                                                "e_statement=true?")));
    }

    private static List<Planted> three() {
        return List.of(
                new Planted(
                        "unchecked_kind",
                        "anUnclearKindOfStatementKeepsItsLinesOpen",
                        () ->
                                new BankPaperTest()
                                        .anUnclearKindOfStatementKeepsItsLinesOpen(
                                                "e_statement=false?")),
                new Planted(
                        "twice_is_first",
                        "anUnclearKindOfStatementKeepsItsLinesOpen",
                        () ->
                                new BankPaperTest()
                                        .anUnclearKindOfStatementKeepsItsLinesOpen(
                                                "e_statement=true e_statement=true")),
                new Planted(
                        "other_word",
                        "anUnclearKindOfStatementKeepsItsLinesOpen",
                        () ->
                                new BankPaperTest()
                                        .anUnclearKindOfStatementKeepsItsLinesOpen(
                                                "e_statement=0.00")),
                new Planted(
                        "unclear_is_ready",
                        "anUnclearKindOfStatementKeepsItsLinesOpen",
                        () -> new BankPaperTest().anUnclearKindOfStatementKeepsItsLinesOpen("")),
                new Planted(
                        "kind_not_named",
                        "theLineNamesTheFieldThatIsNotChecked",
                        () -> new BankPaperTest().theLineNamesTheFieldThatIsNotChecked()));
    }

    private static List<Planted> four() {
        return List.of(
                new Planted(
                        "import_with_doubt",
                        "anImportWithADoubtIsNoImportYet",
                        () ->
                                new BankPaperTest()
                                        .anImportWithADoubtIsNoImportYet(
                                                "tax_value_total=1.00?", ListColumn.TAX_VALUE, "")),
                new Planted(
                        "import_hides_twice",
                        "anImportAndAnInterestStatementOfOneBankAreStillAQuestion",
                        () ->
                                new BankPaperTest()
                                        .anImportAndAnInterestStatementOfOneBankAreStillAQuestion()),
                new Planted(
                        "account_note",
                        "eachAccountIsOneLineToType",
                        () -> new BankPaperTest().eachAccountIsOneLineToType()),
                new Planted(
                        "note_without_amount",
                        "aColumnWithoutAnAmountHasNoNote",
                        () -> new BankPaperTest().aColumnWithoutAnAmountHasNoNote()));
    }
}
