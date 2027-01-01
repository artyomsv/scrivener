package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.TestValues.francs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.CalculatedValue;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import docvault.pack.chzhtax.ZurichTaxPack;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;

/** The sum check of the salary certificate (docs/spec/07, section 6.1). */
@Covers({"FR-27", "FR-63"})
class SalarySumTest {

    private static final List<String> INPUTS =
            List.of(
                    "gross_salary",
                    "social_contributions",
                    "pension_fund_ordinary",
                    "pension_fund_purchase");

    /** 0.04 less three times 0.01. */
    private static final Money NET = new Money(new BigDecimal("0.01"), "CHF");

    private static final UUID CALCULATED = TestYear.id("TEST-calculated");

    @Test
    void theNetSalaryIsTheGrossSalaryLessTheContributions() {
        DocumentFact paper = certificate("1", "").build();
        CalculatedValue found = calculated(paper).getFirst();

        assertEquals(paper.documentId(), found.documentId());
        assertEquals("ch-zh-tax.net_salary", found.fieldId());
        assertEquals(NET, found.money());
        Step step = found.steps().getFirst();
        assertEquals(1, found.steps().size());
        assertEquals("ch-zh-tax.step.net_salary", step.labelKey());
        assertEquals(NET, step.result());
        assertEquals(
                INPUTS.stream().map(field -> Optional.of(idOf(paper, field))).toList(),
                step.operands().stream().map(Operand::valueId).toList());
    }

    /** The core compares the two amounts, so the pack must not hide or round a difference. */
    @Test
    void aPrintedAmountNeverChangesTheResult() {
        for (String printed : List.of("0.00", "0.01", "0.02")) {
            DocumentFact paper = certificate("1", "").francs("net_salary", printed).build();
            assertEquals(List.of(NET), amounts(paper), printed);
            assertEquals(List.of(NET), amounts(withCalculated(paper, "0.02")), printed);
        }
    }

    @ParameterizedTest
    @FieldSource("INPUTS")
    void aNumberThatIsNotSureGivesNoResult(String field) {
        assertEquals(List.of(), amounts(certificate("1", field).build()), "missing");
        assertNothing(field, paper -> paper.unreadable(field));
        assertNothing(field, paper -> paper.money(field, new Money(NET.amount(), "EUR")));
        assertNothing(field, paper -> paper.francs(field, "-0.01"));
        assertNothing(field, paper -> paper.francs(field, "0.01").francs(field, "0.01"));
    }

    private static void assertNothing(String field, Consumer<TestPaper> number) {
        TestPaper paper = certificate("1", field);
        number.accept(paper);
        assertEquals(List.of(), amounts(paper.build()));
    }

    /** A printed 0.00 is a number, other than an empty line. */
    @Test
    void aZeroOnThePaperCounts() {
        DocumentFact paper =
                certificate("1", "pension_fund_purchase")
                        .francs("pension_fund_purchase", "0.00")
                        .build();

        assertEquals(List.of(francs("0.02").orElseThrow()), amounts(paper));
    }

    @Test
    void contributionsAboveTheGrossSalaryAreNotHidden() {
        DocumentFact paper =
                certificate("1", "gross_salary").francs("gross_salary", "0.00").build();

        assertEquals(List.of(new Money(new BigDecimal("-0.03"), "CHF")), amounts(paper));
    }

    @Test
    void eachCertificateHasItsOwnResultInAnyOrder() {
        DocumentFact first = certificate("1", "").build();
        DocumentFact second = certificate("2", "").build();
        DocumentFact without = certificate("3", "gross_salary").build();

        List<CalculatedValue> found = calculated(first, without, second);
        assertEquals(found, calculated(second, first, without));
        assertEquals(
                Stream.of(first, second).map(DocumentFact::documentId).sorted().toList(),
                found.stream().map(CalculatedValue::documentId).toList());
    }

    @Test
    void anotherPaperHasNoNetSalary() {
        TestPaper paper = new TestPaper("1", "daily_allowance", TestYear.PRIMARY);
        INPUTS.forEach(field -> paper.francs(field, "0.01"));

        assertEquals(List.of(), amounts(paper.build()));
    }

    /** Else each salary would count twice as soon as the core adds the calculated value. */
    @Test
    void theCalculatedValueIsNoSecondSalary() {
        DocumentFact paper = certificate("1", "").francs("net_salary", "0.01").build();
        DocumentFact both = withCalculated(paper, "0.02");

        assertEquals(IncomePapers.guide(year(paper)), IncomePapers.guide(year(both)));
        assertEquals(
                GuideFieldState.READY, IncomePapers.guide(year(both)).get("income.100").state());
    }

    @Test
    void theCalculatedValueIsNothingToCheck() {
        DocumentFact paper = certificate("1", "").francs("net_salary", "0.01").build();

        assertEquals(
                "PRESENT",
                ChecklistPapers.state(year(withCalculated(paper, "0.02")).facts(), "salary"));
    }

    @Test
    void aCalculatedValueAloneNeedsACheck() {
        DocumentFact paper = withCalculated(certificate("1", "").build(), "0.01");

        GuideField line = IncomePapers.guide(year(paper)).get("income.100");
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
        assertTrue(line.valueIds().contains(CALCULATED));
        assertEquals("TO_CHECK", ChecklistPapers.state(year(paper).facts(), "salary"));
    }

    /** All four numbers but one. The gross salary is 0.04, each other number 0.01. */
    private static TestPaper certificate(String name, String without) {
        TestPaper paper = IncomePapers.salary(name, TestYear.PRIMARY, "false");
        INPUTS.stream()
                .filter(field -> !field.equals(without))
                .forEach(field ->
                        paper.francs(field, field.equals("gross_salary") ? "0.04" : "0.01"));
        return paper;
    }

    private static DocumentFact withCalculated(DocumentFact paper, String amount) {
        ValueFact value =
                new ValueFact(
                        CALCULATED,
                        "ch-zh-tax.net_salary",
                        ValueType.MONEY,
                        amount,
                        francs(amount),
                        ValueState.CALCULATED,
                        Optional.empty(),
                        Optional.empty());
        return new DocumentFact(
                paper.documentId(),
                paper.documentTypeId(),
                paper.personId(),
                paper.issuer(),
                paper.issuerChecked(),
                Stream.concat(paper.values().stream(), Stream.of(value)).toList());
    }

    private static UUID idOf(DocumentFact paper, String field) {
        return Paper.values(paper, field).getFirst().valueId();
    }

    private static List<Money> amounts(DocumentFact paper) {
        return calculated(paper).stream().map(CalculatedValue::money).toList();
    }

    private static List<CalculatedValue> calculated(DocumentFact... papers) {
        return new ZurichTaxPack().calculatedValues(year(papers).facts());
    }

    private static TestYear year(DocumentFact... papers) {
        TestYear year = TestYear.single();
        List.of(papers).forEach(year::document);
        return year;
    }
}
