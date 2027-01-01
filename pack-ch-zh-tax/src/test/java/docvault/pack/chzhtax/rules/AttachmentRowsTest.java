package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.TestValues.francs;
import static docvault.pack.chzhtax.rules.TestValues.inRow;
import static docvault.pack.chzhtax.rules.TestValues.money;
import static docvault.pack.chzhtax.rules.TestValues.text;
import static docvault.pack.chzhtax.rules.TestValues.unchecked;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.ListRow;
import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.Formula.Result;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-11: the rows of the printed lists, docs/spec/07, section 14. */
@Covers("FR-82")
class AttachmentRowsTest {

    private static final TestRules NO_FORMULA = new TestRules(Status.CONFIRMED, line -> null);

    private static final String CHILDCARE = "childcare_statement";
    private static final String BILL = "medical_bill";
    private static final String DONATION = "donation_receipt";

    @Test
    void childcareShowsTheCostsAsPrinted() {
        ListRow row =
                only(
                        rows(
                                "childcare_list",
                                CHILDCARE,
                                money("costs_total", "0.03"),
                                money("meals_part", "0.01"),
                                money("subsidy", "0.01")));

        assertEquals(francs("0.03"), row.amount());
        assertEquals(Optional.of("TEST-issuer"), row.receiver());
        assertEquals(Optional.empty(), row.date());
        assertEquals(List.of(TestYear.id("TEST-costs_total")), row.valueIds());
        assertFalse(row.needsCheck());
    }

    @Test
    void theOverviewOfTheInsurerHasARowForEachValue() {
        List<ListRow> rows =
                rows(
                        "health_list",
                        "health_costs_overview",
                        money("own_share_total", "0.02"),
                        money("not_covered", "0.01"));

        assertEquals(
                Set.of(francs("0.02"), francs("0.01")),
                Set.of(rows.get(0).amount(), rows.get(1).amount()));
        assertEquals(2, rows.size());
    }

    @Test
    void aBillShowsWhatTheInsurerDidNotPay() {
        ListRow row =
                only(
                        rows(
                                "health_list",
                                BILL,
                                money("amount_total", "0.03"),
                                money("amount_reimbursed", "0.01"),
                                text("invoice_date", ValueType.DATE, "1970-01-01"),
                                text("cost_group", ValueType.TEXT, "DENTIST"),
                                text("in_insurer_overview", ValueType.YES_NO, "false")));

        assertEquals(francs("0.02"), row.amount());
        assertEquals(Optional.of(LocalDate.EPOCH), row.date());
        assertFalse(row.needsCheck());
        assertFalse(row.valueIds().contains(TestYear.id("TEST-cost_group")));
    }

    /** Else it would count twice. An open answer keeps the row, but as not checked. */
    @Test
    void aBillInTheOverviewHasNoRow() {
        ValueFact amount = money("amount_total", "0.01");
        ValueFact listed = text("in_insurer_overview", ValueType.YES_NO, "true");

        assertEquals(List.of(), rows("health_list", BILL, amount, listed));
        assertTrue(only(rows("health_list", BILL, amount, unchecked(listed))).needsCheck());
        assertTrue(only(rows("health_list", BILL, amount)).needsCheck());
    }

    @Test
    void whatIsNotThereIsNotZero() {
        ValueFact notListed = text("in_insurer_overview", ValueType.YES_NO, "false");
        for (ListRow row :
                List.of(
                        only(rows("childcare_list", CHILDCARE)),
                        only(rows("health_list", BILL, notListed)),
                        only(rows("health_list", BILL, notListed, money("amount_total", "0.01"))),
                        only(
                                rows(
                                        "health_list",
                                        BILL,
                                        notListed,
                                        money("amount_reimbursed", "0.01"))))) {
            assertEquals(Optional.empty(), row.amount());
            assertEquals(Optional.empty(), row.date());
            assertTrue(row.needsCheck());
        }
    }

    /** The pack changes no currency, and the core refuses another one. */
    @Test
    void anAmountInAnotherCurrencyIsNotUsed() {
        ValueFact euro = money("costs_total", new Money(new BigDecimal("0.01"), "EUR"));
        ListRow row = only(rows("childcare_list", CHILDCARE, euro));

        assertEquals(Optional.empty(), row.amount());
        assertTrue(row.needsCheck());
    }

    @Test
    void aBillBelowZeroMustBeChecked() {
        ListRow row =
                only(
                        rows(
                                "health_list",
                                BILL,
                                money("amount_total", "0.01"),
                                money("amount_reimbursed", "0.02"),
                                text("in_insurer_overview", ValueType.YES_NO, "false")));

        assertEquals(francs("-0.01"), row.amount());
        assertTrue(row.needsCheck());
    }

    @Test
    void onlyADonationForCharityHasARow() {
        ValueFact amount = money("amount", "0.01");
        ValueFact charity = text("receiver_kind", ValueType.TEXT, "CHARITY");
        ValueFact party = text("receiver_kind", ValueType.TEXT, "PARTY");

        assertFalse(only(rows("donations_list", DONATION, amount, charity)).needsCheck());
        assertEquals(List.of(), rows("donations_list", DONATION, amount, party));
        assertTrue(only(rows("donations_list", DONATION, amount, unchecked(party))).needsCheck());
        assertTrue(only(rows("donations_list", DONATION, amount)).needsCheck());
    }

    /** One paper with two donations: each amount has the date of its own line. */
    @Test
    void theRowsStandInTheOrderOfTheirDates() {
        List<ListRow> rows =
                rows(
                        "donations_list",
                        DONATION,
                        inRow(1, money("amount", "0.01")),
                        inRow(1, text("date", ValueType.DATE, "1970-01-02")),
                        inRow(2, money("amount", "0.02")),
                        inRow(2, text("date", ValueType.DATE, "1970-01-01")),
                        inRow(3, money("amount", "0.03")),
                        text("receiver_kind", ValueType.TEXT, "CHARITY"));

        assertEquals(
                List.of(francs("0.02"), francs("0.01"), francs("0.03")),
                rows.stream().map(ListRow::amount).toList());
        assertEquals(
                List.of(
                        Optional.of(LocalDate.EPOCH),
                        Optional.of(LocalDate.EPOCH.plusDays(1)),
                        Optional.empty()),
                rows.stream().map(ListRow::date).toList());
    }

    @Test
    void oneUncheckedValueMarksItsRow() {
        TestYear year = TestYear.complete();
        Set<String> marked = new HashSet<>();
        assertFalse(allRows(year, year.facts()).stream().anyMatch(ListRow::needsCheck));

        for (ValueFact value : year.values()) {
            for (ListRow row : allRows(year, year.unchecked(value.valueId()))) {
                assertEquals(row.valueIds().contains(value.valueId()), row.needsCheck());
                if (row.needsCheck()) {
                    marked.add(value.fieldId().replace("ch-zh-tax.", ""));
                }
            }
        }
        assertEquals(
                Set.of(
                        "costs_total",
                        "own_share_total",
                        "not_covered",
                        "amount_total",
                        "amount_reimbursed",
                        "invoice_date",
                        "in_insurer_overview",
                        "amount",
                        "date",
                        "receiver_kind"),
                marked);
    }

    /** docs/spec/07, section 14: the step of the line names the own entry. */
    @ParameterizedTest
    @CsvSource({
        "213, job_costs_actual_p1",
        "217, side_job_costs_actual_p1",
        "233, job_costs_actual_p2",
        "237, side_job_costs_actual_p2"
    })
    void anActualJobCostHasOneRowForBothColumns(String code, String entry) {
        TestRules rules =
                new TestRules(
                        Status.CONFIRMED, line -> line.code().equals(code) ? ownCost(entry) : null);
        TestYear year = TestYear.couple().amount(entry);
        ListRow row = only(jobCosts(rules, year));

        assertEquals(Optional.of("ch-zh-tax.own." + entry), row.nameKey());
        assertTrue(RuleSets.germanTexts().containsKey(row.nameKey().orElseThrow()));
        assertEquals(francs("0.02"), row.amount());
        assertEquals(Optional.empty(), row.receiver());
        assertEquals(Optional.empty(), row.documentId());
        assertFalse(row.needsCheck());

        assertTrue(only(jobCosts(rules, year.without("person1"))).needsCheck());
        // The amount for the line counts, because the guide uses it (4.2).
        assertEquals(francs("0.01"), only(jobCosts(rules, year.amount("line_" + code))).amount());
    }

    private static Result ownCost(String entry) {
        return TestRules.result(
                new Operand(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("ch-zh-tax.own." + entry),
                        francs("0.02"),
                        Optional.empty()));
    }

    private static List<ListRow> jobCosts(RuleSet rules, TestYear year) {
        return AttachmentsTest.attachments(rules, year.facts(), year).stream()
                .filter(found -> found.id().equals("ch-zh-tax.att.job_costs_list"))
                .findFirst()
                .orElseThrow()
                .rows();
    }

    private static List<ListRow> allRows(TestYear year, YearFacts facts) {
        return AttachmentsTest.attachments(NO_FORMULA, facts, year).stream()
                .flatMap(attachment -> attachment.rows().stream())
                .toList();
    }

    /** The rows of one paper. */
    private static List<ListRow> rows(String attachment, String type, ValueFact... values) {
        UUID documentId = TestYear.id("TEST-paper");
        TestYear year =
                TestYear.single()
                        .document(
                                new DocumentFact(
                                        documentId,
                                        "ch-zh-tax." + type,
                                        Optional.of(TestYear.PRIMARY),
                                        Optional.of("TEST-issuer"),
                                        true,
                                        List.of(values)));
        List<ListRow> rows =
                AttachmentsTest.attachments(NO_FORMULA, year.facts(), year).stream()
                        .filter(found -> found.id().equals("ch-zh-tax.att." + attachment))
                        .findFirst()
                        .orElseThrow()
                        .rows();
        rows.forEach(row -> assertEquals(Optional.of(documentId), row.documentId()));
        return rows;
    }

    private static ListRow only(List<ListRow> rows) {
        assertEquals(1, rows.size());
        return rows.getFirst();
    }
}
