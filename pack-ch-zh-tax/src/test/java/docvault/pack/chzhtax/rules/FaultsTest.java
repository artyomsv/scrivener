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
                        "imported_costs",
                        "costsThatTheImportCanBringAreAQuestion",
                        () ->
                                new ImportedCostsTest()
                                        .costsThatTheImportCanBringAreAQuestion(
                                                "true", "bank_imported_costs")),
                new Planted(
                        "imported_costs",
                        "costsWithoutAnImportAreReady",
                        () -> new ImportedCostsTest().costsWithoutAnImportAreReady()),
                new Planted(
                        "unclear_costs",
                        "costsThatTheImportCanBringAreAQuestion",
                        () ->
                                new ImportedCostsTest()
                                        .costsThatTheImportCanBringAreAQuestion(
                                                "false?", "bank_unclear")),
                new Planted(
                        "zero_costs",
                        "costsOfZeroAreNoQuestionAboutTheImport",
                        () -> new ImportedCostsTest().costsOfZeroAreNoQuestionAboutTheImport()));
    }
}
