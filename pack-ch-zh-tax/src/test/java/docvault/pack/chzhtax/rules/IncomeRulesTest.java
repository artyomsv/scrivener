package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.IncomePapers.ADULTS;
import static docvault.pack.chzhtax.rules.IncomePapers.allowance;
import static docvault.pack.chzhtax.rules.IncomePapers.amountIds;
import static docvault.pack.chzhtax.rules.IncomePapers.assertOnlyIn;
import static docvault.pack.chzhtax.rules.IncomePapers.familyAllowance;
import static docvault.pack.chzhtax.rules.IncomePapers.francs;
import static docvault.pack.chzhtax.rules.IncomePapers.guide;
import static docvault.pack.chzhtax.rules.IncomePapers.paper;
import static docvault.pack.chzhtax.rules.IncomePapers.papers;
import static docvault.pack.chzhtax.rules.IncomePapers.sideJob;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-PAC-04: the rules C01 to C03 of docs/spec/07, section 11. Their sources are the numbers 1.1,
 * 1.2, 3.3 and 3.4 of form 300 for 2026 and the same numbers of the guide 2026. The rounding is
 * section 10.5.
 */
@Covers({"FR-80", "FR-81"})
class IncomeRulesTest {

    /** A paper for a line, and its amount. */
    @ParameterizedTest
    @CsvSource({
        "100, 0.00, 0",
        "100, 0.01, 0",
        "100, 0.49, 0",
        "100, 0.50, 1",
        "102, 0.00, 0",
        "102, 0.01, 0",
        "102, 0.50, 1",
        "140, 0.00, 0",
        "140, 0.01, 0",
        "140, 0.50, 1",
        "142, 0.00, 0",
        "142, 0.01, 0",
        "142, 0.50, 1"
    })
    void aPaperGivesTheAmountOfItsLine(int code, String amount, String francs) {
        for (int person = 0; person < 2; person++) {
            TestYear year =
                    TestYear.couple()
                            .document(paper("1", code, ADULTS.get(person), amount).build());
            Map<String, GuideField> guide = guide(year);
            GuideField line = guide.get("income." + (code + person));

            assertEquals(GuideFieldState.READY, line.state());
            assertEquals(francs(francs), line.amount());
            assertEquals(Optional.empty(), line.noteKey());
            assertEquals(
                    List.of("sum", "round"), line.steps().stream().map(Step::operation).toList());
            assertEquals(amount, line.steps().getFirst().result().amount().toPlainString());
            assertOnlyIn(guide, code + person);
        }
    }

    @ParameterizedTest
    @CsvSource({
        "UNEMPLOYMENT, 140",
        "MATERNITY, 142",
        "ILLNESS, 142",
        "ACCIDENT, 142",
        "SERVICE, 142"
    })
    void theKindOfTheAllowanceChoosesTheLine(String kind, int code) {
        TestYear year =
                TestYear.couple()
                        .document(allowance("1", TestYear.PRIMARY, kind, "true", "0.50").build());
        assertEquals(francs("1"), guide(year).get("income." + code).amount());
        assertOnlyIn(guide(year), code);
    }

    /** The employer paid it, so it is in the salary certificate. */
    @Test
    void anAllowanceThatWasNotPaidDirectlyIsNoLine() {
        TestYear year =
                TestYear.couple()
                        .document(
                                allowance("1", TestYear.PRIMARY, "SERVICE", "false", "0.01")
                                        .build())
                        .document(familyAllowance("2", TestYear.PRIMARY, "false").build());
        assertOnlyIn(guide(year), 0);
    }

    /** Each amount has its value ID, and the sum is rounded once: 0.30 + 0.30 is 1 franc. */
    @Test
    void theAmountsAreAddedBeforeTheRounding() {
        for (int code : List.of(102, 140, 142)) {
            for (int person = 0; person < 2; person++) {
                TestYear year = papers(code, ADULTS.get(person), "0.30", "0.30");
                GuideField line = guide(year).get("income." + (code + person));

                assertEquals(GuideFieldState.READY, line.state());
                assertEquals(francs("1"), line.amount());
                assertEquals(
                        List.of("0.60", "1"),
                        line.steps().stream()
                                .map(step -> step.result().amount().toPlainString())
                                .toList());
                assertEquals(
                        amountIds(year),
                        line.steps().getFirst().operands().stream()
                                .map(Operand::valueId)
                                .flatMap(Optional::stream)
                                .sorted()
                                .toList());
            }
        }
    }

    @Test
    void aDailyAndAFamilyAllowanceAreOneLine() {
        TestYear year =
                TestYear.couple()
                        .document(
                                allowance("1", TestYear.PARTNER, "MATERNITY", "true", "0.30")
                                        .build())
                        .document(
                                familyAllowance("2", TestYear.PARTNER, "true")
                                        .francs("amount", "0.30")
                                        .build());
        assertEquals(francs("1"), guide(year).get("income.143").amount());
        assertOnlyIn(guide(year), 143);
    }

    /** C01: from the second certificate on, a person must look at the sum. */
    @Test
    void moreThanOneMainCertificateNeedsACheck() {
        for (int person = 0; person < 2; person++) {
            String id = "income." + (100 + person);
            for (String[] amounts :
                    List.of(new String[] {"0.30", "0.30"}, new String[] {"0.30", "0.30", "0.00"})) {
                GuideField line = guide(papers(100, ADULTS.get(person), amounts)).get(id);
                assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
                assertEquals(Optional.of(IncomeTexts.ADD_LIST), line.noteKey());
                assertEquals(francs("1"), line.amount());
            }
        }
    }

    @Test
    void oneCertificateForEachPersonIsReady() {
        TestYear year =
                TestYear.couple()
                        .document(paper("1", 100, TestYear.PRIMARY, "0.50").build())
                        .document(paper("2", 100, TestYear.PARTNER, "0.01").build());
        assertEquals(GuideFieldState.READY, guide(year).get("income.100").state());
        assertEquals(francs("1"), guide(year).get("income.100").amount());
        assertEquals(GuideFieldState.READY, guide(year).get("income.101").state());
        assertEquals(francs("0"), guide(year).get("income.101").amount());
    }

    /** Two amounts for the same thing contradict. A second job has its own certificate. */
    @Test
    void twoNetSalariesOnOneCertificateNeedACheck() {
        for (int code : List.of(100, 102)) {
            TestYear year =
                    TestYear.couple()
                            .document(
                                    paper("1", code, TestYear.PRIMARY, "0.01")
                                            .francs("net_salary", "0.02")
                                            .build());
            GuideField line = guide(year).get("income." + code);
            assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
            assertEquals(Optional.of(IncomeTexts.TWICE_ON_PAPER), line.noteKey());
        }
    }

    /** Guide 2026, number 1.2: income taxed by the law against undeclared work is not entered. */
    @Test
    void aSourceTaxOnASideJobNeedsACheck() {
        for (int person = 0; person < 2; person++) {
            String id = "income." + (102 + person);
            UUID adult = ADULTS.get(person);
            GuideField taxed = guide(sideJob(adult, "0.01")).get(id);
            assertEquals(GuideFieldState.NEEDS_CHECK, taxed.state());
            assertEquals(Optional.of(IncomeTexts.SOURCE_TAX), taxed.noteKey());

            TestYear free = sideJob(adult, "0.00");
            assertEquals(GuideFieldState.READY, guide(free).get(id).state());
            UUID tax = free.values().getLast().valueId();
            assertEquals(
                    GuideFieldState.NEEDS_CHECK,
                    TestRules.guide(new Rules2026(), free.unchecked(tax), free.entries())
                            .get(id)
                            .state());
        }
    }

    /** The source tax of a main job says nothing about the line. */
    @Test
    void aSourceTaxOnAMainJobIsNoQuestion() {
        TestYear year =
                TestYear.single()
                        .document(
                                paper("1", 100, TestYear.PRIMARY, "0.01")
                                        .francs("source_tax", "0.01")
                                        .build());
        assertEquals(GuideFieldState.READY, guide(year).get("income.100").state());
    }
}
