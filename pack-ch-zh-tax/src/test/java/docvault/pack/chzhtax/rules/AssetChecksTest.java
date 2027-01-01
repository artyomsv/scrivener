package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.AssetYear.assertDoubt;
import static docvault.pack.chzhtax.rules.AssetYear.assertReady;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-04: what keeps the lines of the rules C04, C05 and C33 to C35 from READY. */
@Covers("FR-52")
class AssetChecksTest {

    private static final Map<String, List<String>> PAPERS =
            Map.of(
                    "bank_tax_statement",
                    List.of(
                            "tax_value_total=1.00",
                            "income_a=1.00",
                            "income_b=1.00",
                            "withholding_claim=0.35",
                            "debt_total=0.50",
                            "debt_interest=0.01"),
                    "bank_interest_statement",
                    List.of("tax_value=1.00", "interest_gross=1.00", "withholding_tax=0.35"),
                    "debt_statement",
                    List.of("debt=0.50"),
                    "life_insurance_value",
                    List.of("tax_value=1.00"));

    /** The lines of a field with their totals. Rule C13 has the interest of the debts. */
    private static final Map<String, List<String>> LINES =
            Map.of(
                    "tax_value_total",
                    List.of("securities.400", "assets.400", "assets.460", "assets.490"),
                    "income_a",
                    List.of("securities.539", "securities.150", "securities.540", "income.150"),
                    "income_b",
                    List.of("securities.542", "securities.150", "income.150"),
                    "withholding_claim",
                    List.of("securities.540"),
                    "debt_total",
                    List.of("debts.3200", "assets.470", "assets.490"),
                    "debt_interest",
                    List.of(),
                    "interest_gross",
                    List.of("securities.539", "securities.542", "securities.540", "income.150"),
                    "withholding_tax",
                    List.of("securities.539", "securities.542", "securities.540", "income.150"),
                    "debt",
                    List.of("debts.3200", "assets.470", "assets.490"));

    private static List<String> lines(String type, String field) {
        return field.equals("tax_value")
                ? List.of(
                        type.equals("life_insurance_value") ? "assets.406" : "securities.400",
                        "assets.460",
                        "assets.490")
                : LINES.get(field);
    }

    /** One paper of the person, and enough other assets for the debts. */
    private static AssetYear year(UUID person, String type, List<String> values) {
        return AssetYear.couple()
                .amount("cash_and_metals", "10.00")
                .paperOf(Optional.of(person), type, values.toArray(String[]::new));
    }

    /** Without this test, the next one would prove nothing. */
    @Test
    void goodPapersKeepNoLineOpen() {
        for (UUID person : List.of(TestYear.PRIMARY, TestYear.PARTNER)) {
            PAPERS.forEach((type, values) -> {
                Map<String, GuideField> guide = year(person, type, values).guide();
                for (String value : values) {
                    for (String line : lines(type, field(value))) {
                        assertNotEquals(
                                GuideFieldState.NEEDS_CHECK,
                                guide.get(line).state(),
                                type + " " + line);
                    }
                }
            });
        }
    }

    @Test
    void oneBadValueKeepsEachOfItsLinesFromReady() {
        Map<String, UnaryOperator<String>> faults =
                Map.of(
                        "not checked", value -> value + "?",
                        "missing", value -> "",
                        "not in francs", value -> value + " EUR",
                        "negative", value -> value.replace("=", "=-"));
        int found = 0;
        for (UUID person : List.of(TestYear.PRIMARY, TestYear.PARTNER)) {
            for (String type : PAPERS.keySet()) {
                for (int index = 0; index < PAPERS.get(type).size(); index++) {
                    for (String fault : faults.keySet()) {
                        found += assertOpen(person, type, index, fault, faults.get(fault));
                    }
                }
            }
        }
        assertTrue(found > 200, "lines: " + found);
    }

    private static int assertOpen(
            UUID person, String type, int index, String fault, UnaryOperator<String> change) {
        List<String> values = new ArrayList<>(PAPERS.get(type));
        List<String> lines = lines(type, field(values.get(index)));
        String broken = change.apply(values.get(index));
        if (broken.isEmpty()) {
            values.remove(index);
        } else {
            values.set(index, broken);
        }
        Map<String, GuideField> guide = year(person, type, values).guide();
        for (String line : lines) {
            assertEquals(
                    GuideFieldState.NEEDS_CHECK,
                    guide.get(line).state(),
                    line + " with " + fault + " value " + index + " of " + type);
        }
        return lines.size();
    }

    private static String field(String value) {
        return value.replaceFirst("=.*", "");
    }

    /** A total that is too low must not look like a result. */
    @Test
    void aListWithAnOpenEntryHasNoSum() {
        AssetYear year =
                AssetYear.couple()
                        .paper("life_insurance_value", "tax_value=1.00")
                        .paper("life_insurance_value");

        assertEquals("-", year.amountOf("assets.406"));
        assertDoubt(year, "assets.406", "list_open");
        assertEquals(
                List.of("", "list_value_missing"),
                year.list(ListColumn.INSURANCE).stream().map(AssetYear::note).sorted().toList());
    }

    @Test
    void aTotalThatIsTwiceOnAStatementIsADoubt() {
        AssetYear year =
                AssetYear.couple()
                        .paper(
                                "bank_tax_statement",
                                "tax_value_total=0.01",
                                "tax_value_total=0.01",
                                "income_a=0.00",
                                "income_b=0.00");

        assertDoubt(year, "securities.400", "list_open");
        assertEquals(
                List.of("list_total_twice"),
                year.list(ListColumn.TAX_VALUE).stream().map(AssetYear::note).toList());
    }

    /** Guide of 2026, page 24: born in 2008 or before means an own return. */
    @ParameterizedTest
    @CsvSource({
        "CHILD, 2009, true",
        "CHILD, 2008, false",
        "OTHER, 2009, false",
        "PARTNER, 2008, true"
    })
    void aPaperOfAPersonWithAnOwnReturnIsADoubt(String role, int birthYear, boolean counts) {
        UUID person = TestYear.id("TEST-somebody");
        AssetYear year =
                AssetYear.couple()
                        .person(person, role, birthYear)
                        .paperOf(Optional.of(person), "life_insurance_value", "tax_value=1.00");

        if (counts) {
            assertReady(year, "assets.406", "1");
        } else {
            assertDoubt(year, "assets.406", "list_open");
            assertEquals(
                    "list_other_owner", AssetYear.note(year.list(ListColumn.INSURANCE).getFirst()));
        }
    }

    /** A couple can have one account together. */
    @Test
    void aPaperThatNamesNobodyCounts() {
        AssetYear year =
                AssetYear.couple()
                        .paperOf(Optional.empty(), "life_insurance_value", "tax_value=1.00");
        assertReady(year, "assets.406", "1");

        UUID unknown = TestYear.id("TEST-unknown");
        assertEquals(
                GuideFieldState.NEEDS_CHECK,
                AssetYear.couple()
                        .paperOf(Optional.of(unknown), "life_insurance_value", "tax_value=1.00")
                        .stateOf("assets.406"));
    }

    @Test
    void aPartOfAYearHasNoEntryToCopy() {
        AssetYear year =
                AssetYear.couple()
                        .paper("life_insurance_value", "tax_value=1.00")
                        .says("full_year_zurich", "NO");

        GuideField entry = year.list(ListColumn.INSURANCE).getFirst();
        assertEquals(GuideFieldState.NOT_SUPPORTED, entry.state());
        assertEquals("part_year", AssetYear.note(entry));
        assertEquals("-", year.amountOf("assets.460"));
    }

    @Test
    void theSameFactsInAnotherOrderGiveTheSameGuide() {
        AssetYear year = AssetYear.couple().amount("other_assets", "0.50");
        PAPERS.forEach((type, values) -> {
            year.paper(type, values.toArray(String[]::new));
            year.paper(type, values.reversed().toArray(String[]::new));
        });
        year.paper(
                "bank_interest_statement",
                "tax_value@2=0.50",
                "interest_gross@2=1.00",
                "withholding_tax@2=0.35",
                "tax_value@1=1.00",
                "interest_gross@1=1.00",
                "withholding_tax@1=0.00");
        YearFacts facts = year.facts();
        YearFacts reversed =
                new YearFacts(
                        facts.year(),
                        facts.persons().reversed(),
                        facts.documents().stream()
                                .map(AssetChecksTest::reversed)
                                .toList()
                                .reversed());
        List<OwnEntry> entries = year.entries();

        assertNotEquals(facts, reversed);
        assertEquals(RuleSets.guide(facts, entries), RuleSets.guide(reversed, entries.reversed()));
    }

    private static DocumentFact reversed(DocumentFact document) {
        return new DocumentFact(
                document.documentId(),
                document.documentTypeId(),
                document.personId(),
                document.issuer(),
                document.issuerChecked(),
                document.values().reversed());
    }
}
