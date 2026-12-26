package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.AssetYear.assertDoubt;
import static docvault.pack.chzhtax.rules.AssetYear.assertReady;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-04: rule C21 in a year with an eSteuerauszug (docs/spec/07, 13.1). */
@Covers("FR-89")
class ImportedCostsTest {

    private static final String COSTS = "deductions.283.state";
    private static final String BANK = "bank_tax_statement";
    private static final List<String> COST_LINES = List.of(COSTS, "deductions.283.federal");

    private static AssetYear statement(String kind, String... values) {
        return AssetYear.couple().says("asset_cost_kind", kind).paper(BANK, values);
    }

    /** The canton says that the import brings these costs too, so they could count twice. */
    @ParameterizedTest
    @CsvSource({
        "true, bank_imported_costs",
        "true?, bank_unclear",
        "false?, bank_unclear",
        "0.00, bank_unclear"
    })
    void costsThatTheImportCanBringAreAQuestion(String word, String note) {
        for (String kind : List.of("FLAT", "ACTUAL")) {
            AssetYear year =
                    statement(
                            kind,
                            "securities_value=100000",
                            "expense_item=300",
                            "e_statement=" + word);
            for (String line : COST_LINES) {
                assertDoubt(year, line, note);
                assertEquals("300", year.amountOf(line), line);
            }
        }
    }

    @Test
    void costsWithoutAnImportAreReady() {
        String[] values = {"securities_value=100000", "expense_item=300", "e_statement=false"};
        for (String kind : List.of("FLAT", "ACTUAL")) {
            for (String line : COST_LINES) {
                assertReady(statement(kind, values), line, "300");
            }
        }
        AssetYear one =
                statement("FLAT", "securities_value=100000", "e_statement=false")
                        .paper(BANK, "securities_value=100000", "e_statement=true");
        assertDoubt(one, COSTS, "bank_imported_costs");
    }

    /** Nothing can count twice, so the user has nothing to look for. */
    @Test
    void costsOfZeroAreNoQuestionAboutTheImport() {
        AssetYear year = statement("FLAT", "securities_value=0.00", "e_statement=true");

        assertReady(year, COSTS, "0");
    }
}
