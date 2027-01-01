package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.IncomePapers.ADULTS;
import static docvault.pack.chzhtax.rules.IncomePapers.CODES;
import static docvault.pack.chzhtax.rules.IncomePapers.assertMissing;
import static docvault.pack.chzhtax.rules.IncomePapers.assertOnlyIn;
import static docvault.pack.chzhtax.rules.IncomePapers.empty;
import static docvault.pack.chzhtax.rules.IncomePapers.familyAllowance;
import static docvault.pack.chzhtax.rules.IncomePapers.francs;
import static docvault.pack.chzhtax.rules.IncomePapers.guide;
import static docvault.pack.chzhtax.rules.IncomePapers.paper;
import static docvault.pack.chzhtax.rules.IncomePapers.papers;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Money;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-PAC-04: when the lines of the rules C01 to C03 are not ready, and whose they are. */
@Covers({"FR-80", "FR-81"})
class IncomeStateTest {

    @Test
    void withoutPerson1NoLineIsReadyOrHasAnAmount() {
        for (int code : CODES) {
            for (UUID adult : ADULTS) {
                TestYear year = papers(code, adult, "0.50").without("person1");
                for (int person = 0; person < 2; person++) {
                    assertMissing(guide(year).get("income." + (code + person)));
                }
            }
        }
    }

    /** Also the unchecked word that only chose the line. */
    @Test
    void oneUncheckedValueIsEnoughForEachLine() {
        for (int code : CODES) {
            for (int person = 0; person < 2; person++) {
                String id = "income." + (code + person);
                TestYear year = papers(code, ADULTS.get(person), "0.01");
                assertEquals(GuideFieldState.READY, guide(year).get(id).state());
                for (ValueFact value : year.values()) {
                    GuideFieldState state =
                            TestRules.guide(
                                            new Rules2026(),
                                            year.unchecked(value.valueId()),
                                            year.entries())
                                    .get(id)
                                    .state();
                    assertEquals(GuideFieldState.NEEDS_CHECK, state, id + " " + value.fieldId());
                }
            }
        }
    }

    /** Else the line would be too low, or empty, and nobody would see it. */
    @Test
    void aPaperWithoutItsAmountIsNotLeftOut() {
        for (int code : CODES) {
            for (int person = 0; person < 2; person++) {
                String id = "income." + (code + person);
                UUID adult = ADULTS.get(person);
                DocumentFact empty = empty("2", code, adult).build();
                assertMissing(guide(TestYear.couple().document(empty)).get(id));
                assertMissing(guide(papers(code, adult, "0.50").document(empty)).get(id));
            }
        }
    }

    @Test
    void anAmountThatNobodyCanCountWithIsNotAdded() {
        for (Money money : List.of(money("0.01", "EUR"), money("-0.01", "CHF"))) {
            assertUnusable(empty("2", 102, TestYear.PRIMARY).money("net_salary", money));
        }
        assertUnusable(empty("2", 102, TestYear.PRIMARY).unreadable("net_salary"));
    }

    private static Money money(String amount, String currency) {
        return new Money(new BigDecimal(amount), currency);
    }

    /** The other certificate does not go to the form alone. */
    private static void assertUnusable(TestPaper paper) {
        GuideField line =
                guide(papers(102, TestYear.PRIMARY, "0.50").document(paper.build()))
                        .get("income.102");
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
        assertEquals(Optional.of(IncomeTexts.AMOUNT_UNUSABLE), line.noteKey());
        assertEquals(Optional.empty(), line.amount());
    }

    /** C03: the form has a line for each parent and none for a child. */
    @Test
    void anAllowanceForAChildIsForTheParentOfThePaper() {
        UUID second = TestYear.id("TEST-child-2");
        for (int person = 0; person < 2; person++) {
            TestYear year =
                    TestYear.couple()
                            .person(TestYear.CHILD, "CHILD")
                            .person(second, "CHILD")
                            .document(
                                    familyAllowance("1", ADULTS.get(person), "true")
                                            .francs("amount", "0.30", TestYear.CHILD)
                                            .francs("amount", "0.30", second)
                                            .build());
            GuideField line = guide(year).get("income." + (142 + person));
            assertEquals(GuideFieldState.READY, line.state());
            assertEquals(francs("1"), line.amount());
            assertOnlyIn(guide(year), 142 + person);
        }
    }

    /** The other parent is named at the amount, so the amount is not of the paper's person. */
    @Test
    void anAllowanceForTheOtherParentIsForThatParent() {
        TestYear year =
                TestYear.couple()
                        .document(
                                familyAllowance("1", TestYear.PRIMARY, "true")
                                        .francs("amount", "0.01", TestYear.PARTNER)
                                        .build());
        assertOnlyIn(guide(year), 143);
    }

    /** Nobody knows which parent got the money. The user gives the paper to one of them. */
    @Test
    void anAllowanceOnAPaperOfTheChildAsksForTheParent() {
        TestYear year = TestYear.couple().person(TestYear.CHILD, "CHILD");
        year.document(
                familyAllowance("1", TestYear.CHILD, "true").francs("amount", "0.50").build());
        assertMissing(guide(year).get("income.142"));
        assertMissing(guide(year).get("income.143"));
    }

    /** Only a family allowance is money for a child. */
    @Test
    void aSalaryOfAChildIsNotThatOfTheParent() {
        TestYear year =
                TestYear.single()
                        .person(TestYear.CHILD, "CHILD")
                        .document(
                                empty("1", 100, TestYear.PRIMARY)
                                        .francs("net_salary", "0.01", TestYear.CHILD)
                                        .build());
        assertMissing(guide(year).get("income.100"));
    }

    @Test
    void theOrderOfTheFactsChangesNothing() {
        TestYear year =
                papers(100, TestYear.PRIMARY, "0.01", "0.02", "0.50")
                        .document(paper("4", 142, TestYear.PRIMARY, "0.01").build());
        YearFacts facts = year.facts();
        YearFacts reversed =
                new YearFacts(2026, facts.persons().reversed(), facts.documents().reversed());

        assertNotEquals(facts, reversed);
        assertEquals(
                RuleSets.guide(facts, year.entries()),
                RuleSets.guide(reversed, year.entries().reversed()));
        assertTrue(guide(year).get("income.100").amount().isPresent());
    }
}
