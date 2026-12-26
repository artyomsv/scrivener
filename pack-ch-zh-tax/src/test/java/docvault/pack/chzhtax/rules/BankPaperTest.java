package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.AssetYear.assertDoubt;
import static docvault.pack.chzhtax.rules.AssetYear.assertReady;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-PAC-04: what the user does with each kind of bank paper (docs/spec/07, 13.1). */
@Covers("FR-89")
class BankPaperTest {

    private static final String STATEMENT = "bank_tax_statement";
    private static final List<ListColumn> SECURITIES =
            List.of(ListColumn.TAX_VALUE, ListColumn.INCOME_A, ListColumn.INCOME_B);
    private static final List<String> TOTALS =
            List.of("securities.400", "securities.539", "securities.542");

    /** A tax statement with debts, and the words about its barcode pages. */
    private static AssetYear statement(String... words) {
        List<String> values =
                new ArrayList<>(
                        List.of(
                                "tax_value_total=3.00",
                                "income_a=1.00",
                                "income_b=2.00",
                                "withholding_claim=0.35",
                                "debt_total=1.00"));
        values.addAll(List.of(words));
        return AssetYear.couple().paper(STATEMENT, values.toArray(String[]::new));
    }

    private static GuideField only(AssetYear year, ListColumn column) {
        List<GuideField> entries = year.list(column);
        assertEquals(1, entries.size(), column.name());
        return entries.getFirst();
    }

    @Test
    void aStatementWithBarcodePagesIsImportedAndNotTyped() {
        AssetYear year = statement("e_statement=true");
        List<String> amounts = List.of("3", "1", "2");

        for (int index = 0; index < SECURITIES.size(); index++) {
            GuideField entry = only(year, SECURITIES.get(index));
            assertEquals(GuideFieldState.IMPORT_IN_FORM, entry.state(), entry.id());
            assertEquals("bank_import", AssetYear.note(entry));
            assertEquals(amounts.get(index), AssetYear.digits(entry), entry.id());
            assertEquals(Optional.of("TEST-paper-0-issuer"), entry.text());
            assertTrue(
                    entry.id().endsWith(TestYear.id("TEST-paper-0").toString().replace('-', '_')),
                    entry.id());
        }
    }

    /** The filed return has these totals, so the import must not take them out of the guide. */
    @Test
    void theTotalsOfAnImportAreCountedOnceAndAreThereToCompare() {
        AssetYear year = statement("e_statement=true").amount("cash_and_metals", "10.00");

        assertReady(year, "securities.400", "3");
        assertReady(year, "securities.150", "3");
        assertReady(year, "securities.540", "0.35");
        assertReady(year, "income.150", "3");
        assertReady(year, "assets.400", "3");
        assertReady(year, "assets.470", "1");
        assertReady(year, "assets.490", "12");
        for (String total : TOTALS) {
            assertEquals("bank_compare", year.noteOf(total), total);
        }
    }

    /** ZHprivateTax could have the debt already. Then nobody must type it again. */
    @Test
    void theDebtOfAnImportHasItsOwnNote() {
        GuideField imported = only(statement("e_statement=true"), ListColumn.DEBT);
        assertEquals(GuideFieldState.READY, imported.state());
        assertEquals("bank_imported_debt", AssetYear.note(imported));

        GuideField typed = only(statement("e_statement=false"), ListColumn.DEBT);
        assertEquals(GuideFieldState.READY, typed.state());
        assertEquals("", AssetYear.note(typed));
    }

    @Test
    void aStatementWithoutBarcodePagesAsksForTheTotalOfTheDepot() {
        AssetYear year = statement("e_statement=false");

        for (ListColumn column : SECURITIES) {
            GuideField entry = only(year, column);
            assertEquals(GuideFieldState.READY, entry.state(), entry.id());
            assertEquals("bank_depot_total", AssetYear.note(entry));
        }
        assertReady(year, "securities.400", "3");
        assertEquals("", year.noteOf("securities.400"));
    }

    /** The user could import the statement and type its amounts too. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "e_statement=true?",
                "e_statement=false?",
                "e_statement=true e_statement=false",
                "e_statement=true e_statement=true",
                "e_statement=0.00"
            })
    void anUnclearKindOfStatementKeepsItsLinesOpen(String words) {
        AssetYear year = AssetYear.couple().statementAsWritten(words);

        for (ListColumn column :
                List.of(
                        ListColumn.TAX_VALUE,
                        ListColumn.INCOME_A,
                        ListColumn.INCOME_B,
                        ListColumn.DEBT)) {
            GuideField entry = only(year, column);
            assertEquals(GuideFieldState.NEEDS_CHECK, entry.state(), entry.id());
            assertEquals("bank_unclear", AssetYear.note(entry));
            assertEquals("1", AssetYear.digits(entry), entry.id());
        }
        for (String total : List.of("securities.400", "securities.150", "assets.470")) {
            assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf(total), total);
        }
    }

    /** The page links to what a person must check. */
    @Test
    void theLineNamesTheFieldThatIsNotChecked() {
        AssetYear year = statement("e_statement=true?");

        assertTrue(
                only(year, ListColumn.TAX_VALUE)
                        .valueIds()
                        .contains(TestYear.id("TEST-paper-0-5")));
    }

    @ParameterizedTest
    @CsvSource({
        "tax_value_total=1.00?, TAX_VALUE, ''",
        "tax_value_total=1.00 EUR, TAX_VALUE, list_not_francs",
        "tax_value_total=-1.00, TAX_VALUE, list_negative"
    })
    void anImportWithADoubtIsNoImportYet(String value, ListColumn column, String note) {
        AssetYear year = AssetYear.couple().paper(STATEMENT, value, "e_statement=true");

        GuideField entry = only(year, column);
        assertEquals(GuideFieldState.NEEDS_CHECK, entry.state());
        assertEquals(note.isEmpty() ? "bank_import" : note, AssetYear.note(entry));
        assertDoubt(year, "securities.539", "list_open");
    }

    /** The barcode pages do not say that the account is not on the other paper too. */
    @Test
    void anImportAndAnInterestStatementOfOneBankAreStillAQuestion() {
        AssetYear year =
                AssetYear.couple()
                        .issuer("TEST-bank")
                        .paper(
                                STATEMENT,
                                "tax_value_total=1.00",
                                "income_a=0.00",
                                "income_b=0.00",
                                "e_statement=true")
                        .paper(
                                "bank_interest_statement",
                                "tax_value=1.00",
                                "interest_gross=0.00",
                                "withholding_tax=0.00");

        assertEquals(
                List.of("paper_twice", "paper_twice"),
                year.list(ListColumn.TAX_VALUE).stream().map(AssetYear::note).toList());
        assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf("securities.400"));
    }

    @Test
    void eachAccountIsOneLineToType() {
        AssetYear year =
                AssetYear.couple()
                        .paper(
                                "bank_interest_statement",
                                "tax_value@1=1.00",
                                "interest_gross@1=1.00",
                                "withholding_tax@1=0.35",
                                "tax_value@2=2.00",
                                "interest_gross@2=1.00",
                                "withholding_tax@2=0.00");

        List<GuideField> accounts = year.list(ListColumn.TAX_VALUE);
        assertEquals(List.of("1", "2"), accounts.stream().map(AssetYear::digits).toList());
        for (GuideField account : accounts) {
            assertEquals(GuideFieldState.READY, account.state());
            assertEquals("bank_account", AssetYear.note(account));
        }
        assertEquals("bank_account", AssetYear.note(only(year, ListColumn.INCOME_A)));
        assertEquals("", year.noteOf("securities.400"));
    }

    /** An unchecked tax opens both columns, but there is nothing to type in the empty one. */
    @Test
    void aColumnWithoutAnAmountHasNoNote() {
        AssetYear year = AssetYear.interest("1.00", "0.35?");

        assertEquals("bank_account", AssetYear.note(only(year, ListColumn.INCOME_A)));
        GuideField empty = only(year, ListColumn.INCOME_B);
        assertEquals(GuideFieldState.NEEDS_CHECK, empty.state());
        assertEquals("", AssetYear.note(empty));
        assertEquals("", year.noteOf("securities.542"));
    }

    /** One paper to import and one to type: the total has both. */
    @Test
    void anImportAndAnAccountOfAnotherBankAreAdded() {
        AssetYear year =
                statement("e_statement=true")
                        .paper(
                                "bank_interest_statement",
                                "tax_value=1.00",
                                "interest_gross=0.00",
                                "withholding_tax=0.00");

        assertEquals(
                Set.of(GuideFieldState.IMPORT_IN_FORM, GuideFieldState.READY),
                new HashSet<>(
                        year.list(ListColumn.TAX_VALUE).stream().map(GuideField::state).toList()));
        assertReady(year, "securities.400", "4");
        assertEquals("bank_compare", year.noteOf("securities.400"));
    }

    @Test
    void aPartOfAYearHasNoLineToImport() {
        AssetYear year = statement("e_statement=true").says("full_year_zurich", "NO");

        GuideField entry = only(year, ListColumn.TAX_VALUE);
        assertEquals(GuideFieldState.NOT_SUPPORTED, entry.state());
        assertEquals("part_year", AssetYear.note(entry));
    }
}
