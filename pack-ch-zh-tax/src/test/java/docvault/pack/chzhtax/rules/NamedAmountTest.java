package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.ValueType;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * T-PAC-04: two amounts of one field on one paper are two amounts only if each has its own name. An
 * amount without a name can be the total of all persons, whoever the paper names (docs/spec/07,
 * section 11, "One paper, two amounts").
 */
@Covers({"FR-80", "FR-81"})
class NamedAmountTest {

    private static final String CENT = "0.01";
    private static final String TWICE = "paper_twice";

    private static AssetYear year() {
        return AssetYear.couple()
                .says("complete_income", "YES")
                .says("complete_deductions", "YES")
                .says("pension_fund_p1", "YES")
                .says("pension_fund_p2", "YES")
                .says("education_allowed_p1", "YES")
                .says("education_allowed_p2", "YES")
                .says("asset_cost_kind", "ACTUAL")
                .amount("line_100", CENT);
    }

    /** All that the lines need but the two amounts. */
    private static TestPaper paper(String type) {
        String name = type.split(":", -1)[0];
        TestPaper paper = new TestPaper("1", name, TestYear.PRIMARY);
        return switch (name) {
            case "daily_allowance" ->
                    paper.word("kind", ValueType.TEXT, "UNEMPLOYMENT")
                            .word("paid_directly", ValueType.YES_NO, "true");
            case "donation_receipt" ->
                    paper.word("receiver_kind", ValueType.TEXT, type.split(":", -1)[1]);
            case "medical_bill" ->
                    paper.word("cost_group", ValueType.TEXT, "DENTIST")
                            .word("in_insurer_overview", ValueType.YES_NO, "false");
            case "health_premiums" -> paper.word("reduction_included", ValueType.YES_NO, "false");
            default -> paper;
        };
    }

    /** The lines of both persons, or both columns. Each line that holds one of the amounts asks. */
    @ParameterizedTest
    @CsvSource({
        "daily_allowance, amount, income.140 income.141",
        "education_cost, amount, education.2900 education.2903",
        "education_cost, paid_by_others, education.2901 education.2904",
        "pillar3a_certificate, paid_ordinary, deductions.262 deductions.263",
        "pillar3a_certificate, paid_purchase, deductions.276 deductions.278",
        "pension_fund_purchase, amount, deductions.280.state deductions.280.federal",
        "health_premiums, premiums_health, premiums.601",
        "health_premiums, premium_reduction, premiums.605",
        "bank_tax_statement, expense_item, deductions.283.state deductions.283.federal",
        "donation_receipt:PARTY, amount, deductions.284.state deductions.284.federal",
        "donation_receipt:CHARITY, amount, income_total.324.state income_total.324.federal",
        "medical_bill, amount_total, health.302",
        "health_costs_overview, own_share_total, health.300"
    })
    void onlyTwoNamesMakeTwoAmounts(String type, String field, String lines) {
        for (String line : lines.split(" ", -1)) {
            AssetYear named =
                    year().document(
                                    paper(type)
                                            .francs(field, CENT, TestYear.PRIMARY)
                                            .francs(field, CENT, TestYear.PARTNER)
                                            .build());
            assertNotEquals(TWICE, named.noteOf(line), line);

            AssetYear unnamed =
                    year().document(
                                    paper(type)
                                            .francs(field, CENT)
                                            .francs(field, CENT, TestYear.PARTNER)
                                            .build());
            assertEquals(TWICE, unnamed.noteOf(line), line);
            assertEquals(GuideFieldState.NEEDS_CHECK, unnamed.stateOf(line), line);
        }
    }

    /** A refund needs its bill, else the line asks about the refund. */
    @Test
    void aRefundAsksUntilEachAmountHasAName() {
        for (boolean isNamed : List.of(true, false)) {
            TestPaper bill = paper("medical_bill").francs("amount_total", "0.02");
            if (isNamed) {
                bill.francs("amount_reimbursed", CENT, TestYear.PRIMARY);
            } else {
                bill.francs("amount_reimbursed", CENT);
            }
            bill.francs("amount_reimbursed", CENT, TestYear.PARTNER);
            String note = year().document(bill.build()).noteOf("health.308");
            assertEquals(isNamed ? "" : TWICE, note);
        }
    }

    /** The name of the other parent sends the total to the line of that parent. */
    @Test
    void anAllowanceOfAChildBesideOneOfTheOtherParentAsksAtBothLines() {
        TestYear year =
                TestYear.couple()
                        .person(TestYear.CHILD, "CHILD", 2015)
                        .document(
                                IncomePapers.empty("1", 142, TestYear.PRIMARY)
                                        .francs("amount", CENT, TestYear.CHILD)
                                        .francs("amount", "0.02", TestYear.PARTNER)
                                        .build());
        Map<String, GuideField> guide = IncomePapers.guide(year);
        assertAsks(CENT, guide.get("income.142"));
        assertAsks("0.02", guide.get("income.143"));
    }

    /** A part of one person, and the total of both persons without a name. */
    @Test
    void theTotalOfBothAsksAtTheLineOfEach() {
        TestPaper course =
                new TestPaper("1", "education_cost", TestYear.PRIMARY)
                        .francs("amount", "0.02")
                        .francs("amount", CENT, TestYear.PARTNER)
                        .francs("paid_by_others", "0.00", TestYear.PRIMARY)
                        .francs("paid_by_others", "0.00", TestYear.PARTNER);
        Map<String, GuideField> guide =
                EducationPapers.guide(EducationPapers.answered().document(course.build()));
        assertAsks("0.02", guide.get("education.2900"));
        assertAsks(CENT, guide.get("education.2903"));
        assertEquals(GuideFieldState.READY, guide.get("education.2901").state());
    }

    /** The line shows its own amount. The one at the other line can be the total. */
    private static void assertAsks(String amount, GuideField line) {
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state(), line.id());
        assertEquals(Optional.of(GuideNotes.PAPER_TWICE), line.noteKey(), line.id());
        assertEquals(
                IncomePapers.francs(amount).orElseThrow(),
                line.steps().getFirst().result(),
                line.id());
    }

    private static GuideField ticket(Who who, Column column, UUID... names) {
        TestPaper paper = new TestPaper("1", "transport_pass", TestYear.PRIMARY);
        for (UUID name : names) {
            paper.francs("amount", CENT, name);
        }
        return JobCase.by(who, "PUBLIC").paper(paper).line(1, column);
    }

    @ParameterizedTest
    @EnumSource(
            value = Column.class,
            names = {"STATE", "FEDERAL"})
    void aBillForTicketsWithOneUnnamedAmountAsksAtTheLinesOfBoth(Column column) {
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            assertAsks(CENT, ticket(who, column, null, TestYear.PARTNER));
            GuideField named = ticket(who, column, TestYear.PRIMARY, TestYear.PARTNER);
            assertEquals(Optional.empty(), named.noteKey(), named.id());
            assertEquals(GuideFieldState.READY, named.state(), named.id());
        }
    }

    /** The paper names a person who has no amount on it, so a ticket of this person is missing. */
    @Test
    void ticketsOfTheOtherPersonAloneAreNoneHere() {
        GuideField own = ticket(Who.ONE, Column.STATE, TestYear.PARTNER, TestYear.PARTNER);
        JobCase.assertNoAmount(GuideNotes.ANSWER_MISSING, own);
        GuideField other = ticket(Who.TWO, Column.STATE, TestYear.PARTNER, TestYear.PARTNER);
        assertAsks("0.02", other);
    }
}
