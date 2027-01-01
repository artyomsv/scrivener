package docvault.pack.chzhtax.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * One document type as the made-up combinations see it. Written by hand from the tables of
 * docs/spec/07, and not from the code that the test checks.
 *
 * @param sums for each section the amounts of its sum. The last one comes off if {@code isLess}
 * @param others amounts that are in no sum
 * @param words all fields without an amount
 */
record OverviewKind(
        String type,
        Shape shape,
        Map<String, List<String>> sums,
        boolean isLess,
        List<String> others,
        List<String> words) {

    /** What tells two things on one paper apart. */
    enum Shape {
        /** Each row with its own number. */
        LIST,
        /** Nothing: the paper has one thing, and two persons can have it together. */
        TOGETHER,
        PERSON,
        CHILD
    }

    /** The word that sends the amounts into the sum. */
    static final Map<String, String> DECIDES =
            Map.of(
                    "paid_directly", "true",
                    "in_insurer_overview", "false",
                    "reduction_included", "false");

    static final List<OverviewKind> ALL =
            List.of(
                    kind("salary_certificate", Shape.PERSON, "income_work=net_salary")
                            .others("gross_salary"),
                    kind("family_allowance", Shape.CHILD, "income_allowances=amount")
                            .words("paid_directly"),
                    kind("daily_allowance", Shape.PERSON, "income_allowances=amount")
                            .words("paid_directly", "kind"),
                    kind(
                                    "bank_tax_statement",
                                    Shape.TOGETHER,
                                    "income_assets=income_a+income_b",
                                    "assets=tax_value_total",
                                    "debts=debt_total",
                                    "debt_interest=debt_interest",
                                    "withholding_claim=withholding_claim")
                            .words("client_last4"),
                    kind(
                                    "bank_interest_statement",
                                    Shape.LIST,
                                    "income_assets=interest_gross",
                                    "assets=tax_value",
                                    "withholding_claim=withholding_tax")
                            .others("account_fees")
                            .words("account_last4"),
                    kind(
                                    "pillar3a_certificate",
                                    Shape.PERSON,
                                    "deduction_provision=paid_ordinary+paid_purchase")
                            .words("purchase_for_year", "contract_last4"),
                    kind("pension_fund_purchase", Shape.PERSON, "deduction_provision=amount"),
                    kind("childcare_statement", Shape.CHILD, "deduction_children=costs_total")
                            .others("meals_part"),
                    kind(
                            "health_costs_overview",
                            Shape.PERSON,
                            "deduction_health=own_share_total+not_covered"),
                    kind(
                                    "medical_bill",
                                    Shape.PERSON,
                                    "deduction_health=amount_total-amount_reimbursed")
                            .words("in_insurer_overview", "invoice_number"),
                    kind("education_cost", Shape.PERSON, "deduction_other=amount-paid_by_others")
                            .words("invoice_number"),
                    kind("donation_receipt", Shape.TOGETHER, "deduction_other=amount")
                            .words("date"),
                    kind(
                                    "health_premiums",
                                    Shape.PERSON,
                                    "insurance=premiums_health+premiums_accident-premium_reduction")
                            .words("reduction_included"),
                    kind("insurance_premium", Shape.TOGETHER, "insurance=amount")
                            .words("premium_kind", "invoice_number"),
                    kind("debt_statement", Shape.LIST, "debts=debt", "debt_interest=interest")
                            .words("creditor"),
                    kind("life_insurance_value", Shape.LIST, "assets=tax_value")
                            .words("start_year", "end_year"));

    private static OverviewKind kind(String type, Shape shape, String... sums) {
        Map<String, List<String>> bySection = new LinkedHashMap<>();
        for (String sum : sums) {
            String[] sides = sum.split("=", -1);
            bySection.put(sides[0], List.of(sides[1].split("[+-]", -1)));
        }
        boolean isLess = Stream.of(sums).anyMatch(sum -> sum.contains("-"));
        return new OverviewKind(type, shape, bySection, isLess, List.of(), List.of());
    }

    private OverviewKind others(String... fields) {
        return new OverviewKind(type, shape, sums, isLess, List.of(fields), words);
    }

    private OverviewKind words(String... fields) {
        return new OverviewKind(type, shape, sums, isLess, others, List.of(fields));
    }

    List<String> amounts() {
        return sums.values().stream().flatMap(List::stream).toList();
    }

    /** The words that can be equal or different on two papers. */
    List<String> freeWords() {
        return words.stream().filter(word -> !DECIDES.containsKey(word)).toList();
    }

    /** Each field that a combination has 0 to 3 times. */
    List<String> fields() {
        List<String> all = new ArrayList<>(amounts());
        all.addAll(others);
        all.addAll(words);
        return all;
    }

    /** The field that comes off, or an empty text. */
    String less() {
        return isLess ? amounts().getLast() : "";
    }

    @Override
    public String toString() {
        return type;
    }
}
