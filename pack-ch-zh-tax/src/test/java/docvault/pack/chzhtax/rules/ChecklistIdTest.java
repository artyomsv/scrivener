package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.ChecklistPapers.PREFIX;
import static docvault.pack.chzhtax.rules.ChecklistPapers.eachRow;
import static docvault.pack.chzhtax.rules.ChecklistPapers.ids;
import static docvault.pack.chzhtax.rules.ChecklistPapers.items;
import static docvault.pack.chzhtax.rules.ChecklistPapers.paper;
import static docvault.pack.chzhtax.rules.ChecklistPapers.salary;
import static docvault.pack.chzhtax.rules.ChecklistPapers.shown;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.SpecTable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The rows and IDs of the checklist (docs/spec/07, section 8.2). A mark is stored by the ID. */
@Covers("FR-30")
class ChecklistIdTest {

    /** Rows of the table that need the year before. The pack does not have them yet. */
    private static final Set<String> WITH_THE_YEAR_BEFORE =
            Set.of("salary_again", "bank_again", "last_return", "last_decision");

    @Test
    void anIdStaysWhenAnotherPaperComes() {
        List<String> before = ids(TestYear.single().facts());
        List<String> after = ids(eachRow().facts());

        assertEquals(before, after.subList(0, before.size()));
        assertEquals(after, ids(eachRow().document(salary("more").build()).facts()));
    }

    @Test
    void anIdHoldsNoName() {
        List<String> ids = ids(eachRow().facts());

        assertEquals(ids.size(), Set.copyOf(ids).size());
        ids.forEach(id -> assertTrue(id.matches("ch-zh-tax\\.check\\.\\w+\\.[0-9a-f]{12}"), id));
    }

    /** Another way to make the ID would lose the marks of the user. */
    @Test
    void theIdIsTheOneOfTheSpecification() {
        assertEquals(
                PREFIX + "salary." + hashOf(TestYear.PRIMARY + "|"),
                items(TestYear.single().facts()).getFirst().id());
        assertEquals(
                PREFIX + "debt." + hashOf(TestYear.PRIMARY + "|testbank"),
                idOfDebt("TEST Bänk AG"));
    }

    private static String hashOf(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_16BE);
        return UUID.nameUUIDFromBytes(bytes).toString().replace("-", "").substring(0, 12);
    }

    @ParameterizedTest
    @ValueSource(strings = {"TEST Bank", "test bank ag", "TEST-Bank SA", "TEST Bänk GmbH"})
    void anotherFormOfTheNameIsTheSameIssuer(String name) {
        assertEquals(idOfDebt("TEST Bank AG"), idOfDebt(name));
    }

    @Test
    void eachIssuerHasAnOwnItem() {
        TestYear year =
                TestYear.single()
                        .document(paper("one", "debt_statement").issuer("TEST Bank A").build())
                        .document(paper("two", "debt_statement").issuer("TEST Bank B").build())
                        .document(
                                paper("three", "debt_statement").issuer("TEST Bank B AG").build());

        assertEquals(
                List.of("debt PRESENT 1", "debt PRESENT 2"),
                shown(year.facts()).stream().filter(item -> item.startsWith("debt")).toList());
    }

    private static String idOfDebt(String issuer) {
        YearFacts facts =
                TestYear.single()
                        .document(paper("loan", "debt_statement").issuer(issuer).build())
                        .facts();
        return items(facts).getLast().id();
    }

    /** A new row of the table makes this test red until the pack has it. */
    @Test
    void theRowsAreThoseOfTheSpecification() throws IOException {
        Map<String, List<String>> written = new HashMap<>();
        SpecTable.rows(SpecTable.read(), "### 8.2 ", "## 9. ", 4)
                .forEach(row ->
                        written.put(SpecTable.code(row.get(0)), SpecTable.codes(row.get(1))));
        assertTrue(written.keySet().containsAll(WITH_THE_YEAR_BEFORE));
        written.keySet().removeAll(WITH_THE_YEAR_BEFORE);

        assertEquals(
                written,
                ChecklistRow.ALL.stream()
                        .collect(Collectors.toMap(ChecklistRow::id, ChecklistRow::types)));
    }
}
