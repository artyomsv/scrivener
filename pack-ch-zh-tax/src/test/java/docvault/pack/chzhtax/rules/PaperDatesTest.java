package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.FieldDef;
import docvault.pack.api.ValueType;
import docvault.pack.chzhtax.ZurichTaxPack;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-PAC-04: a paper of another year never counts in silence (docs/spec/07, section 11). A new type
 * of paper, or a new field with a date, makes this test red until somebody decides about it.
 */
@Covers({"FR-80", "FR-81"})
class PaperDatesTest {

    private static final String NOTE = "health_other_year";

    /** What the rules do with a date. The reasons are in the table of the specification. */
    private enum Rule {
        ASKS,
        OWN_RULE,
        OF_THE_CONTRACT,
        IN_NO_RULE
    }

    private static final Map<String, Rule> DATES =
            Map.ofEntries(
                    Map.entry("salary_certificate.period_from", Rule.ASKS),
                    Map.entry("salary_certificate.period_to", Rule.ASKS),
                    Map.entry("transport_pass.valid_from", Rule.ASKS),
                    Map.entry("transport_pass.valid_to", Rule.ASKS),
                    Map.entry("medical_bill.invoice_date", Rule.ASKS),
                    Map.entry("donation_receipt.date", Rule.ASKS),
                    Map.entry("pillar3a_certificate.purchase_for_year", Rule.OWN_RULE),
                    Map.entry("life_insurance_value.start_year", Rule.OF_THE_CONTRACT),
                    Map.entry("life_insurance_value.end_year", Rule.OF_THE_CONTRACT),
                    Map.entry("filing_receipt.submitted_on", Rule.IN_NO_RULE),
                    Map.entry("tax_decision.decision_date", Rule.IN_NO_RULE),
                    Map.entry("tax_bill.due_date", Rule.IN_NO_RULE));

    private static final Set<String> WITHOUT_A_DATE =
            Set.of(
                    "pension_fund_purchase",
                    "bank_tax_statement",
                    "bank_interest_statement",
                    "debt_statement",
                    "health_premiums",
                    "health_costs_overview",
                    "insurance_premium",
                    "childcare_statement",
                    "family_allowance",
                    "daily_allowance",
                    "education_cost",
                    "filed_return",
                    "unsupported_tax_paper",
                    "other");

    /** One line that counts a paper with the date. */
    private record Asking(String line, String field, List<String> words) {

        String place() {
            return field.substring(field.indexOf('.') + 1);
        }

        AssetYear with(String date) {
            TestPaper paper =
                    new TestPaper("dated", field.substring(0, field.indexOf('.')), TestYear.PRIMARY)
                            .word(place(), ValueType.DATE, date);
            for (String word : words) {
                int end = word.indexOf('=');
                String name = word.substring(0, end);
                String value = word.substring(end + 1);
                if (value.matches("[0-9]+")) {
                    paper.francs(name, value);
                } else {
                    boolean yesNo = value.equals("true") || value.equals("false");
                    paper.word(name, yesNo ? ValueType.YES_NO : ValueType.TEXT, value);
                }
            }
            AssetYear year = HealthRulesTest.net("100000").document(paper.build());
            return field.startsWith("transport_pass") ? travelling(year) : year;
        }

        /** Without a certificate nobody knows if the employer paid the way to work. */
        private static AssetYear travelling(AssetYear year) {
            return year.says("travel_kind_p1", "PUBLIC")
                    .document(
                            new TestPaper("job", "salary_certificate", TestYear.PRIMARY)
                                    .word("side_job", ValueType.YES_NO, "false")
                                    .word("free_transport", ValueType.YES_NO, "false")
                                    .francs("net_salary", "10000")
                                    .build());
        }

        @Override
        public String toString() {
            return field + " in " + line;
        }
    }

    static Stream<Asking> asking() {
        return Stream.of(
                salary("income.100", "period_from", "false"),
                salary("income.100", "period_to", "false"),
                salary("income.102", "period_from", "true"),
                salary("income.102", "period_to", "true"),
                pass("job_costs.201.state", "valid_from"),
                pass("job_costs.201.federal", "valid_to"),
                new Asking(
                        "health.302",
                        "medical_bill.invoice_date",
                        List.of(
                                "amount_total=200",
                                "amount_reimbursed=0",
                                "cost_group=DENTIST",
                                "in_insurer_overview=false")),
                donation("deductions.284.state", "PARTY"),
                donation("deductions.284.federal", "PARTY"),
                donation("income_total.324.state", "CHARITY"),
                donation("income_total.324.federal", "CHARITY"));
    }

    private static Asking salary(String line, String field, String sideJob) {
        return new Asking(
                line,
                "salary_certificate." + field,
                List.of("net_salary=200", "side_job=" + sideJob));
    }

    private static Asking pass(String line, String field) {
        return new Asking(line, "transport_pass." + field, List.of("amount=200"));
    }

    private static Asking donation(String line, String kind) {
        return new Asking(
                line, "donation_receipt.date", List.of("amount=200", "receiver_kind=" + kind));
    }

    @Test
    void eachTypeOfPaperIsDecided() {
        Set<ValueType> dated = Set.of(ValueType.DATE, ValueType.YEAR);
        ZurichTaxPack pack = new ZurichTaxPack();
        Map<String, ValueType> types = new HashMap<>();
        for (FieldDef field : pack.fields()) {
            types.put(field.id(), field.type());
        }
        Set<String> found = new TreeSet<>();
        Set<String> without = new TreeSet<>();
        for (DocumentTypeDef type : pack.documentTypes()) {
            List<String> dates =
                    type.fieldIds().stream()
                            .filter(field -> dated.contains(types.get(field)))
                            .map(field -> shortId(type.id()) + "." + shortId(field))
                            .toList();
            found.addAll(dates);
            if (dates.isEmpty()) {
                without.add(shortId(type.id()));
            }
        }
        assertEquals(new TreeSet<>(DATES.keySet()), found);
        assertEquals(new TreeSet<>(WITHOUT_A_DATE), without);
    }

    private static String shortId(String id) {
        return id.substring(id.indexOf('.') + 1);
    }

    /** So the table cannot say more than the tests below prove. */
    @Test
    void eachDateThatAsksHasALine() {
        assertEquals(
                DATES.entrySet().stream()
                        .filter(date -> date.getValue() == Rule.ASKS)
                        .map(Map.Entry::getKey)
                        .collect(Collectors.toSet()),
                asking().map(Asking::field).collect(Collectors.toSet()));
    }

    @ParameterizedTest
    @MethodSource("asking")
    void aDateOfAnotherYearIsAQuestion(Asking paper) {
        for (String date : List.of("2025-12-31", "2027-01-01")) {
            AssetYear year = paper.with(date);
            AssetYear.assertDoubt(year, paper.line(), NOTE);
            assertEquals("200", year.amountOf(paper.line()));
        }
    }

    @ParameterizedTest
    @MethodSource("asking")
    void aDateOfTheTaxYearIsNone(Asking paper) {
        for (String date : List.of("2026-01-01", "2026-12-31")) {
            AssetYear.assertReady(paper.with(date), paper.line(), "200");
        }
    }

    /** The own entry is what the user paid for the year. */
    @ParameterizedTest
    @ValueSource(strings = {"valid_from", "valid_to"})
    void withAnOwnTicketCostTheDateOfThePassIsNoQuestion(String field) {
        String line = "job_costs.201.state";
        AssetYear year =
                pass(line, field).with("2025-12-31").amount("travel_ticket_cost_p1", "200");
        AssetYear.assertReady(year, line, "200");
    }
}
