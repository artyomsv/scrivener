package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.Attachment;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.YearFacts;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-PAC-11: the papers for the canton, docs/spec/07, section 14. */
@Covers("FR-82")
class AttachmentsTest {

    /** As long as a line has no formula, it has no amount. */
    private static final TestRules NO_FORMULA = new TestRules(Status.CONFIRMED, line -> null);

    /**
     * An amount that comes from another paper must not change the list, also with the real rules.
     */
    private static final List<RuleSet> WITH_AND_WITHOUT_FORMULA =
            List.of(NO_FORMULA, TestRules.confirmed(), new Rules2026());

    private static final List<String> ALL =
            Attachments2026.ALL.stream().map(AttachmentRule::shortId).toList();

    /** Forms 355 and 367 stand in the list of the canton, but not the papers behind them. */
    private static final Set<String> NEVER_NEEDED = Set.of("bank_other", "education", "debts");

    /** With one paper, exactly its attachment is there, for person 1 and for person 2. */
    @ParameterizedTest
    @CsvSource({
        "salary_certificate, side_job, false, salary",
        "salary_certificate, side_job, true, salary",
        "daily_allowance, kind, UNEMPLOYMENT, allowances",
        "daily_allowance, kind, MATERNITY, allowances",
        "family_allowance, paid_directly, true, allowances",
        "pillar3a_certificate, contract_last4, TEST, pillar3a",
        "pension_fund_purchase, -, -, pension_fund",
        "bank_tax_statement, e_statement, true, bank",
        "bank_tax_statement, e_statement, false, bank_other",
        "bank_interest_statement, -, -, bank_other",
        "childcare_statement, costs_flat, false, childcare_list",
        "health_costs_overview, -, -, health_list",
        "medical_bill, in_insurer_overview, false, health_list",
        "education_cost, -, -, education",
        "donation_receipt, receiver_kind, CHARITY, donations_list",
        "debt_statement, -, -, debts",
        "life_insurance_value, -, -, life_insurance"
    })
    void eachUsedLineNamesItsPapers(String type, String field, String word, String expected) {
        for (UUID person : List.of(TestYear.PRIMARY, TestYear.PARTNER)) {
            TestYear year = TestYear.couple().paper(type, person, Map.of(field, word));
            for (RuleSet rules : WITH_AND_WITHOUT_FORMULA) {
                Map<String, Attachment> found = byId(rules, year);

                assertEquals(Set.of(expected), found.keySet());
                Attachment attachment = found.get(expected);
                assertEquals(ids(year.facts()), attachment.documentIds());
                assertEquals(!NEVER_NEEDED.contains(expected), attachment.required());
            }
        }
    }

    @Test
    void theFullYearHasEachAttachmentInTheOrderOfTheSpecification() {
        TestYear year = TestYear.complete();

        for (RuleSet rules : WITH_AND_WITHOUT_FORMULA) {
            List<Attachment> all = attachments(rules, year.facts(), year);
            assertEquals(ALL, all.stream().map(AttachmentsTest::shortId).toList());
            assertEquals(
                    NEVER_NEEDED,
                    all.stream()
                            .filter(attachment -> !attachment.required())
                            .map(AttachmentsTest::shortId)
                            .collect(Collectors.toSet()));
        }
    }

    @Test
    void aYearWithoutPapersNeedsNothing() {
        assertEquals(Map.of(), byId(NO_FORMULA, new TestYear()));
        assertEquals(Map.of(), byId(NO_FORMULA, TestYear.couple()));
        assertEquals(Map.of(), byId(NO_FORMULA, TestYear.couple().says("shared_custody", "YES")));
        assertEquals(Map.of(), byId(NO_FORMULA, TestYear.couple().says("full_year_zurich", "NO")));
        assertEquals(
                List.of(),
                RuleSets.attachments(new YearFacts(2025, List.of(), List.of()), List.of()));
    }

    /** The paper stays in the list, because the form can still ask for it. */
    @ParameterizedTest
    @CsvSource({
        "daily_allowance, paid_directly, false, allowances",
        "family_allowance, paid_directly, false, allowances",
        "donation_receipt, receiver_kind, PARTY, donations_list"
    })
    void aLineThatIsNotUsedNeedsNothing(String type, String field, String word, String expected) {
        TestYear year =
                TestYear.couple()
                        .paper(type, TestYear.PRIMARY, Map.of(field, word, "kind", "ILLNESS"));
        Attachment attachment = byId(NO_FORMULA, year).get(expected);

        assertEquals(ids(year.facts()), attachment.documentIds());
        assertFalse(attachment.required());
        assertEquals(List.of(), attachment.rows());
    }

    /** Else each salary certificate with number 10.2 would ask for a paper that nobody has. */
    @Test
    void theSalaryCertificateAloneNeedsNoPaperOfThePensionFund() {
        TestYear year =
                TestYear.single()
                        .paper("salary_certificate", TestYear.PRIMARY, Map.of("side_job", "false"));

        for (RuleSet rules : WITH_AND_WITHOUT_FORMULA) {
            assertEquals(Set.of("salary"), byId(rules, year).keySet());
        }
        year.paper("pension_fund_purchase", TestYear.PRIMARY, Map.of());
        for (RuleSet rules : WITH_AND_WITHOUT_FORMULA) {
            assertTrue(byId(rules, year).get("pension_fund").required());
        }
    }

    /** A line that the user typed without a paper: the page can say "missing". */
    @ParameterizedTest
    @CsvSource({
        "line_100, salary",
        "line_103, salary",
        "line_141, allowances",
        "line_261, pillar3a",
        "line_264, pillar3a",
        "line_280, pension_fund",
        "line_376, childcare_list",
        "line_320, health_list",
        "line_292, education",
        "line_324, donations_list",
        "job_costs_actual_p1, job_costs_list",
        "side_job_costs_actual_p1, job_costs_list",
        "job_costs_actual_p2, job_costs_list",
        "side_job_costs_actual_p2, job_costs_list",
        "line_470, debts",
        "line_406, life_insurance"
    })
    void anOwnAmountNeedsThePaperToo(String entry, String expected) {
        Map<String, Attachment> found = byId(NO_FORMULA, TestYear.couple().amount(entry));

        assertEquals(Set.of(expected), found.keySet());
        assertEquals(List.of(), found.get(expected).documentIds());
        assertEquals(!NEVER_NEEDED.contains(expected), found.get(expected).required());
    }

    /** In such a year each line is NOT_SUPPORTED, but the papers go to the canton all the same. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "salary_certificate",
                "pillar3a_certificate",
                "health_costs_overview",
                "childcare_statement",
                "life_insurance_value"
            })
    void aPartOfAYearNeedsOnlyThePapersOfItsLines(String type) {
        TestYear year =
                TestYear.single()
                        .paper(type, TestYear.PRIMARY, Map.of("side_job", "false"))
                        .says("full_year_zurich", "NO");
        Map<String, Attachment> found = byId(NO_FORMULA, year);

        assertEquals(1, found.size());
        assertTrue(found.values().iterator().next().required());
    }

    /** A statement of which nobody said if it is the import file must not get lost. */
    @Test
    void anUncheckedImportFileStandsAtBothPlaces() {
        for (String word : List.of("true", "false")) {
            TestYear year =
                    TestYear.single()
                            .paper(
                                    "bank_tax_statement",
                                    TestYear.PRIMARY,
                                    Map.of("e_statement", word));
            UUID answer =
                    year.values().stream()
                            .filter(value -> value.fieldId().equals("ch-zh-tax.e_statement"))
                            .findFirst()
                            .orElseThrow()
                            .valueId();
            List<Attachment> found = attachments(NO_FORMULA, year.unchecked(answer), year);

            assertEquals(
                    List.of("bank", "bank_other"),
                    found.stream().map(AttachmentsTest::shortId).toList());
        }
    }

    /** The core leaves a duplicate out of the facts (docs/spec/05, 12.1). The pack adds nothing. */
    @Test
    void onlyDocumentsOfTheFactsAreNamed() {
        TestYear year = TestYear.complete();
        for (DocumentFact duplicate : year.facts().documents()) {
            List<DocumentFact> rest = new ArrayList<>(year.facts().documents());
            rest.remove(duplicate);
            YearFacts facts = new YearFacts(2026, year.facts().persons(), rest);

            attachments(NO_FORMULA, facts, year)
                    .forEach(attachment -> {
                        assertTrue(ids(facts).containsAll(attachment.documentIds()));
                        assertEquals(
                                Set.copyOf(attachment.documentIds()).size(),
                                attachment.documentIds().size());
                    });
        }
    }

    @Test
    void anotherOrderOfTheFactsGivesTheSameList() {
        TestYear year = TestYear.complete();
        YearFacts facts = year.facts();
        YearFacts turned =
                new YearFacts(
                        2026,
                        facts.persons().reversed(),
                        facts.documents().reversed().stream()
                                .map(document ->
                                        new DocumentFact(
                                                document.documentId(),
                                                document.documentTypeId(),
                                                document.personId(),
                                                document.issuer(),
                                                document.issuerChecked(),
                                                document.values().reversed()))
                                .toList());

        assertEquals(attachments(NO_FORMULA, facts, year), attachments(NO_FORMULA, turned, year));
    }

    /** ZHprivateTax decides in the end, so no text says that the list is complete. */
    @Test
    void theTextsLeaveTheDecisionToTheForm() {
        ALL.forEach(id -> assertTrue(RuleSets.germanTexts().containsKey("ch-zh-tax.att." + id)));
        String note = RuleSets.germanTexts().get("ch-zh-tax.note.attachments");
        assertTrue(note.contains("ZHprivateTax entscheidet"));
        assertTrue(note.contains("unvollständig"));
    }

    private static List<UUID> ids(YearFacts facts) {
        return facts.documents().stream().map(DocumentFact::documentId).toList();
    }

    private static String shortId(Attachment attachment) {
        return attachment.id().replace("ch-zh-tax.att.", "");
    }

    private static Map<String, Attachment> byId(RuleSet rules, TestYear year) {
        return attachments(rules, year.facts(), year).stream()
                .collect(Collectors.toMap(AttachmentsTest::shortId, found -> found));
    }

    static List<Attachment> attachments(RuleSet rules, YearFacts facts, TestYear year) {
        return new AttachmentBuilder(
                        rules, facts, new GuideBuilder(rules, facts, year.entries()).sections())
                .attachments();
    }
}
